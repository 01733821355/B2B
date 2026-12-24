package com.example.bdbusiness.data

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

enum class BdOperationType {
  CREATE, UPDATE, DELETE, LIST, GET, WRITE
}

fun handleBdFirestoreError(
  error: Exception,
  operationType: BdOperationType,
  path: String
) {
  if (error is CancellationException) throw error
  val auth = Firebase.auth
  val payload = JSONObject().apply {
    put("error", error.message ?: error.toString())
    put("operationType", operationType.name)
    put("path", path)
    put("authInfo", JSONObject().apply {
      put("userId", auth.currentUser?.uid)
      put("email", auth.currentUser?.email)
      put("emailVerified", auth.currentUser?.isEmailVerified ?: false)
    })
  }
  Log.e("BdFirestoreError", payload.toString(), error)
}

fun unwrapFirestoreErrorMessage(error: Throwable, fallback: String = "Unable to sync data right now."): String {
  var current: Throwable? = error
  while (current != null) {
    if (current is FirebaseFirestoreException) {
      return when (current.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> "Permission denied. Check your Google sign-in or admin role."
        FirebaseFirestoreException.Code.UNAVAILABLE -> "Cloud service unavailable. Check internet connection."
        FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "Firestore index or setup required."
        else -> current.localizedMessage ?: fallback
      }
    }
    current = current.cause
  }
  return error.localizedMessage ?: fallback
}
