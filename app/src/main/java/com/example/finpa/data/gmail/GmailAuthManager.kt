package com.example.finpa.data.gmail

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

sealed interface GmailAuthResult {
    data class Authorized(val accessToken: String) : GmailAuthResult
    data class NeedsConsent(val pendingIntent: PendingIntent) : GmailAuthResult
    data class Error(val message: String) : GmailAuthResult
}

/**
 * Handles Google OAuth2 authorization via Play Services AuthorizationClient for:
 * 1. Gmail readonly access (fetching credit card statement PDFs)
 * 2. Google Drive appDataFolder access (private, hidden cross-device cloud backup)
 *
 * Scopes are requested independently so Gmail sync never breaks if Drive API isn't
 * enabled yet, and an Android Studio Emulator can restore from Drive without needing Gmail access.
 */
class GmailAuthManager(private val context: Context) {

    private val gmailReadonlyScope = Scope("https://www.googleapis.com/auth/gmail.readonly")
    private val driveAppDataScope = Scope("https://www.googleapis.com/auth/drive.appdata")

    suspend fun requestAuthorization(): GmailAuthResult = requestScopes(listOf(gmailReadonlyScope))

    suspend fun requestDriveAuthorization(): GmailAuthResult = requestScopes(listOf(driveAppDataScope))

    suspend fun getAccessTokenSilently(): String? {
        return when (val result = requestAuthorization()) {
            is GmailAuthResult.Authorized -> result.accessToken
            else -> null
        }
    }

    suspend fun getDriveAccessTokenSilently(): String? {
        return when (val result = requestDriveAuthorization()) {
            is GmailAuthResult.Authorized -> result.accessToken
            else -> null
        }
    }

    private suspend fun requestScopes(scopes: List<Scope>): GmailAuthResult {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(scopes)
                .build()

            val result = Identity.getAuthorizationClient(context)
                .authorize(request)
                .await()

            when {
                result.hasResolution() && result.pendingIntent != null -> {
                    GmailAuthResult.NeedsConsent(result.pendingIntent!!)
                }
                !result.accessToken.isNullOrBlank() -> {
                    GmailAuthResult.Authorized(result.accessToken!!)
                }
                else -> {
                    GmailAuthResult.Error("No access token returned. Verify Google Cloud OAuth Client ID and SHA-1.")
                }
            }
        } catch (e: Exception) {
            GmailAuthResult.Error(
                e.localizedMessage
                    ?: "Google authorization failed. Verify Google Cloud OAuth Client ID and enabled APIs."
            )
        }
    }

    fun parseAuthorizationIntent(data: Intent?): GmailAuthResult {
        if (data == null) return GmailAuthResult.Error("Authorization cancelled")
        return try {
            val authResult = Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(data)
            val token = authResult.accessToken
            if (!token.isNullOrBlank()) {
                GmailAuthResult.Authorized(token)
            } else {
                GmailAuthResult.Error("Authorization completed without an access token")
            }
        } catch (e: Exception) {
            GmailAuthResult.Error(e.localizedMessage ?: "Failed to read Google authorization result")
        }
    }
}
