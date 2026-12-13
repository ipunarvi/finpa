package com.example.finpa.data.gmail

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable
private data class GmailProfileResponse(
    val emailAddress: String? = null
)

@Serializable
private data class GmailListResponse(
    val messages: List<GmailMessageRef> = emptyList(),
    val nextPageToken: String? = null
)

@Serializable
private data class GmailMessageRef(
    val id: String
)

@Serializable
private data class GmailMessageResponse(
    val id: String,
    val internalDate: String? = null,
    val snippet: String? = null,
    val payload: GmailPayload? = null
)

@Serializable
private data class GmailPayload(
    val mimeType: String? = null,
    val filename: String? = null,
    val headers: List<GmailHeader> = emptyList(),
    val body: GmailBody? = null,
    val parts: List<GmailPayload> = emptyList()
)

@Serializable
private data class GmailHeader(
    val name: String,
    val value: String
)

@Serializable
private data class GmailBody(
    val attachmentId: String? = null,
    val size: Int? = null,
    val data: String? = null
)

@Serializable
private data class GmailAttachmentResponse(
    val data: String? = null
)

data class GmailPdfAttachment(
    val attachmentId: String,
    val filename: String,
    val sizeBytes: Int = 0
)

data class GmailStatementEmail(
    val messageId: String,
    val internalDateMillis: Long,
    val subject: String,
    val sender: String,
    val bodyText: String,
    val pdfAttachments: List<GmailPdfAttachment>
)

class GmailRestClient {

    private val baseUrl = "https://gmail.googleapis.com/gmail/v1/users/me"

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    suspend fun fetchUserEmail(accessToken: String): String? = withContext(Dispatchers.IO) {
        val body = executeGet("$baseUrl/profile", accessToken)
        json.decodeFromString<GmailProfileResponse>(body).emailAddress
    }

    /**
     * Paginates through Gmail search results using nextPageToken (up to [maxTotalMessages])
     * using a broad query covering all major Indian credit card issuers while excluding
     * obvious non-credit-card PDFs (savings/current accounts, demat CAS, utility bills, invoices).
     */
    suspend fun searchStatementMessageIds(
        accessToken: String,
        sinceEpochSeconds: Long,
        maxTotalMessages: Int = 250
    ): List<String> = withContext(Dispatchers.IO) {
        val query = buildStatementSearchQuery(sinceEpochSeconds)
        val collected = linkedSetOf<String>()
        var pageToken: String? = null
        var pagesFetched = 0

        while (collected.size < maxTotalMessages && pagesFetched < 6) {
            val remaining = (maxTotalMessages - collected.size).coerceAtMost(100)
            val urlBuilder = "$baseUrl/messages".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("maxResults", remaining.toString())
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.addQueryParameter("pageToken", pageToken)
            }

            val body = executeGet(urlBuilder.build().toString(), accessToken)
            val parsed = json.decodeFromString<GmailListResponse>(body)
            parsed.messages.forEach { collected.add(it.id) }
            pagesFetched++

            pageToken = parsed.nextPageToken
            if (pageToken.isNullOrBlank() || parsed.messages.isEmpty()) break
        }
        collected.toList()
    }

    suspend fun fetchStatementEmail(
        accessToken: String,
        messageId: String
    ): GmailStatementEmail = withContext(Dispatchers.IO) {
        val url = "$baseUrl/messages/$messageId".toHttpUrl().newBuilder()
            .addQueryParameter("format", "full")
            .build()

        val responseStr = executeGet(url.toString(), accessToken)
        val msg = json.decodeFromString<GmailMessageResponse>(responseStr)

        val headers = msg.payload?.headers.orEmpty()
        val subject = headers.firstOrNull { it.name.equals("Subject", ignoreCase = true) }?.value.orEmpty()
        val sender = headers.firstOrNull { it.name.equals("From", ignoreCase = true) }?.value.orEmpty()
        val internalDateMillis = msg.internalDate?.toLongOrNull() ?: System.currentTimeMillis()

        val plainParts = mutableListOf<String>()
        val htmlParts = mutableListOf<String>()
        val pdfs = mutableListOf<GmailPdfAttachment>()

        fun walk(part: GmailPayload?) {
            if (part == null) return
            val mime = part.mimeType.orEmpty().lowercase(Locale.ROOT)
            val filename = part.filename.orEmpty()
            val attachmentId = part.body?.attachmentId

            if (!attachmentId.isNullOrBlank() &&
                (mime == "application/pdf" || filename.endsWith(".pdf", ignoreCase = true))
            ) {
                pdfs.add(
                    GmailPdfAttachment(
                        attachmentId = attachmentId,
                        filename = filename.ifBlank { "statement.pdf" },
                        sizeBytes = part.body?.size ?: 0
                    )
                )
            } else if (!part.body?.data.isNullOrBlank()) {
                val decoded = decodeUrlSafeBase64ToString(part.body!!.data!!)
                when {
                    mime.startsWith("text/plain") -> plainParts.add(decoded)
                    mime.startsWith("text/html") -> htmlParts.add(stripHtml(decoded))
                }
            }
            part.parts.forEach { walk(it) }
        }

        walk(msg.payload)

        // Prioritize statement-like PDF attachments first (avoids picking promo/brochure PDFs first)
        val prioritizedPdfs = prioritizePdfAttachments(pdfs)

        val bodyText = when {
            plainParts.isNotEmpty() -> plainParts.joinToString("\n")
            htmlParts.isNotEmpty() -> htmlParts.joinToString("\n")
            else -> msg.snippet.orEmpty()
        }

        GmailStatementEmail(
            messageId = msg.id,
            internalDateMillis = internalDateMillis,
            subject = subject,
            sender = sender,
            bodyText = bodyText,
            pdfAttachments = prioritizedPdfs
        )
    }

    suspend fun downloadAttachment(
        accessToken: String,
        messageId: String,
        attachmentId: String
    ): ByteArray = withContext(Dispatchers.IO) {
        val url = "$baseUrl/messages/$messageId/attachments/$attachmentId"
        val responseStr = executeGet(url, accessToken)
        val parsed = json.decodeFromString<GmailAttachmentResponse>(responseStr)
        val data = parsed.data ?: throw IOException("Empty Gmail attachment data")
        Base64.decode(data, Base64.URL_SAFE or Base64.NO_WRAP)
    }

    private fun executeGet(url: String, accessToken: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            val responseBody = response.body.string()
            if (!response.isSuccessful) {
                throw IOException("Gmail API HTTP ${response.code}: ${responseBody.take(200)}")
            }
            return responseBody
        }
    }

    private fun decodeUrlSafeBase64ToString(encoded: String): String {
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP)
            String(bytes, Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun stripHtml(html: String): String {
        return html
            .replace(Regex("(?is)<style.*?</style>"), " ")
            .replace(Regex("(?is)<script.*?</script>"), " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|tr|li|h[1-6]|td)>"), "\n")
            .replace(Regex("<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace(Regex("[ \\t]{2,}"), " ")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    companion object {
        fun buildStatementSearchQuery(sinceEpochSeconds: Long): String = buildString {
            append("has:attachment filename:pdf ")
            append(
                "(\"credit card\" OR \"card statement\" OR \"creditcard\" OR \"e-statement\" OR \"monthly statement\" OR \"statement of account\" " +
                    "OR \"scapia\" OR \"federal bank\" OR \"hdfc\" OR \"icici\" OR \"axis\" OR \"indusind\" OR \"sbicard\" OR \"sbi card\" " +
                    "OR \"kotak\" OR \"idfc\" OR \"amex\" OR \"american express\" OR \"onecard\" OR \"rbl\" OR \"hsbc\" OR \"standard chartered\" OR \"yes bank\" OR \"au bank\" OR \"bobcard\") "
            )
            append(
                "-\"savings account\" -\"current account\" -\"mutual fund\" -demat -nsdl -cdsl " +
                    "-\"electricity bill\" -\"broadband bill\" -\"tax invoice\" -\"salary slip\" -payslip "
            )
            if (sinceEpochSeconds > 0L) {
                // Subtract 2 days as a timezone & month-boundary safety buffer; exact cutoff is enforced locally
                val safeAfter = (sinceEpochSeconds - 2L * 86_400L).coerceAtLeast(0L)
                append("after:$safeAfter")
            }
        }

        fun prioritizePdfAttachments(pdfs: List<GmailPdfAttachment>): List<GmailPdfAttachment> {
            val ignoreFilenameWords = listOf("terms", "mitc", "brochure", "offer", "tnc", "faq", "guide", "welcome", "privacy")
            val statementFilenameWords = listOf("statement", "stmt", "bill", "card", "cc_", "estmt", "e-stmt", "scapia", "hdfc", "icici", "axis", "sbi", "indus", "kotak", "idfc", "amex", "onecard")

            return pdfs
                .filter { pdf ->
                    val lower = pdf.filename.lowercase(Locale.ROOT)
                    // Skip obvious tiny placeholder PDFs (< 1.5 KB) when size metadata is reported
                    val tooSmall = pdf.sizeBytes in 1..1500
                    !tooSmall && !(ignoreFilenameWords.any { lower.contains(it) } && !statementFilenameWords.any { lower.contains(it) })
                }
                .sortedByDescending { pdf ->
                    val lower = pdf.filename.lowercase(Locale.ROOT)
                    var score = 0
                    if (statementFilenameWords.any { lower.contains(it) }) score += 10
                    if (Regex("""\d{4}""").containsMatchIn(lower)) score += 3
                    if (ignoreFilenameWords.any { lower.contains(it) }) score -= 10
                    score
                }
        }
    }
}
