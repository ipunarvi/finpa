package com.example.finpa.data.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.finpa.domain.model.BankIssuer
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.vaultDataStore: DataStore<Preferences> by preferencesDataStore(name = "finpa_password_vault")

data class UserPasswordProfile(
    val fullName: String = "",
    val dobDdMmYyyy: String = "", // DDMMYYYY
    val mobileLast4: String = "",
    val panNumber: String = ""
) {
    fun isConfigured(): Boolean =
        fullName.trim().length >= 3 && dobDdMmYyyy.filter { it.isDigit() }.length == 8
}

/**
 * Encrypts per-card PDF passwords and auto-unlock profile attributes
 * using an Android Keystore-backed AES-256-GCM key.
 */
class CardPasswordVault(private val context: Context) {

    private val keyAlias = "finpa_pdf_vault_aes_key"
    private val keyPrefix = "card_pwd_"

    private val profileNameKey = stringPreferencesKey("profile_full_name")
    private val profileDobKey = stringPreferencesKey("profile_dob")
    private val profileMobileKey = stringPreferencesKey("profile_mobile_last4")
    private val profilePanKey = stringPreferencesKey("profile_pan")
    private val cloudSyncPassphraseKey = stringPreferencesKey("cloud_sync_passphrase")

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String? {
        if (encoded.isEmpty()) return null
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            val iv = combined.copyOfRange(0, 12)
            val cipherBytes = combined.copyOfRange(12, combined.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun saveCardPassword(vaultKey: String, password: String) {
        if (vaultKey.isBlank() || password.isBlank()) return
        val prefKey = stringPreferencesKey("$keyPrefix$vaultKey")
        val encrypted = encrypt(password)
        context.vaultDataStore.edit { prefs ->
            prefs[prefKey] = encrypted
        }
    }

    suspend fun getCardPassword(vaultKey: String): String? {
        if (vaultKey.isBlank()) return null
        val prefKey = stringPreferencesKey("$keyPrefix$vaultKey")
        val encoded = context.vaultDataStore.data.first()[prefKey] ?: return null
        return decrypt(encoded)
    }

    suspend fun getSavedPasswordsForIssuer(issuer: BankIssuer): List<String> {
        val prefs = context.vaultDataStore.data.first()
        val issuerPrefix = "$keyPrefix${issuer.name}"
        val exactIssuer = mutableListOf<String>()
        val otherSaved = mutableListOf<String>()

        for ((key, value) in prefs.asMap()) {
            val name = key.name
            if (!name.startsWith(keyPrefix)) continue
            val encoded = value as? String ?: continue
            val plain = decrypt(encoded)?.takeIf { it.isNotBlank() } ?: continue
            if (name.startsWith(issuerPrefix)) {
                exactIssuer.add(plain)
            } else {
                otherSaved.add(plain)
            }
        }
        return (exactIssuer + otherSaved).distinct()
    }

    suspend fun deleteCardPassword(vaultKey: String) {
        val prefKey = stringPreferencesKey("$keyPrefix$vaultKey")
        context.vaultDataStore.edit { prefs ->
            prefs.remove(prefKey)
        }
    }

    fun observeSavedVaultKeys(): Flow<Set<String>> {
        return context.vaultDataStore.data.map { prefs ->
            prefs.asMap().keys
                .map { it.name }
                .filter { it.startsWith(keyPrefix) }
                .map { it.removePrefix(keyPrefix) }
                .toSet()
        }
    }

    suspend fun saveUserProfile(profile: UserPasswordProfile) {
        context.vaultDataStore.edit { prefs ->
            prefs[profileNameKey] = encrypt(profile.fullName.trim())
            prefs[profileDobKey] = encrypt(profile.dobDdMmYyyy.filter { it.isDigit() })
            prefs[profileMobileKey] = encrypt(profile.mobileLast4.filter { it.isDigit() }.takeLast(4))
            prefs[profilePanKey] = encrypt(profile.panNumber.trim().uppercase())
        }
    }

    suspend fun getUserProfile(): UserPasswordProfile {
        val prefs = context.vaultDataStore.data.first()
        return parseProfile(prefs)
    }

    fun observeUserProfile(): Flow<UserPasswordProfile> {
        return context.vaultDataStore.data.map { prefs -> parseProfile(prefs) }
    }

    suspend fun saveCloudSyncPassphrase(passphrase: String?) {
        context.vaultDataStore.edit { prefs ->
            if (passphrase.isNullOrBlank()) {
                prefs.remove(cloudSyncPassphraseKey)
            } else {
                prefs[cloudSyncPassphraseKey] = encrypt(passphrase.trim())
            }
        }
    }

    suspend fun getCloudSyncPassphrase(): String? {
        val encoded = context.vaultDataStore.data.first()[cloudSyncPassphraseKey] ?: return null
        return decrypt(encoded)?.takeIf { it.isNotBlank() }
    }

    fun observeHasCloudSyncPassphrase(): Flow<Boolean> {
        return context.vaultDataStore.data.map { prefs ->
            !prefs[cloudSyncPassphraseKey].isNullOrBlank()
        }
    }

    private fun parseProfile(prefs: Preferences): UserPasswordProfile {
        return UserPasswordProfile(
            fullName = prefs[profileNameKey]?.let { decrypt(it) }.orEmpty(),
            dobDdMmYyyy = prefs[profileDobKey]?.let { decrypt(it) }.orEmpty(),
            mobileLast4 = prefs[profileMobileKey]?.let { decrypt(it) }.orEmpty(),
            panNumber = prefs[profilePanKey]?.let { decrypt(it) }.orEmpty()
        )
    }
}
