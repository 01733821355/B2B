package com.example.bdbusiness.data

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
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Isolated Google Sign-In helper using Jetpack Credential Manager.
 * Completely separate from RM Suite's existing AuthRepository / LoginScreen.
 */
object BdAuthHelper {
  private const val TAG = "BdAuthHelper"

  fun Context?.findActivity(): Activity? {
    var ctx = this
    while (ctx is ContextWrapper) {
      if (ctx is Activity) return ctx
      ctx = ctx.baseContext
    }
    return null
  }

  private fun webClientId(context: Context): String {
    return try {
      context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
      ""
    }
  }

  suspend fun attemptAutoSignIn(context: Context): Result<FirebaseUser?> {
    val activity = context.findActivity() ?: return Result.success(null)
    val clientId = webClientId(context)
    if (clientId.isBlank()) return Result.success(null)

    val credentialManager = CredentialManager.create(activity)
    return try {
      val option = GetGoogleIdOption.Builder()
        .setServerClientId(clientId)
        .setFilterByAuthorizedAccounts(true)
        .setAutoSelectEnabled(true)
        .build()
      val request = GetCredentialRequest.Builder()
        .addCredentialOption(option)
        .build()
      val result = credentialManager.getCredential(activity, request)
      signInWithCredential(result.credential)
    } catch (_: NoCredentialException) {
      Result.success(null)
    } catch (_: GetCredentialCancellationException) {
      Result.success(null)
    } catch (e: CancellationException) {
      throw e
    } catch (e: GetCredentialException) {
      Log.w(TAG, "Silent Google auto sign-in unavailable: ${e.message}")
      Result.success(null)
    } catch (e: Exception) {
      Log.w(TAG, "Auto sign-in skipped: ${e.message}")
      Result.success(null)
    }
  }

  suspend fun signInWithGoogleInteractive(context: Context): Result<FirebaseUser> {
    val activity = context.findActivity()
      ?: return Result.failure(IllegalStateException("Unable to open sign-in screen from this context."))
    val clientId = webClientId(context)
    if (clientId.isBlank()) {
      return Result.failure(IllegalStateException("Google Sign-In client ID is not configured."))
    }

    val credentialManager = CredentialManager.create(activity)
    return try {
      val option = GetSignInWithGoogleOption.Builder(clientId).build()
      val request = GetCredentialRequest.Builder()
        .addCredentialOption(option)
        .build()
      val result = credentialManager.getCredential(activity, request)
      val userResult = signInWithCredential(result.credential)
      val user = userResult.getOrThrow()
        ?: return Result.failure(IllegalStateException("Google sign-in completed without a user account."))
      Result.success(user)
    } catch (_: GetCredentialCancellationException) {
      Result.failure(Exception("Sign-in cancelled."))
    } catch (e: CancellationException) {
      throw e
    } catch (e: GoogleIdTokenParsingException) {
      Log.e(TAG, "Google ID token parsing failed", e)
      Result.failure(Exception("Could not verify Google account token."))
    } catch (e: GetCredentialException) {
      Log.e(TAG, "Credential Manager error", e)
      Result.failure(Exception(e.errorMessage?.toString() ?: "Google sign-in failed."))
    } catch (e: Exception) {
      Log.e(TAG, "Unexpected sign-in error", e)
      Result.failure(e)
    }
  }

  private suspend fun signInWithCredential(credential: androidx.credentials.Credential): Result<FirebaseUser?> {
    if (credential is CustomCredential &&
      credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
      val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
      val firebaseCred = GoogleAuthProvider.getCredential(googleIdTokenCredential.idToken, null)
      val authResult = Firebase.auth.signInWithCredential(firebaseCred).await()
      return Result.success(authResult.user)
    }
    return Result.failure(IllegalStateException("Unsupported credential type returned."))
  }

  suspend fun signOut(context: Context) {
    withContext(NonCancellable) {
      try {
        CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest())
      } catch (e: Exception) {
        Log.w(TAG, "clearCredentialState warning: ${e.message}")
      }
      Firebase.auth.signOut()
    }
  }
}
