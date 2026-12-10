package com.example.access

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object GoogleAuthHelper {

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    fun checkPendingBrowserSignIn(
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit
    ) {
        if (Firebase.auth.currentUser != null) {
            onAuthSuccess()
            return
        }
        val pendingTask = Firebase.auth.pendingAuthResult ?: return
        pendingTask
            .addOnSuccessListener {
                if (Firebase.auth.currentUser != null) {
                    onAuthSuccess()
                }
            }
            .addOnFailureListener { e ->
                Log.e("Auth", "Pending Google OAuth sign-in failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed.")
            }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        scope: CoroutineScope,
        onAuthCancelled: (String) -> Unit = {}
    ) {
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            signInWithGoogleBrowser(
                context = context,
                onAuthSuccess = onAuthSuccess,
                onAuthError = onAuthError,
                scope = scope
            )
            return
        }

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val primaryRequest = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        scope.launch {
            val activity = context.findActivity()
            val hostContext: Context = activity ?: context
            try {
                val cred = try {
                    credentialManager.getCredential(hostContext, primaryRequest).credential
                } catch (primaryErr: GetCredentialException) {
                    if (primaryErr is GetCredentialCancellationException) {
                        throw primaryErr
                    }
                    Log.w("Auth", "Primary Google sign-in failed, retrying with GetGoogleIdOption", primaryErr)
                    val fallbackOption = GetGoogleIdOption.Builder()
                        .setFilterByAuthorizedAccounts(false)
                        .setServerClientId(clientId)
                        .setAutoSelectEnabled(false)
                        .build()
                    val fallbackRequest = GetCredentialRequest.Builder()
                        .addCredentialOption(fallbackOption)
                        .build()
                    credentialManager.getCredential(hostContext, fallbackRequest).credential
                }

                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(
                        GoogleAuthProvider.getCredential(token, null)
                    ).awaitTask()
                    onAuthSuccess()
                } else {
                    onAuthError("Unexpected credential type returned. Try 'Sign in via Google Browser' below.")
                }
            } catch (e: GetCredentialCancellationException) {
                val rawMsg = e.message.orEmpty().trim()
                Log.w("Auth", "Google Sign-In cancelled/dismissed: $rawMsg", e)
                val detail = if (rawMsg.isNotBlank() && !rawMsg.contains("cancelled by the user", ignoreCase = true) && !rawMsg.contains("canceled by the user", ignoreCase = true)) {
                    "Google Sign-In did not complete ($rawMsg). Please tap 'Sign in via Google Browser' below."
                } else {
                    "Google account popup closed without completing sign-in. If it closed after you picked an account, tap 'Sign in via Google Browser' below."
                }
                onAuthCancelled(detail)
            } catch (e: NoCredentialException) {
                Log.w("Auth", "NoCredentialException; falling back to Google Browser OAuth", e)
                if (activity != null) {
                    signInWithGoogleBrowser(
                        context = activity,
                        onAuthSuccess = onAuthSuccess,
                        onAuthError = onAuthError,
                        scope = scope
                    )
                } else {
                    onAuthError("No Google account credential returned. Tap 'Sign in via Google Browser' below.")
                }
            } catch (e: GetCredentialException) {
                Log.w("Auth", "CredentialManager failed (${e.type}); falling back to Google Browser OAuth", e)
                if (activity != null) {
                    signInWithGoogleBrowser(
                        context = activity,
                        onAuthSuccess = onAuthSuccess,
                        onAuthError = onAuthError,
                        scope = scope
                    )
                } else {
                    onAuthError(e.localizedMessage ?: "Google Sign-In failed. Tap 'Sign in via Google Browser' below.")
                }
            } catch (e: Exception) {
                Log.e("Auth", "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "Google Sign-In failed. Check internet connection and try again.")
            }
        }
    }

    fun signInWithGoogleBrowser(
        context: Context,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        scope: CoroutineScope
    ) {
        val activity = context.findActivity()
        if (activity == null) {
            onAuthError("Unable to open Google sign-in window from this screen.")
            return
        }
        val provider = OAuthProvider.newBuilder("google.com")
            .setScopes(listOf("email", "profile"))
            .addCustomParameter("prompt", "select_account")
            .build()

        scope.launch {
            try {
                Firebase.auth.startActivityForSignInWithProvider(activity, provider).awaitTask()
                if (Firebase.auth.currentUser != null) {
                    onAuthSuccess()
                } else {
                    onAuthError("Google sign-in did not return an authenticated account.")
                }
            } catch (e: Exception) {
                Log.e("Auth", "Browser Google OAuth sign-in failed", e)
                onAuthError(e.localizedMessage ?: "Google Browser Sign-In failed. Check internet and try again.")
            }
        }
    }

    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w("Auth", "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                    onSignOutComplete()
                }
            }
        }
    }
}
