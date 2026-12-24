package com.example.bdbusiness.data

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.os.Build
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
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.MessageDigest

sealed class BdAuthOutcome {
  data class Success(val user: FirebaseUser) : BdAuthOutcome()
  data class Cancelled(val diagnostic: String, val showSha1Hint: Boolean) : BdAuthOutcome()
  data class Failure(val message: String, val showSha1Hint: Boolean = false) : BdAuthOutcome()
}

/**
 * Isolated Google Sign-In helper using Jetpack Credential Manager.
 * Completely separate from RM Suite's existing AuthRepository / LoginScreen.
 */
object BdAuthHelper {
  private const val TAG = "BdAuthHelper"

  tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

  private fun webClientId(context: Context): String {
    return try {
      context.getString(R.string.default_web_client_id).trim()
    } catch (_: Exception) {
      ""
    }
  }

  /**
   * Computes the SHA-1 signing certificate fingerprint of the currently installed APK.
   * Useful for diagnosing GitHub-built / mismatched APK SHA-1 errors in Firebase Auth.
   */
  @Suppress("DEPRECATION")
  fun getInstalledApkSha1(context: Context): String {
    return try {
      val pm = context.packageManager
      val pkg = context.packageName
      val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        info.signingInfo?.apkContentsSigners
      } else {
        val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        info.signatures
      }
      val certBytes = signatures?.firstOrNull()?.toByteArray() ?: return "Unavailable"
      val md = MessageDigest.getInstance("SHA-1")
      val digest = md.digest(certBytes)
      digest.joinToString(":") { "%02X".format(it) }
    } catch (e: Exception) {
      Log.w(TAG, "Failed to read APK SHA-1: ${e.message}")
      "Unavailable"
    }
  }

  suspend fun attemptAutoSignIn(context: Context): FirebaseUser? {
    if (Firebase.auth.currentUser != null) return Firebase.auth.currentUser
    val activity = context.findActivity() ?: return null
    val clientId = webClientId(context)
    if (clientId.isBlank()) return null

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
      signInWithCredential(result.credential).getOrNull()
    } catch (_: NoCredentialException) {
      null
    } catch (_: GetCredentialCancellationException) {
      null
    } catch (e: CancellationException) {
      throw e
    } catch (e: GetCredentialException) {
      Log.w(TAG, "Silent Google auto sign-in unavailable: ${e.type} / ${e.errorMessage}")
      null
    } catch (e: Exception) {
      Log.w(TAG, "Auto sign-in skipped: ${e.message}")
      null
    }
  }

  /**
   * Primary interactive flow using GetSignInWithGoogleOption (1 option per request).
   */
  suspend fun signInWithGoogleInteractive(context: Context): BdAuthOutcome {
    val activity = context.findActivity()
      ?: return BdAuthOutcome.Failure("Unable to open sign-in screen from this context.")
    val clientId = webClientId(context)
    if (clientId.isBlank()) {
      return BdAuthOutcome.Failure("Google Sign-In client ID (default_web_client_id) is missing.")
    }

    val credentialManager = CredentialManager.create(activity)
    val option = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
      .addCredentialOption(option)
      .build()
    return executeCredentialRequest(credentialManager, activity, request)
  }

  /**
   * Alternative interactive picker using GetGoogleIdOption (all Google accounts on device).
   * Helps on devices where the dedicated Sign in with Google dialog is dismissed or restricted.
   */
  suspend fun signInWithGoogleIdPicker(context: Context): BdAuthOutcome {
    val activity = context.findActivity()
      ?: return BdAuthOutcome.Failure("Unable to open sign-in screen from this context.")
    val clientId = webClientId(context)
    if (clientId.isBlank()) {
      return BdAuthOutcome.Failure("Google Sign-In client ID (default_web_client_id) is missing.")
    }

    val credentialManager = CredentialManager.create(activity)
    val option = GetGoogleIdOption.Builder()
      .setServerClientId(clientId)
      .setFilterByAuthorizedAccounts(false)
      .setAutoSelectEnabled(false)
      .build()
    val request = GetCredentialRequest.Builder()
      .addCredentialOption(option)
      .build()
    return executeCredentialRequest(credentialManager, activity, request)
  }

  private suspend fun executeCredentialRequest(
    credentialManager: CredentialManager,
    activity: Activity,
    request: GetCredentialRequest
  ): BdAuthOutcome {
    return try {
      val result = credentialManager.getCredential(activity, request)
      val userResult = signInWithCredential(result.credential)
      val user = userResult.getOrThrow()
        ?: return BdAuthOutcome.Failure("Google sign-in completed without a user account.")
      BdAuthOutcome.Success(user)
    } catch (e: GetCredentialCancellationException) {
      val rawMsg = e.errorMessage?.toString()?.ifBlank { null } ?: e.message.orEmpty()
      Log.w(TAG, "Google Sign-In cancelled or dismissed: type=${e.type}, msg=$rawMsg", e)
      val lower = rawMsg.lowercase()
      val likelyConfigIssue =
        lower.contains("28444") ||
          lower.contains("developer") ||
          lower.contains("reauth") ||
          lower.contains("not set up") ||
          lower.contains("16") ||
          lower.contains("caller") ||
          lower.contains("no credentials")
      val diagnostic = if (rawMsg.isNotBlank()) rawMsg else "Cancelled or rejected by Google Play Services."
      BdAuthOutcome.Cancelled(
        diagnostic = diagnostic,
        showSha1Hint = likelyConfigIssue || rawMsg.isBlank() || lower.contains("cancelled")
      )
    } catch (e: NoCredentialException) {
      val rawMsg = e.errorMessage?.toString() ?: e.message ?: "No Google account found on this device."
      Log.w(TAG, "No Google credential available: $rawMsg", e)
      BdAuthOutcome.Failure(
        message = "No Google account available on this device. Please add a Google account in device Settings and try again.",
        showSha1Hint = true
      )
    } catch (e: CancellationException) {
      throw e
    } catch (e: GoogleIdTokenParsingException) {
      Log.e(TAG, "Google ID token parsing failed", e)
      BdAuthOutcome.Failure("Could not verify Google account token.")
    } catch (e: FirebaseAuthException) {
      Log.e(TAG, "Firebase Auth error: ${e.errorCode} / ${e.message}", e)
      BdAuthOutcome.Failure("Firebase Auth error (${e.errorCode}): ${e.localizedMessage ?: "Sign-in failed."}")
    } catch (e: GetCredentialException) {
      val rawMsg = e.errorMessage?.toString()?.ifBlank { null } ?: e.message ?: "Google sign-in failed."
      Log.e(TAG, "Credential Manager error: type=${e.type}, msg=$rawMsg", e)
      BdAuthOutcome.Failure(message = rawMsg, showSha1Hint = true)
    } catch (e: Exception) {
      Log.e(TAG, "Unexpected sign-in error", e)
      BdAuthOutcome.Failure(e.localizedMessage ?: "Google sign-in failed.", showSha1Hint = true)
    }
  }

  private suspend fun signInWithCredential(credential: androidx.credentials.Credential): Result<FirebaseUser?> {
    if (credential is CustomCredential &&
      credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
    ) {
      val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
      if (googleIdTokenCredential.idToken.isBlank()) {
        return Result.failure(IllegalStateException("Google returned an empty ID token."))
      }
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
      } finally {
        Firebase.auth.signOut()
      }
    }
  }
}
