package com.example.finpa.data.sync

import com.example.finpa.data.ai.PiiRedactor
import com.example.finpa.data.security.UserPasswordProfile
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * STRICT ALLOW-LIST CLOUD SNAPSHOT SCHEMA (v1).
 *
 * Explicitly stores ONLY non-sensitive financial analytics data:
 * - Sanitized card display names (no card digits, no sender emails)
 * - Monthly statement summaries & opaque SHA-256 skip hashes (no PDFs, no subjects, no diagnostics)
 * - Expense dates/times, amounts, categories & PII-scrubbed merchant names
 *   (no raw SMS, no UTR/reference numbers, no bank account digits, no UPI VPAs, no passwords/DOB/PAN)
 */
@Serializable
data class FinpaCloudSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val syncStartDateIso: String = "",
    val lastGmailSyncMillis: Long = 0L,
    val lastSmsSyncMillis: Long = 0L,
    val categories: List<CloudCategoryDto> = emptyList(),
    val merchantRules: List<CloudMerchantRuleDto> = emptyList(),
    val cards: List<CloudCardDto> = emptyList(),
    val statements: List<CloudStatementDto> = emptyList(),
    val transactions: List<CloudTransactionDto> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

@Serializable
data class CloudCategoryDto(
    val name: String,
    val iconName: String,
    val colorHex: Long,
    val isSystem: Boolean = true
)

@Serializable
data class CloudMerchantRuleDto(
    val merchantPattern: String,
    val categoryName: String
)

@Serializable
data class CloudCardDto(
    val syncId: String,
    val issuer: String,
    val bankName: String,
    val cardDisplayName: String,
    val isUserRegistered: Boolean = false
)

@Serializable
data class CloudStatementDto(
    val statementSyncId: String, // Opaque SHA-256 of gmailMessageId (or pdfContentHash)
    val gmailMessageIdHash: String = "",
    val pdfContentHash: String = "",
    val cardSyncId: String,
    val statementMonth: String,
    val statementDateMillis: Long = 0L,
    val dueDateMillis: Long = 0L,
    val billingPeriodStartMillis: Long = 0L,
    val billingPeriodEndMillis: Long = 0L,
    val totalDuePaise: Long = 0L,
    val minimumDuePaise: Long = 0L,
    val openingBalancePaise: Long = 0L,
    val paymentsCreditsPaise: Long = 0L,
    val purchasesDebitsPaise: Long = 0L,
    val feesChargesPaise: Long = 0L,
    val creditLimitPaise: Long = 0L,
    val availableLimitPaise: Long = 0L,
    val reconciliationDeltaPaise: Long = 0L,
    val reconciliationStatus: String = "UNVERIFIED",
    val parserStrategy: String = "",
    val isPaid: Boolean = false,
    val paidDateMillis: Long? = null,
    val updatedAt: Long = 0L
)

@Serializable
data class CloudTransactionDto(
    val dedupHash: String,
    val statementSyncId: String? = null,
    val cardSyncId: String? = null,
    val track: String,
    val source: String,
    val paymentMode: String,
    val expenseType: String,
    val direction: String,
    val amountPaise: Long,
    val merchantDisplay: String,
    val categoryName: String,
    val transactionDateMillis: Long,
    val statementMonth: String,
    val isSuperseded: Boolean = false,
    val notes: String = ""
)

object CloudSnapshotSanitizer {

    private val vpaSuffixRegex = Regex("""@[A-Za-z0-9._\-]+""")
    private val refCodeRegex = Regex("""(?i)\b(?:utr|rrn|ref|txn|imps|neft)[#:\-\s]*[a-z0-9]{4,}\b""")
    private val fourOrMoreDigitsRegex = Regex("""\d{4,}""")
    private val cardSuffixDisplayRegex = Regex("""\s*[•*xX]{2,}\s*\d{4}\b""")
    private val endingDigitsRegex = Regex("""(?i)\s*(?:ending\s*(?:with|in)?\s*)?[•*xX\-]*\d{4}\b""")
    private val forexOnlyRegex = Regex("""(?i)^(Forex:\s*[A-Z]{3}\s*[0-9,]+(?:\.[0-9]{1,2})?)$""")
    private val placeholderTokenRegex = Regex("""\[[A-Z0-9_]+]""")

    fun sha256Hex(raw: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /**
     * Strips any card ending digits ("••4410", "XXXX 9044") so zero card digits are stored in cloud.
     */
    fun sanitizeCardDisplayName(cardName: String, fallbackBankName: String): String {
        var clean = cardName
            .replace(cardSuffixDisplayRegex, "")
            .replace(endingDigitsRegex, "")
            .replace(fourOrMoreDigitsRegex, "")
            .replace(Regex("""\s{2,}"""), " ")
            .trim(' ', '-', '•', '*')
        if (clean.length < 3) {
            clean = "$fallbackBankName Card"
        }
        return clean.take(48)
    }

    /**
     * Strictly scrubs personal PII, phone/account/card numbers, VPAs, emails, and URLs
     * so only clean merchant display names (e.g. "SWIGGY", "OpenAI ChatGPT") leave the device.
     */
    fun sanitizeMerchantForCloud(merchantNormalized: String, profile: UserPasswordProfile): String {
        if (merchantNormalized.isBlank()) return "Expense"
        var safe = PiiRedactor.redact(merchantNormalized, profile)
        safe = vpaSuffixRegex.replace(safe, "")
        safe = refCodeRegex.replace(safe, "")
        safe = fourOrMoreDigitsRegex.replace(safe, "")
        safe = placeholderTokenRegex.replace(safe, "")
        safe = safe.replace(Regex("""\s{2,}"""), " ").trim(' ', '-', '/', '.', ',', '_', '*')
        return safe.ifBlank { "Expense" }.take(48)
    }

    /**
     * Only allows safe forex metadata tags ("Forex: USD 20.00") in cloud notes; drops all free-form text.
     */
    fun sanitizeNotesForCloud(notes: String): String {
        val trimmed = notes.trim()
        return if (forexOnlyRegex.matches(trimmed)) trimmed else ""
    }

    fun sanitizeRulePatternForCloud(pattern: String, profile: UserPasswordProfile): String {
        val cleaned = sanitizeMerchantForCloud(pattern, profile).lowercase(Locale.ROOT)
        return if (cleaned == "expense" || cleaned.length < 2) "" else cleaned
    }
}

sealed interface CloudDecodeResult {
    data class Success(val snapshot: FinpaCloudSnapshot, val wasEncrypted: Boolean) : CloudDecodeResult
    data object PassphraseRequired : CloudDecodeResult
    data object WrongPassphrase : CloudDecodeResult
    data class InvalidFormat(val reason: String) : CloudDecodeResult
}

/**
 * Self-describing GZIP + optional PBKDF2-AES-256-GCM codec for Finpa cloud & local backups.
 *
 * Wire formats:
 * - Unencrypted gzipped JSON: "FINPA_GZ_V1\n" (12 bytes) + GZIP(UTF-8 JSON)
 * - Passphrase-encrypted:     "FINPA_ENC_V1"  (12 bytes) + salt(16) + iv(12) + AES-GCM(GZIP(UTF-8 JSON))
 * - Plain UTF-8 JSON fallback (for manual readability / legacy imports)
 */
object CloudSnapshotCodec {

    private val MAGIC_GZIP = "FINPA_GZ_V1\n".toByteArray(Charsets.US_ASCII) // 12 bytes
    private val MAGIC_ENC = "FINPA_ENC_V1".toByteArray(Charsets.US_ASCII)  // 12 bytes
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val PBKDF2_ITERATIONS = 120_000
    private const val AES_KEY_BITS = 256

    val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    fun serializeToJson(snapshot: FinpaCloudSnapshot): String = json.encodeToString(snapshot)

    fun encode(snapshot: FinpaCloudSnapshot, passphrase: String? = null): ByteArray {
        val jsonBytes = serializeToJson(snapshot).toByteArray(Charsets.UTF_8)
        val compressed = gzip(jsonBytes)

        if (passphrase.isNullOrBlank()) {
            val out = ByteArray(MAGIC_GZIP.size + compressed.size)
            System.arraycopy(MAGIC_GZIP, 0, out, 0, MAGIC_GZIP.size)
            System.arraycopy(compressed, 0, out, MAGIC_GZIP.size, compressed.size)
            return out
        }

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val secretKey = deriveAesKey(passphrase.trim(), salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        val cipherBytes = cipher.doFinal(compressed)

        val out = ByteArray(MAGIC_ENC.size + SALT_BYTES + IV_BYTES + cipherBytes.size)
        var offset = 0
        System.arraycopy(MAGIC_ENC, 0, out, offset, MAGIC_ENC.size); offset += MAGIC_ENC.size
        System.arraycopy(salt, 0, out, offset, SALT_BYTES); offset += SALT_BYTES
        System.arraycopy(iv, 0, out, offset, IV_BYTES); offset += IV_BYTES
        System.arraycopy(cipherBytes, 0, out, offset, cipherBytes.size)
        return out
    }

    fun decode(bytes: ByteArray, passphrase: String? = null): CloudDecodeResult {
        if (bytes.isEmpty()) return CloudDecodeResult.InvalidFormat("Empty backup file")

        if (hasPrefix(bytes, MAGIC_ENC)) {
            if (passphrase.isNullOrBlank()) return CloudDecodeResult.PassphraseRequired
            val headerLen = MAGIC_ENC.size + SALT_BYTES + IV_BYTES
            if (bytes.size <= headerLen) return CloudDecodeResult.InvalidFormat("Corrupted encrypted backup")

            val salt = bytes.copyOfRange(MAGIC_ENC.size, MAGIC_ENC.size + SALT_BYTES)
            val iv = bytes.copyOfRange(MAGIC_ENC.size + SALT_BYTES, headerLen)
            val cipherBytes = bytes.copyOfRange(headerLen, bytes.size)

            return try {
                val secretKey = deriveAesKey(passphrase.trim(), salt)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
                val compressed = cipher.doFinal(cipherBytes)
                val jsonStr = String(gunzip(compressed), Charsets.UTF_8)
                val parsed = json.decodeFromString<FinpaCloudSnapshot>(jsonStr)
                CloudDecodeResult.Success(parsed, wasEncrypted = true)
            } catch (_: AEADBadTagException) {
                CloudDecodeResult.WrongPassphrase
            } catch (e: Exception) {
                CloudDecodeResult.InvalidFormat(e.localizedMessage ?: "Failed to decrypt backup")
            }
        }

        if (hasPrefix(bytes, MAGIC_GZIP)) {
            return runCatching {
                val compressed = bytes.copyOfRange(MAGIC_GZIP.size, bytes.size)
                val jsonStr = String(gunzip(compressed), Charsets.UTF_8)
                val parsed = json.decodeFromString<FinpaCloudSnapshot>(jsonStr)
                CloudDecodeResult.Success(parsed, wasEncrypted = false)
            }.getOrElse {
                CloudDecodeResult.InvalidFormat(it.localizedMessage ?: "Invalid compressed Finpa backup")
            }
        }

        // Plain UTF-8 JSON fallback
        return runCatching {
            val jsonStr = String(bytes, Charsets.UTF_8)
            val parsed = json.decodeFromString<FinpaCloudSnapshot>(jsonStr)
            CloudDecodeResult.Success(parsed, wasEncrypted = false)
        }.getOrElse {
            CloudDecodeResult.InvalidFormat("Unrecognized Finpa backup file format")
        }
    }

    private fun deriveAesKey(passphrase: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        val raw = factory.generateSecret(spec).encoded
        return SecretKeySpec(raw, "AES")
    }

    private fun hasPrefix(bytes: ByteArray, prefix: ByteArray): Boolean {
        if (bytes.size < prefix.size) return false
        for (i in prefix.indices) {
            if (bytes[i] != prefix[i]) return false
        }
        return true
    }

    private fun gzip(input: ByteArray): ByteArray {
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(input) }
        return bos.toByteArray()
    }

    private fun gunzip(compressed: ByteArray): ByteArray {
        return GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
    }
}
