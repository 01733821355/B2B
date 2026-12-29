package com.example.bdbusiness.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Fully local, isolated repository for BD Business & Offers.
 * Uses an atomic JSON file inside app filesDir so it works with zero Google Sign-In,
 * works completely offline, and never touches the host RM Suite Room v14 database.
 */
class BdRepository(private val context: Context) {

  private val storeFile: File by lazy { File(context.filesDir, "bd_business_offers_store.json") }
  private val lock = Any()

  private val httpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
      .connectTimeout(12, TimeUnit.SECONDS)
      .readTimeout(15, TimeUnit.SECONDS)
      .build()
  }

  private val _businesses = MutableStateFlow<List<BdBusiness>>(emptyList())
  val businesses: StateFlow<List<BdBusiness>> = _businesses.asStateFlow()

  private val _offers = MutableStateFlow<List<BdOffer>>(emptyList())
  val offers: StateFlow<List<BdOffer>> = _offers.asStateFlow()

  private val _savedBusinesses = MutableStateFlow<List<BdSavedBusiness>>(emptyList())
  val savedBusinesses: StateFlow<List<BdSavedBusiness>> = _savedBusinesses.asStateFlow()

  private val _savedOffers = MutableStateFlow<List<BdSavedOffer>>(emptyList())
  val savedOffers: StateFlow<List<BdSavedOffer>> = _savedOffers.asStateFlow()

  private val _searchHistory = MutableStateFlow<List<BdSearchHistory>>(emptyList())
  val searchHistory: StateFlow<List<BdSearchHistory>> = _searchHistory.asStateFlow()

  private val _notifications = MutableStateFlow<List<BdNotification>>(emptyList())
  val notifications: StateFlow<List<BdNotification>> = _notifications.asStateFlow()

  private val _userReports = MutableStateFlow<List<BdUserReport>>(emptyList())
  val userReports: StateFlow<List<BdUserReport>> = _userReports.asStateFlow()

  private val _sources = MutableStateFlow<List<BdDataSource>>(emptyList())
  val sources: StateFlow<List<BdDataSource>> = _sources.asStateFlow()

  private val _adminLogs = MutableStateFlow<List<BdAdminLog>>(emptyList())
  val adminLogs: StateFlow<List<BdAdminLog>> = _adminLogs.asStateFlow()

  private var seedVersion: Int = 0

  init {
    loadFromDisk()
    if (seedVersion < BdSeedData.SEED_VERSION || (_businesses.value.isEmpty() && _offers.value.isEmpty())) {
      mergeSeedDataInternal()
    }
  }

  private fun mergeSeedDataInternal() {
    val now = System.currentTimeMillis()
    val seedBiz = BdSeedData.initialBusinesses(now)
    val seedOff = BdSeedData.initialOffers(now)
    val seedSrc = BdSeedData.initialSources(now)

    val existingBizIds = _businesses.value.map { it.id }.toSet()
    val existingOffIds = _offers.value.map { it.id }.toSet()
    val existingSrcIds = _sources.value.map { it.id }.toSet()

    _businesses.value = _businesses.value + seedBiz.filterNot { it.id in existingBizIds }
    _offers.value = _offers.value + seedOff.filterNot { it.id in existingOffIds }
    _sources.value = _sources.value + seedSrc.filterNot { it.id in existingSrcIds }
    seedVersion = BdSeedData.SEED_VERSION
    persistToDisk()
  }

  suspend fun restoreSeedDirectory(): Pair<Int, Int> = withContext(Dispatchers.IO) {
    val beforeBiz = _businesses.value.size
    val beforeOff = _offers.value.size
    mergeSeedDataInternal()
    (_businesses.value.size - beforeBiz) to (_offers.value.size - beforeOff)
  }

  private fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(20)

  private fun loadFromDisk() {
    synchronized(lock) {
      if (!storeFile.exists()) return
      try {
        val root = JSONObject(storeFile.readText(Charsets.UTF_8))
        seedVersion = root.optInt("seedVersion", 0)
        _businesses.value = root.optJSONArray("businesses").toList { o ->
          BdBusiness(
            id = o.optString("id"),
            companyName = o.optString("companyName"),
            fullAddress = o.optString("fullAddress"),
            division = o.optString("division"),
            district = o.optString("district"),
            upazila = o.optString("upazila"),
            area = o.optString("area"),
            postcode = o.optString("postcode"),
            businessCategory = o.optString("businessCategory", "Other"),
            industry = o.optString("industry"),
            businessType = o.optString("businessType"),
            dealerDistributorStatus = o.optString("dealerDistributorStatus"),
            entityStatus = o.optString("entityStatus"),
            contactPerson = o.optString("contactPerson"),
            phoneNumber = o.optString("phoneNumber"),
            emailAddress = o.optString("emailAddress"),
            website = o.optString("website"),
            facebookPage = o.optString("facebookPage"),
            linkedinPage = o.optString("linkedinPage"),
            googleMapsUrl = o.optString("googleMapsUrl"),
            latitude = o.optDouble("latitude", 23.8103),
            longitude = o.optDouble("longitude", 90.4125),
            sourceLink = o.optString("sourceLink"),
            lastVerifiedDate = o.optString("lastVerifiedDate"),
            verificationStatus = o.optString("verificationStatus", "UNVERIFIED"),
            createdBy = o.optString("createdBy"),
            createdAtMs = o.optLong("createdAtMs"),
            updatedAtMs = o.optLong("updatedAtMs")
          )
        }
        _offers.value = root.optJSONArray("offers").toList { o ->
          BdOffer(
            id = o.optString("id"),
            title = o.optString("title"),
            description = o.optString("description"),
            merchantName = o.optString("merchantName"),
            bankName = o.optString("bankName"),
            cardType = o.optString("cardType"),
            offerType = o.optString("offerType", "Other"),
            category = o.optString("category", "Other"),
            discountText = o.optString("discountText"),
            cashbackPercent = o.optDouble("cashbackPercent", 0.0),
            promoCode = o.optString("promoCode"),
            division = o.optString("division"),
            district = o.optString("district"),
            area = o.optString("area"),
            validFrom = o.optString("validFrom"),
            validUntil = o.optString("validUntil"),
            terms = o.optString("terms"),
            sourceName = o.optString("sourceName"),
            sourceLink = o.optString("sourceLink"),
            facebookLink = o.optString("facebookLink"),
            verificationStatus = o.optString("verificationStatus", "UNVERIFIED"),
            offerStatus = o.optString("offerStatus", "ACTIVE"),
            duplicateHash = o.optString("duplicateHash"),
            lastVerifiedDate = o.optString("lastVerifiedDate"),
            createdBy = o.optString("createdBy"),
            createdAtMs = o.optLong("createdAtMs"),
            updatedAtMs = o.optLong("updatedAtMs")
          )
        }
        _savedBusinesses.value = root.optJSONArray("savedBusinesses").toList { o ->
          BdSavedBusiness(
            id = o.optString("id"),
            userId = o.optString("userId"),
            businessId = o.optString("businessId"),
            companyName = o.optString("companyName"),
            district = o.optString("district"),
            businessCategory = o.optString("businessCategory"),
            savedAtMs = o.optLong("savedAtMs")
          )
        }
        _savedOffers.value = root.optJSONArray("savedOffers").toList { o ->
          BdSavedOffer(
            id = o.optString("id"),
            userId = o.optString("userId"),
            offerId = o.optString("offerId"),
            title = o.optString("title"),
            merchantName = o.optString("merchantName"),
            validUntil = o.optString("validUntil"),
            savedAtMs = o.optLong("savedAtMs")
          )
        }
        _searchHistory.value = root.optJSONArray("searchHistory").toList { o ->
          BdSearchHistory(
            id = o.optString("id"),
            userId = o.optString("userId"),
            queryText = o.optString("queryText"),
            moduleType = o.optString("moduleType", "BUSINESS"),
            district = o.optString("district"),
            category = o.optString("category"),
            createdAtMs = o.optLong("createdAtMs")
          )
        }
        _notifications.value = root.optJSONArray("notifications").toList { o ->
          BdNotification(
            id = o.optString("id"),
            userId = o.optString("userId"),
            title = o.optString("title"),
            body = o.optString("body"),
            notifType = o.optString("notifType", "SYSTEM"),
            targetId = o.optString("targetId"),
            readState = o.optString("readState", "UNREAD"),
            createdAtMs = o.optLong("createdAtMs")
          )
        }
        _userReports.value = root.optJSONArray("userReports").toList { o ->
          BdUserReport(
            id = o.optString("id"),
            userId = o.optString("userId"),
            userEmail = o.optString("userEmail"),
            targetType = o.optString("targetType", "OFFER"),
            targetId = o.optString("targetId"),
            targetTitle = o.optString("targetTitle"),
            reason = o.optString("reason", "INCORRECT_INFO"),
            details = o.optString("details"),
            status = o.optString("status", "OPEN"),
            adminNote = o.optString("adminNote"),
            createdAtMs = o.optLong("createdAtMs"),
            updatedAtMs = o.optLong("updatedAtMs")
          )
        }
        _sources.value = root.optJSONArray("sources").toList { o ->
          BdDataSource(
            id = o.optString("id"),
            name = o.optString("name"),
            sourceType = o.optString("sourceType", "PUBLIC_JSON"),
            category = o.optString("category"),
            url = o.optString("url"),
            enabledState = o.optString("enabledState", "ENABLED"),
            lastRunAt = o.optString("lastRunAt"),
            lastStatus = o.optString("lastStatus", "NEVER"),
            lastError = o.optString("lastError"),
            itemsCollected = o.optInt("itemsCollected"),
            createdAtMs = o.optLong("createdAtMs"),
            updatedAtMs = o.optLong("updatedAtMs")
          )
        }
        _adminLogs.value = root.optJSONArray("adminLogs").toList { o ->
          BdAdminLog(
            id = o.optString("id"),
            adminUid = o.optString("adminUid"),
            adminEmail = o.optString("adminEmail"),
            action = o.optString("action"),
            targetType = o.optString("targetType"),
            targetId = o.optString("targetId"),
            summary = o.optString("summary"),
            createdAtMs = o.optLong("createdAtMs")
          )
        }
      } catch (_: Exception) {
        // Corrupted store file: allow seed fallback
        seedVersion = 0
      }
    }
  }

  private fun persistToDisk() {
    synchronized(lock) {
      val root = JSONObject()
      root.put("seedVersion", seedVersion)
      root.put("businesses", _businesses.value.toJsonArray { b ->
        JSONObject().apply {
          put("id", b.id); put("companyName", b.companyName); put("fullAddress", b.fullAddress)
          put("division", b.division); put("district", b.district); put("upazila", b.upazila)
          put("area", b.area); put("postcode", b.postcode); put("businessCategory", b.businessCategory)
          put("industry", b.industry); put("businessType", b.businessType)
          put("dealerDistributorStatus", b.dealerDistributorStatus); put("entityStatus", b.entityStatus)
          put("contactPerson", b.contactPerson); put("phoneNumber", b.phoneNumber)
          put("emailAddress", b.emailAddress); put("website", b.website)
          put("facebookPage", b.facebookPage); put("linkedinPage", b.linkedinPage)
          put("googleMapsUrl", b.googleMapsUrl); put("latitude", b.latitude); put("longitude", b.longitude)
          put("sourceLink", b.sourceLink); put("lastVerifiedDate", b.lastVerifiedDate)
          put("verificationStatus", b.verificationStatus); put("createdBy", b.createdBy)
          put("createdAtMs", b.createdAtMs); put("updatedAtMs", b.updatedAtMs)
        }
      })
      root.put("offers", _offers.value.toJsonArray { o ->
        JSONObject().apply {
          put("id", o.id); put("title", o.title); put("description", o.description)
          put("merchantName", o.merchantName); put("bankName", o.bankName); put("cardType", o.cardType)
          put("offerType", o.offerType); put("category", o.category); put("discountText", o.discountText)
          put("cashbackPercent", o.cashbackPercent); put("promoCode", o.promoCode)
          put("division", o.division); put("district", o.district); put("area", o.area)
          put("validFrom", o.validFrom); put("validUntil", o.validUntil); put("terms", o.terms)
          put("sourceName", o.sourceName); put("sourceLink", o.sourceLink)
          put("facebookLink", o.facebookLink)
          put("verificationStatus", o.verificationStatus); put("offerStatus", o.offerStatus)
          put("duplicateHash", o.duplicateHash); put("lastVerifiedDate", o.lastVerifiedDate)
          put("createdBy", o.createdBy); put("createdAtMs", o.createdAtMs); put("updatedAtMs", o.updatedAtMs)
        }
      })
      root.put("savedBusinesses", _savedBusinesses.value.toJsonArray { s ->
        JSONObject().apply {
          put("id", s.id); put("userId", s.userId); put("businessId", s.businessId)
          put("companyName", s.companyName); put("district", s.district)
          put("businessCategory", s.businessCategory); put("savedAtMs", s.savedAtMs)
        }
      })
      root.put("savedOffers", _savedOffers.value.toJsonArray { s ->
        JSONObject().apply {
          put("id", s.id); put("userId", s.userId); put("offerId", s.offerId)
          put("title", s.title); put("merchantName", s.merchantName)
          put("validUntil", s.validUntil); put("savedAtMs", s.savedAtMs)
        }
      })
      root.put("searchHistory", _searchHistory.value.toJsonArray { h ->
        JSONObject().apply {
          put("id", h.id); put("userId", h.userId); put("queryText", h.queryText)
          put("moduleType", h.moduleType); put("district", h.district)
          put("category", h.category); put("createdAtMs", h.createdAtMs)
        }
      })
      root.put("notifications", _notifications.value.toJsonArray { n ->
        JSONObject().apply {
          put("id", n.id); put("userId", n.userId); put("title", n.title)
          put("body", n.body); put("notifType", n.notifType); put("targetId", n.targetId)
          put("readState", n.readState); put("createdAtMs", n.createdAtMs)
        }
      })
      root.put("userReports", _userReports.value.toJsonArray { r ->
        JSONObject().apply {
          put("id", r.id); put("userId", r.userId); put("userEmail", r.userEmail)
          put("targetType", r.targetType); put("targetId", r.targetId); put("targetTitle", r.targetTitle)
          put("reason", r.reason); put("details", r.details); put("status", r.status)
          put("adminNote", r.adminNote); put("createdAtMs", r.createdAtMs); put("updatedAtMs", r.updatedAtMs)
        }
      })
      root.put("sources", _sources.value.toJsonArray { s ->
        JSONObject().apply {
          put("id", s.id); put("name", s.name); put("sourceType", s.sourceType)
          put("category", s.category); put("url", s.url); put("enabledState", s.enabledState)
          put("lastRunAt", s.lastRunAt); put("lastStatus", s.lastStatus)
          put("lastError", s.lastError); put("itemsCollected", s.itemsCollected)
          put("createdAtMs", s.createdAtMs); put("updatedAtMs", s.updatedAtMs)
        }
      })
      root.put("adminLogs", _adminLogs.value.toJsonArray { l ->
        JSONObject().apply {
          put("id", l.id); put("adminUid", l.adminUid); put("adminEmail", l.adminEmail)
          put("action", l.action); put("targetType", l.targetType); put("targetId", l.targetId)
          put("summary", l.summary); put("createdAtMs", l.createdAtMs)
        }
      })

      val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
      tmp.writeText(root.toString(), Charsets.UTF_8)
      tmp.renameTo(storeFile)
    }
  }

  private fun appendLog(uid: String, label: String, action: String, targetType: String, targetId: String, summary: String) {
    val log = BdAdminLog(
      id = newId(),
      adminUid = uid,
      adminEmail = label,
      action = action,
      targetType = targetType,
      targetId = targetId,
      summary = summary.take(500),
      createdAtMs = System.currentTimeMillis()
    )
    _adminLogs.value = (listOf(log) + _adminLogs.value).take(200)
  }

  suspend fun toggleSaveBusiness(uid: String, business: BdBusiness): Boolean = withContext(Dispatchers.IO) {
    val docId = "${uid}_${business.id}"
    val existing = _savedBusinesses.value.any { it.id == docId }
    _savedBusinesses.value = if (existing) {
      _savedBusinesses.value.filterNot { it.id == docId }
    } else {
      listOf(
        BdSavedBusiness(
          id = docId,
          userId = uid,
          businessId = business.id,
          companyName = business.companyName,
          district = business.district,
          businessCategory = business.businessCategory,
          savedAtMs = System.currentTimeMillis()
        )
      ) + _savedBusinesses.value
    }
    persistToDisk()
    !existing
  }

  suspend fun toggleSaveOffer(uid: String, offer: BdOffer): Boolean = withContext(Dispatchers.IO) {
    val docId = "${uid}_${offer.id}"
    val existing = _savedOffers.value.any { it.id == docId }
    _savedOffers.value = if (existing) {
      _savedOffers.value.filterNot { it.id == docId }
    } else {
      listOf(
        BdSavedOffer(
          id = docId,
          userId = uid,
          offerId = offer.id,
          title = offer.title,
          merchantName = offer.merchantName,
          validUntil = offer.validUntil,
          savedAtMs = System.currentTimeMillis()
        )
      ) + _savedOffers.value
    }
    persistToDisk()
    !existing
  }

  suspend fun recordSearch(uid: String, queryText: String, moduleType: String, district: String, category: String) =
    withContext(Dispatchers.IO) {
      val clean = queryText.trim().take(200)
      if (clean.length < 2) return@withContext
      val item = BdSearchHistory(
        id = newId(),
        userId = uid,
        queryText = clean,
        moduleType = if (moduleType == "OFFER") "OFFER" else "BUSINESS",
        district = district.take(80),
        category = category.take(80),
        createdAtMs = System.currentTimeMillis()
      )
      _searchHistory.value = (listOf(item) + _searchHistory.value).take(50)
      persistToDisk()
    }

  suspend fun deleteSearchHistory(id: String) = withContext(Dispatchers.IO) {
    _searchHistory.value = _searchHistory.value.filterNot { it.id == id }
    persistToDisk()
  }

  suspend fun markNotificationRead(id: String) = withContext(Dispatchers.IO) {
    _notifications.value = _notifications.value.map { if (it.id == id) it.copy(readState = "READ") else it }
    persistToDisk()
  }

  suspend fun deleteNotification(id: String) = withContext(Dispatchers.IO) {
    _notifications.value = _notifications.value.filterNot { it.id == id }
    persistToDisk()
  }

  suspend fun submitUserReport(
    uid: String,
    reporterLabel: String,
    targetType: String,
    targetId: String,
    targetTitle: String,
    reason: String,
    details: String
  ) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val rep = BdUserReport(
      id = newId(),
      userId = uid,
      userEmail = reporterLabel,
      targetType = if (targetType == "BUSINESS") "BUSINESS" else "OFFER",
      targetId = targetId,
      targetTitle = targetTitle,
      reason = reason,
      details = details.trim().take(1000),
      status = "OPEN",
      adminNote = "",
      createdAtMs = now,
      updatedAtMs = now
    )
    _userReports.value = listOf(rep) + _userReports.value
    persistToDisk()
  }

  suspend fun deleteOwnOpenReport(reportId: String) = withContext(Dispatchers.IO) {
    _userReports.value = _userReports.value.filterNot { it.id == reportId && it.status == "OPEN" }
    persistToDisk()
  }

  suspend fun saveBusiness(uid: String, label: String, business: BdBusiness) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val isNew = business.id.isBlank()
    val saved = if (isNew) {
      business.copy(id = newId(), createdBy = uid, createdAtMs = now, updatedAtMs = now)
    } else {
      business.copy(updatedAtMs = now)
    }
    _businesses.value = if (isNew) {
      listOf(saved) + _businesses.value
    } else {
      _businesses.value.map { if (it.id == saved.id) saved else it }
    }
    appendLog(uid, label, if (isNew) "CREATE_BUSINESS" else "UPDATE_BUSINESS", "BUSINESS", saved.id, saved.companyName)
    persistToDisk()
  }

  suspend fun deleteBusiness(uid: String, label: String, business: BdBusiness) = withContext(Dispatchers.IO) {
    _businesses.value = _businesses.value.filterNot { it.id == business.id }
    _savedBusinesses.value = _savedBusinesses.value.filterNot { it.businessId == business.id }
    appendLog(uid, label, "DELETE_BUSINESS", "BUSINESS", business.id, "Deleted: ${business.companyName}")
    persistToDisk()
  }

  suspend fun saveOffer(uid: String, label: String, offer: BdOffer) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val isNew = offer.id.isBlank()
    val saved = if (isNew) {
      offer.copy(id = newId(), duplicateHash = offer.computeDuplicateHash(), createdBy = uid, createdAtMs = now, updatedAtMs = now)
    } else {
      offer.copy(duplicateHash = offer.computeDuplicateHash(), updatedAtMs = now)
    }
    _offers.value = if (isNew) {
      listOf(saved) + _offers.value
    } else {
      _offers.value.map { if (it.id == saved.id) saved else it }
    }
    appendLog(uid, label, if (isNew) "CREATE_OFFER" else "UPDATE_OFFER", "OFFER", saved.id, saved.title)
    persistToDisk()
  }

  suspend fun updateOfferStatus(uid: String, label: String, offer: BdOffer, status: String, verification: String) =
    withContext(Dispatchers.IO) {
      val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
      _offers.value = _offers.value.map {
        if (it.id == offer.id) {
          it.copy(offerStatus = status, verificationStatus = verification, lastVerifiedDate = today, updatedAtMs = System.currentTimeMillis())
        } else it
      }
      appendLog(uid, label, "STATUS_OFFER", "OFFER", offer.id, "${offer.title} -> $status / $verification")
      persistToDisk()
    }

  suspend fun deleteOffer(uid: String, label: String, offer: BdOffer) = withContext(Dispatchers.IO) {
    _offers.value = _offers.value.filterNot { it.id == offer.id }
    _savedOffers.value = _savedOffers.value.filterNot { it.offerId == offer.id }
    appendLog(uid, label, "DELETE_OFFER", "OFFER", offer.id, "Deleted: ${offer.title}")
    persistToDisk()
  }

  suspend fun reviewReport(uid: String, label: String, report: BdUserReport, status: String, note: String) =
    withContext(Dispatchers.IO) {
      _userReports.value = _userReports.value.map {
        if (it.id == report.id) {
          it.copy(status = status, adminNote = note.trim().take(500), updatedAtMs = System.currentTimeMillis())
        } else it
      }
      appendLog(uid, label, "REVIEW_REPORT", "REPORT", report.id, "${report.targetTitle} marked $status")
      persistToDisk()
    }

  suspend fun saveDataSource(uid: String, label: String, source: BdDataSource) = withContext(Dispatchers.IO) {
    val now = System.currentTimeMillis()
    val isNew = source.id.isBlank()
    val saved = if (isNew) {
      source.copy(id = newId(), createdAtMs = now, updatedAtMs = now)
    } else {
      source.copy(updatedAtMs = now)
    }
    _sources.value = if (isNew) {
      listOf(saved) + _sources.value
    } else {
      _sources.value.map { if (it.id == saved.id) saved else it }
    }
    appendLog(uid, label, if (isNew) "CREATE_SOURCE" else "UPDATE_SOURCE", "SOURCE", saved.id, saved.name)
    persistToDisk()
  }

  suspend fun deleteDataSource(uid: String, label: String, source: BdDataSource) = withContext(Dispatchers.IO) {
    _sources.value = _sources.value.filterNot { it.id == source.id }
    appendLog(uid, label, "DELETE_SOURCE", "SOURCE", source.id, "Removed: ${source.name}")
    persistToDisk()
  }

  /**
   * Fetches an authorized HTTPS public JSON feed and imports new unique offers as UNVERIFIED.
   */
  suspend fun syncPublicJsonSource(uid: String, label: String, source: BdDataSource): Result<Int> =
    withContext(Dispatchers.IO) {
      val nowIso = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
      if (!source.url.startsWith("https://")) {
        updateSourceStatus(source.id, nowIso, "FAILED", "Only HTTPS authorized sources are allowed.", 0)
        return@withContext Result.failure(IllegalArgumentException("Only HTTPS URLs are permitted."))
      }
      try {
        val req = Request.Builder()
          .url(source.url)
          .header("User-Agent", "BDBusinessOffers/1.0 (+authorized-api-client)")
          .build()
        val bodyStr = httpClient.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
          resp.body?.string().orEmpty()
        }
        val arr = parseOffersJsonArray(bodyStr)
        val existingHashes = _offers.value.map { it.duplicateHash.ifBlank { it.computeDuplicateHash() } }.toMutableSet()
        val newOffers = mutableListOf<BdOffer>()
        val nowMs = System.currentTimeMillis()
        for (i in 0 until minOf(arr.length(), 50)) {
          val obj = arr.optJSONObject(i) ?: continue
          val title = obj.optString("title").trim()
          val merchant = obj.optString("merchantName", obj.optString("merchant")).trim()
          if (title.isBlank() || merchant.isBlank()) continue
          val off = BdOffer(
            id = newId(),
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
            lastVerifiedDate = "",
            createdBy = uid,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
          )
          val hash = off.computeDuplicateHash()
          if (!existingHashes.add(hash)) continue
          newOffers.add(off.copy(duplicateHash = hash))
        }
        if (newOffers.isNotEmpty()) {
          _offers.value = newOffers + _offers.value
        }
        updateSourceStatus(source.id, nowIso, "OK", "", newOffers.size)
        appendLog(uid, label, "SYNC_SOURCE", "SOURCE", source.id, "Synced ${newOffers.size} new item(s) from ${source.name}")
        persistToDisk()
        Result.success(newOffers.size)
      } catch (e: Exception) {
        updateSourceStatus(source.id, nowIso, "FAILED", e.message ?: "Sync failed", 0)
        persistToDisk()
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

  private fun updateSourceStatus(sourceId: String, lastRunAt: String, status: String, error: String, collected: Int) {
    _sources.value = _sources.value.map {
      if (it.id == sourceId) {
        it.copy(lastRunAt = lastRunAt, lastStatus = status, lastError = error.take(500), itemsCollected = collected, updatedAtMs = System.currentTimeMillis())
      } else it
    }
  }

  private fun <T> JSONArray?.toList(mapper: (JSONObject) -> T): List<T> {
    if (this == null) return emptyList()
    val out = ArrayList<T>(length())
    for (i in 0 until length()) {
      optJSONObject(i)?.let { out.add(mapper(it)) }
    }
    return out
  }

  private fun <T> List<T>.toJsonArray(mapper: (T) -> JSONObject): JSONArray {
    val arr = JSONArray()
    forEach { arr.put(mapper(it)) }
    return arr
  }
}
