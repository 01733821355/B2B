package com.example.bdbusiness.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Isolated Firestore repository for BD Business & Offers.
 * Strictly binds to the provisioned named database ID from firebase_applet_config.xml.
 */
class BdRepository(private val context: Context) {

  private val databaseId: String by lazy {
    context.getString(R.string.firestore_database_id)
  }

  private val db: FirebaseFirestore by lazy {
    FirebaseFirestore.getInstance(databaseId)
  }

  private val httpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()
  }

  private val est = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE

  fun currentUid(): String? = Firebase.auth.currentUser?.uid
  fun currentEmail(): String? = Firebase.auth.currentUser?.email

  // ===== Admin Check =====
  suspend fun checkIsAdmin(uid: String, email: String?, emailVerified: Boolean): Boolean {
    if (emailVerified && email.equals(BdConstants.BOOTSTRAP_ADMIN_EMAIL, ignoreCase = true)) {
      return true
    }
    return try {
      val doc = db.collection("admins").document(uid).get().await()
      doc.exists()
    } catch (_: Exception) {
      false
    }
  }

  // ===== Real-time Streams =====
  fun observeBusinesses(): Flow<List<BdBusiness>> =
    db.collection("businesses")
      .orderBy("updatedAt", Query.Direction.DESCENDING)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdBusiness::class.java, est) } }

  fun observeOffers(): Flow<List<BdOffer>> =
    db.collection("offers")
      .orderBy("updatedAt", Query.Direction.DESCENDING)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdOffer::class.java, est) } }

  fun observeSavedBusinesses(uid: String): Flow<List<BdSavedBusiness>> =
    db.collection("savedBusinesses")
      .whereEqualTo("userId", uid)
      .orderBy("savedAt", Query.Direction.DESCENDING)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdSavedBusiness::class.java, est) } }

  fun observeSavedOffers(uid: String): Flow<List<BdSavedOffer>> =
    db.collection("savedOffers")
      .whereEqualTo("userId", uid)
      .orderBy("savedAt", Query.Direction.DESCENDING)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdSavedOffer::class.java, est) } }

  fun observeSearchHistory(uid: String): Flow<List<BdSearchHistory>> =
    db.collection("searchHistory")
      .whereEqualTo("userId", uid)
      .orderBy("createdAt", Query.Direction.DESCENDING)
      .limit(50)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdSearchHistory::class.java, est) } }

  fun observeNotifications(uid: String): Flow<List<BdNotification>> =
    db.collection("notifications")
      .whereEqualTo("userId", uid)
      .orderBy("createdAt", Query.Direction.DESCENDING)
      .limit(60)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdNotification::class.java, est) } }

  fun observeUserReports(uid: String, isAdmin: Boolean): Flow<List<BdUserReport>> {
    val query = if (isAdmin) {
      db.collection("userReports").orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
    } else {
      db.collection("userReports")
        .whereEqualTo("userId", uid)
        .orderBy("createdAt", Query.Direction.DESCENDING)
        .limit(50)
    }
    return query.snapshots().map { snap ->
      snap.documents.mapNotNull { it.toObject(BdUserReport::class.java, est) }
    }
  }

  fun observeSources(): Flow<List<BdDataSource>> =
    db.collection("sources")
      .orderBy("updatedAt", Query.Direction.DESCENDING)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdDataSource::class.java, est) } }

  fun observeAdminLogs(): Flow<List<BdAdminLog>> =
    db.collection("adminLogs")
      .orderBy("createdAt", Query.Direction.DESCENDING)
      .limit(100)
      .snapshots()
      .map { snap -> snap.documents.mapNotNull { it.toObject(BdAdminLog::class.java, est) } }

  // ===== Saved Items Mutations =====
  suspend fun toggleSaveBusiness(business: BdBusiness, currentlySaved: Boolean): Result<Unit> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    val docId = "${uid}_${business.id}"
    return try {
      val ref = db.collection("savedBusinesses").document(docId)
      if (currentlySaved) {
        ref.delete().await()
      } else {
        ref.set(
          mapOf(
            "userId" to uid,
            "businessId" to business.id,
            "companyName" to business.companyName.take(200),
            "district" to business.district.take(80),
            "businessCategory" to business.businessCategory.take(60),
            "savedAt" to FieldValue.serverTimestamp()
          )
        ).await()
      }
      Result.success(Unit)
    } catch (e: Exception) {
      handleBdFirestoreError(e, if (currentlySaved) BdOperationType.DELETE else BdOperationType.CREATE, "savedBusinesses/$docId")
      Result.failure(e)
    }
  }

  suspend fun toggleSaveOffer(offer: BdOffer, currentlySaved: Boolean): Result<Unit> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    val docId = "${uid}_${offer.id}"
    return try {
      val ref = db.collection("savedOffers").document(docId)
      if (currentlySaved) {
        ref.delete().await()
      } else {
        ref.set(
          mapOf(
            "userId" to uid,
            "offerId" to offer.id,
            "title" to offer.title.take(220),
            "merchantName" to offer.merchantName.take(150),
            "validUntil" to offer.validUntil.take(30),
            "savedAt" to FieldValue.serverTimestamp()
          )
        ).await()
      }
      Result.success(Unit)
    } catch (e: Exception) {
      handleBdFirestoreError(e, if (currentlySaved) BdOperationType.DELETE else BdOperationType.CREATE, "savedOffers/$docId")
      Result.failure(e)
    }
  }

  // ===== Search History =====
  suspend fun recordSearch(queryText: String, moduleType: String, district: String = "", category: String = ""): Result<Unit> {
    val uid = currentUid() ?: return Result.success(Unit)
    val clean = queryText.trim().take(200)
    if (clean.length < 2) return Result.success(Unit)
    return try {
      val ref = db.collection("searchHistory").document()
      ref.set(
        mapOf(
          "userId" to uid,
          "queryText" to clean,
          "moduleType" to if (moduleType == "OFFER") "OFFER" else "BUSINESS",
          "district" to district.take(80),
          "category" to category.take(80),
          "createdAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: Exception) {
      handleBdFirestoreError(e, BdOperationType.CREATE, "searchHistory")
      Result.failure(e)
    }
  }

  suspend fun deleteSearchHistoryItem(id: String): Result<Unit> = try {
    db.collection("searchHistory").document(id).delete().await()
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "searchHistory/$id")
    Result.failure(e)
  }

  // ===== Notifications =====
  suspend fun markNotificationRead(id: String): Result<Unit> = try {
    db.collection("notifications").document(id).update("readState", "READ").await()
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.UPDATE, "notifications/$id")
    Result.failure(e)
  }

  suspend fun deleteNotification(id: String): Result<Unit> = try {
    db.collection("notifications").document(id).delete().await()
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "notifications/$id")
    Result.failure(e)
  }

  suspend fun createUserNotification(title: String, body: String, notifType: String, targetId: String = ""): Result<Unit> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    return try {
      db.collection("notifications").document().set(
        mapOf(
          "userId" to uid,
          "title" to title.take(160),
          "body" to body.take(600),
          "notifType" to notifType,
          "targetId" to targetId.take(128),
          "readState" to "UNREAD",
          "createdAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: Exception) {
      handleBdFirestoreError(e, BdOperationType.CREATE, "notifications")
      Result.failure(e)
    }
  }

  // ===== User Reports =====
  suspend fun submitUserReport(
    targetType: String,
    targetId: String,
    targetTitle: String,
    reason: String,
    details: String
  ): Result<Unit> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    val email = currentEmail().orEmpty()
    return try {
      val ref = db.collection("userReports").document()
      ref.set(
        mapOf(
          "userId" to uid,
          "userEmail" to email.take(150),
          "targetType" to if (targetType == "BUSINESS") "BUSINESS" else "OFFER",
          "targetId" to targetId.take(128),
          "targetTitle" to targetTitle.take(220),
          "reason" to if (reason in BdConstants.REPORT_REASONS) reason else "OTHER",
          "details" to details.trim().take(1000),
          "status" to "OPEN",
          "adminNote" to "",
          "createdAt" to FieldValue.serverTimestamp(),
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
      Result.success(Unit)
    } catch (e: Exception) {
      handleBdFirestoreError(e, BdOperationType.CREATE, "userReports")
      Result.failure(e)
    }
  }

  suspend fun deleteOwnOpenReport(reportId: String): Result<Unit> = try {
    db.collection("userReports").document(reportId).delete().await()
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "userReports/$reportId")
    Result.failure(e)
  }

  // ===== Admin CRUD Operations =====
  suspend fun saveBusiness(business: BdBusiness): Result<String> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    return try {
      val isNew = business.id.isBlank()
      val ref = if (isNew) db.collection("businesses").document() else db.collection("businesses").document(business.id)
      if (isNew) {
        ref.set(business.toCreateMap(uid)).await()
        appendAdminLog("CREATE_BUSINESS", "BUSINESS", ref.id, "Added business: ${business.companyName}")
      } else {
        ref.update(business.toUpdateMap()).await()
        appendAdminLog("UPDATE_BUSINESS", "BUSINESS", ref.id, "Updated business: ${business.companyName}")
      }
      Result.success(ref.id)
    } catch (e: Exception) {
      handleBdFirestoreError(e, BdOperationType.WRITE, "businesses/${business.id}")
      Result.failure(e)
    }
  }

  suspend fun deleteBusiness(business: BdBusiness): Result<Unit> = try {
    db.collection("businesses").document(business.id).delete().await()
    appendAdminLog("DELETE_BUSINESS", "BUSINESS", business.id, "Deleted business: ${business.companyName}")
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "businesses/${business.id}")
    Result.failure(e)
  }

  suspend fun saveOffer(offer: BdOffer): Result<String> {
    val uid = currentUid() ?: return Result.failure(IllegalStateException("Sign in required."))
    return try {
      val isNew = offer.id.isBlank()
      val ref = if (isNew) db.collection("offers").document() else db.collection("offers").document(offer.id)
      if (isNew) {
        ref.set(offer.toCreateMap(uid)).await()
        appendAdminLog("CREATE_OFFER", "OFFER", ref.id, "Added offer: ${offer.title}")
      } else {
        ref.update(offer.toUpdateMap()).await()
        appendAdminLog("UPDATE_OFFER", "OFFER", ref.id, "Updated offer: ${offer.title}")
      }
      Result.success(ref.id)
    } catch (e: Exception) {
      handleBdFirestoreError(e, BdOperationType.WRITE, "offers/${offer.id}")
      Result.failure(e)
    }
  }

  suspend fun updateOfferStatus(offer: BdOffer, newStatus: String, verificationStatus: String): Result<Unit> = try {
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    db.collection("offers").document(offer.id).update(
      mapOf(
        "offerStatus" to newStatus,
        "verificationStatus" to verificationStatus,
        "lastVerifiedDate" to today,
        "updatedAt" to FieldValue.serverTimestamp()
      )
    ).await()
    appendAdminLog("STATUS_OFFER", "OFFER", offer.id, "Set ${offer.title} -> $newStatus / $verificationStatus")
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.UPDATE, "offers/${offer.id}")
    Result.failure(e)
  }

  suspend fun deleteOffer(offer: BdOffer): Result<Unit> = try {
    db.collection("offers").document(offer.id).delete().await()
    appendAdminLog("DELETE_OFFER", "OFFER", offer.id, "Deleted offer: ${offer.title}")
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "offers/${offer.id}")
    Result.failure(e)
  }

  suspend fun reviewReport(report: BdUserReport, status: String, note: String): Result<Unit> = try {
    db.collection("userReports").document(report.id).update(
      mapOf(
        "status" to status,
        "adminNote" to note.trim().take(500),
        "updatedAt" to FieldValue.serverTimestamp()
      )
    ).await()
    appendAdminLog("REVIEW_REPORT", "REPORT", report.id, "Report ${report.targetTitle} marked $status")
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.UPDATE, "userReports/${report.id}")
    Result.failure(e)
  }

  suspend fun saveDataSource(source: BdDataSource): Result<String> = try {
    val isNew = source.id.isBlank()
    val ref = if (isNew) db.collection("sources").document() else db.collection("sources").document(source.id)
    val payload = mutableMapOf<String, Any>(
      "name" to source.name.trim().take(160),
      "sourceType" to source.sourceType,
      "category" to source.category.trim().take(80),
      "url" to source.url.trim().take(400),
      "enabledState" to source.enabledState,
      "lastRunAt" to source.lastRunAt.take(40),
      "lastStatus" to source.lastStatus,
      "lastError" to source.lastError.take(500),
      "itemsCollected" to source.itemsCollected.coerceIn(0, 100000),
      "updatedAt" to FieldValue.serverTimestamp()
    )
    if (isNew) {
      payload["createdAt"] = FieldValue.serverTimestamp()
      ref.set(payload).await()
      appendAdminLog("CREATE_SOURCE", "SOURCE", ref.id, "Added source: ${source.name}")
    } else {
      ref.update(payload).await()
      appendAdminLog("UPDATE_SOURCE", "SOURCE", ref.id, "Updated source: ${source.name}")
    }
    Result.success(ref.id)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.WRITE, "sources/${source.id}")
    Result.failure(e)
  }

  suspend fun deleteDataSource(source: BdDataSource): Result<Unit> = try {
    db.collection("sources").document(source.id).delete().await()
    appendAdminLog("DELETE_SOURCE", "SOURCE", source.id, "Removed source: ${source.name}")
    Result.success(Unit)
  } catch (e: Exception) {
    handleBdFirestoreError(e, BdOperationType.DELETE, "sources/${source.id}")
    Result.failure(e)
  }

  /**
   * Admin-triggered ingestion from an authorized public JSON/API feed.
   * Respects HTTPS requirement, rate limits, duplicate hashes, and labels imported items UNVERIFIED
   * until manually verified by an admin.
   */
  suspend fun syncPublicJsonSource(source: BdDataSource, existingHashes: Set<String>): Result<Int> =
    withContext(Dispatchers.IO) {
      val nowIso = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
      if (!source.url.startsWith("https://")) {
        updateSourceRunStatus(source.id, nowIso, "FAILED", "Only HTTPS authorized sources are allowed.", 0)
        return@withContext Result.failure(IllegalArgumentException("Only HTTPS URLs are permitted."))
      }
      val uid = currentUid() ?: return@withContext Result.failure(IllegalStateException("Sign in required."))
      try {
        val req = Request.Builder()
          .url(source.url)
          .header("User-Agent", "BDBusinessOffers/1.0 (+authorized-api-client)")
          .build()
        val bodyStr = httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
          resp.body?.string().orEmpty()
        }
        val itemsArray = parseOffersJsonArray(bodyStr)
        var added = 0
        for (i in 0 until minOf(itemsArray.length(), 25)) {
          val obj = itemsArray.optJSONObject(i) ?: continue
          val title = obj.optString("title").trim()
          val merchant = obj.optString("merchantName", obj.optString("merchant")).trim()
          if (title.isBlank() || merchant.isBlank()) continue
          val offer = BdOffer(
            title = title,
            description = obj.optString("description"),
            merchantName = merchant,
            bankName = obj.optString("bankName", obj.optString("bank")),
            cardType = obj.optString("cardType"),
            offerType = obj.optString("offerType", "Other"),
            category = obj.optString("category", source.category.ifBlank { "Other" }),
            discountText = obj.optString("discountText", obj.optString("discount")),
            cashbackPercent = obj.optDouble("cashbackPercent", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            promoCode = obj.optString("promoCode"),
            division = obj.optString("division", "Dhaka"),
            district = obj.optString("district", "Dhaka"),
            area = obj.optString("area"),
            validFrom = obj.optString("validFrom"),
            validUntil = obj.optString("validUntil"),
            terms = obj.optString("terms"),
            sourceName = source.name,
            sourceLink = obj.optString("sourceLink", source.url),
            verificationStatus = "UNVERIFIED",
            offerStatus = "ACTIVE",
            lastVerifiedDate = ""
          )
          val hash = offer.computeDuplicateHash()
          if (hash in existingHashes) continue
          db.collection("offers").document().set(offer.copy(duplicateHash = hash).toCreateMap(uid)).await()
          added++
        }
        updateSourceRunStatus(source.id, nowIso, "OK", "", added)
        appendAdminLog("SYNC_SOURCE", "SOURCE", source.id, "Synced $added new item(s) from ${source.name}")
        Result.success(added)
      } catch (e: Exception) {
        updateSourceRunStatus(source.id, nowIso, "FAILED", e.message ?: "Sync failed", 0)
        Result.failure(e)
      }
    }

  private fun parseOffersJsonArray(raw: String): JSONArray {
    val trimmed = raw.trim()
    return when {
      trimmed.startsWith("[") -> JSONArray(trimmed)
      trimmed.startsWith("{") -> {
        val root = JSONObject(trimmed)
        root.optJSONArray("offers") ?: root.optJSONArray("items") ?: root.optJSONArray("data") ?: JSONArray()
      }
      else -> JSONArray()
    }
  }

  private suspend fun updateSourceRunStatus(sourceId: String, lastRunAt: String, status: String, error: String, collected: Int) {
    try {
      db.collection("sources").document(sourceId).update(
        mapOf(
          "lastRunAt" to lastRunAt,
          "lastStatus" to status,
          "lastError" to error.take(500),
          "itemsCollected" to collected,
          "updatedAt" to FieldValue.serverTimestamp()
        )
      ).await()
    } catch (_: Exception) {
    }
  }

  private suspend fun appendAdminLog(action: String, targetType: String, targetId: String, summary: String) {
    val uid = currentUid() ?: return
    val email = currentEmail().orEmpty()
    try {
      db.collection("adminLogs").document().set(
        mapOf(
          "adminUid" to uid,
          "adminEmail" to email.take(150),
          "action" to action.take(100),
          "targetType" to targetType.take(60),
          "targetId" to targetId.take(128),
          "summary" to summary.take(500),
          "createdAt" to FieldValue.serverTimestamp()
        )
      ).await()
    } catch (_: Exception) {
    }
  }
}
