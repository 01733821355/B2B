package com.example.bdbusiness.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.bdbusiness.data.BdAdminLog
import com.example.bdbusiness.data.BdBusiness
import com.example.bdbusiness.data.BdDashboardStats
import com.example.bdbusiness.data.BdDataSource
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.data.BdNotification
import com.example.bdbusiness.data.BdOffer
import com.example.bdbusiness.data.BdRepository
import com.example.bdbusiness.data.BdSavedBusiness
import com.example.bdbusiness.data.BdSavedOffer
import com.example.bdbusiness.data.BdSearchHistory
import com.example.bdbusiness.data.BdTab
import com.example.bdbusiness.data.BdUiDetail
import com.example.bdbusiness.data.BdUserReport
import com.example.bdbusiness.data.BusinessSortOption
import com.example.bdbusiness.data.unwrapFirestoreErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Isolated ViewModel for BD Business & Offers, strictly keyed by Firebase UID.
 */
class BdBusinessViewModel(
  private val uid: String,
  private val email: String?,
  private val emailVerified: Boolean,
  private val repository: BdRepository
) : ViewModel() {

  private val _language = MutableStateFlow(BdLanguage.EN)
  val language: StateFlow<BdLanguage> = _language.asStateFlow()

  private val _activeTab = MutableStateFlow(BdTab.DASHBOARD)
  val activeTab: StateFlow<BdTab> = _activeTab.asStateFlow()

  private val _detail = MutableStateFlow<BdUiDetail>(BdUiDetail.None)
  val detail: StateFlow<BdUiDetail> = _detail.asStateFlow()

  private val _isAdmin = MutableStateFlow(false)
  val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

  private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val toast: SharedFlow<String> = _toast.asSharedFlow()

  private val _loadError = MutableStateFlow<String?>(null)
  val loadError: StateFlow<String?> = _loadError.asStateFlow()

  // User GPS location state (null until permission granted and fix retrieved)
  private val _userLatLng = MutableStateFlow<Pair<Double, Double>?>(null)
  val userLatLng: StateFlow<Pair<Double, Double>?> = _userLatLng.asStateFlow()

  // Recently viewed IDs (session memory)
  private val _recentlyViewedBusinessIds = MutableStateFlow<List<String>>(emptyList())
  val recentlyViewedBusinessIds: StateFlow<List<String>> = _recentlyViewedBusinessIds.asStateFlow()

  private val _recentlyViewedOfferIds = MutableStateFlow<List<String>>(emptyList())
  val recentlyViewedOfferIds: StateFlow<List<String>> = _recentlyViewedOfferIds.asStateFlow()

  // ===== Business Filters =====
  val bizQuery = MutableStateFlow("")
  val bizDivision = MutableStateFlow("ALL")
  val bizDistrict = MutableStateFlow("ALL")
  val bizUpazila = MutableStateFlow("")
  val bizCategory = MutableStateFlow("ALL")
  val bizRadiusKm = MutableStateFlow<Int?>(null) // null = All Bangladesh
  val bizSort = MutableStateFlow(BusinessSortOption.RECENTLY_ADDED)

  // ===== Offer Filters =====
  val offerQuery = MutableStateFlow("")
  val offerQuickFilter = MutableStateFlow("All")
  val offerTypeFilter = MutableStateFlow("ALL")
  val offerDistrictFilter = MutableStateFlow("ALL")
  val offerBankFilter = MutableStateFlow("")
  val offerMinCashback = MutableStateFlow(0.0)
  val offerIncludeExpired = MutableStateFlow(false)

  // ===== Live Firestore Streams =====
  val businesses: StateFlow<List<BdBusiness>> = repository.observeBusinesses()
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      _loadError.value = unwrapFirestoreErrorMessage(e)
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val offers: StateFlow<List<BdOffer>> = repository.observeOffers()
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      _loadError.value = unwrapFirestoreErrorMessage(e)
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val savedBusinesses: StateFlow<List<BdSavedBusiness>> = repository.observeSavedBusinesses(uid)
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val savedOffers: StateFlow<List<BdSavedOffer>> = repository.observeSavedOffers(uid)
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val searchHistory: StateFlow<List<BdSearchHistory>> = repository.observeSearchHistory(uid)
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val notifications: StateFlow<List<BdNotification>> = repository.observeNotifications(uid)
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  private val _userReports = MutableStateFlow<List<BdUserReport>>(emptyList())
  val userReports: StateFlow<List<BdUserReport>> = _userReports.asStateFlow()

  val sources: StateFlow<List<BdDataSource>> = repository.observeSources()
    .catch { e ->
      if (e is CancellationException && e.cause == null) throw e
      emit(emptyList())
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  private val _adminLogs = MutableStateFlow<List<BdAdminLog>>(emptyList())
  val adminLogs: StateFlow<List<BdAdminLog>> = _adminLogs.asStateFlow()

  // ===== Live Dashboard Stats (Real Firestore Counts Only) =====
  val dashboardStats: StateFlow<BdDashboardStats> = combine(
    businesses, offers, savedBusinesses, savedOffers, notifications
  ) { bizList, offList, savedBiz, savedOff, notifList ->
    BdDashboardStats(
      totalBusinesses = bizList.size,
      dealersAndDistributors = bizList.count {
        it.businessCategory.equals("Dealer", true) ||
          it.businessCategory.equals("Distributor", true) ||
          it.dealerDistributorStatus.contains("dealer", true) ||
          it.dealerDistributorStatus.contains("distributor", true)
      },
      corporateCompanies = bizList.count {
        it.businessCategory.equals("Corporate", true) ||
          it.entityStatus.contains("corporate", true)
      },
      activeOffers = offList.count { it.offerStatus == "ACTIVE" || it.offerStatus == "EXPIRING_SOON" },
      expiringSoonOffers = offList.count { it.offerStatus == "EXPIRING_SOON" },
      savedItems = savedBiz.size + savedOff.size,
      unreadNotifications = notifList.count { it.readState == "UNREAD" },
      openReports = _userReports.value.count { it.status == "OPEN" }
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BdDashboardStats())

  // ===== Filtered Businesses =====
  val filteredBusinesses: StateFlow<List<Pair<BdBusiness, Double?>>> = combine(
    businesses, bizQuery, bizDivision, bizDistrict, bizCategory
  ) { list, q, div, dist, cat ->
    list.filter { b ->
      val matchQ = q.isBlank() ||
        b.companyName.contains(q, true) ||
        b.industry.contains(q, true) ||
        b.businessType.contains(q, true) ||
        b.area.contains(q, true) ||
        b.district.contains(q, true) ||
        b.upazila.contains(q, true) ||
        b.postcode.contains(q, true)
      val matchDiv = div == "ALL" || b.division.equals(div, true)
      val matchDist = dist == "ALL" || b.district.equals(dist, true)
      val matchCat = cat == "ALL" || b.businessCategory.equals(cat, true)
      matchQ && matchDiv && matchDist && matchCat
    }
  }.combine(
    combine(bizUpazila, bizRadiusKm, bizSort, userLatLng) { u, r, s, loc -> QuadFilter(u, r, s, loc) }
  ) { preFiltered, extra ->
    val withDistance = preFiltered
      .filter { b -> extra.upazila.isBlank() || b.upazila.contains(extra.upazila, true) || b.area.contains(extra.upazila, true) }
      .map { b ->
        val distKm = extra.loc?.let { (lat, lng) ->
          BdLocationData.distanceKm(lat, lng, b.latitude, b.longitude)
        }
        b to distKm
      }
      .filter { (_, distKm) ->
        val radius = extra.radiusKm
        radius == null || distKm == null || distKm <= radius
      }

    when (extra.sort) {
      BusinessSortOption.NEAREST_FIRST -> withDistance.sortedBy { it.second ?: Double.MAX_VALUE }
      BusinessSortOption.A_TO_Z -> withDistance.sortedBy { it.first.companyName.lowercase() }
      BusinessSortOption.RECENTLY_VERIFIED -> withDistance.sortedByDescending { it.first.lastVerifiedDate }
      BusinessSortOption.RECENTLY_ADDED -> withDistance.sortedByDescending { it.first.createdAt?.seconds ?: 0L }
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  // ===== Filtered Offers =====
  val filteredOffers: StateFlow<List<BdOffer>> = combine(
    offers, offerQuery, offerQuickFilter, offerTypeFilter, offerDistrictFilter
  ) { list, q, quick, type, dist ->
    list.filter { o ->
      val matchQ = q.isBlank() ||
        o.title.contains(q, true) ||
        o.merchantName.contains(q, true) ||
        o.bankName.contains(q, true) ||
        o.cardType.contains(q, true) ||
        o.promoCode.contains(q, true) ||
        o.area.contains(q, true) ||
        o.district.contains(q, true)
      val matchQuick = when (quick) {
        "All" -> true
        "Active" -> o.offerStatus == "ACTIVE" || o.offerStatus == "EXPIRING_SOON"
        "Expiring Soon" -> o.offerStatus == "EXPIRING_SOON"
        else -> o.category.equals(quick, true) || o.offerType.contains(quick, true)
      }
      val matchType = type == "ALL" || o.offerType.equals(type, true)
      val matchDist = dist == "ALL" || o.district.equals(dist, true) || o.district.isBlank()
      matchQ && matchQuick && matchType && matchDist
    }
  }.combine(
    combine(offerBankFilter, offerMinCashback, offerIncludeExpired) { b, c, exp -> Triple(b, c, exp) }
  ) { preFiltered, (bank, minCb, includeExpired) ->
    preFiltered.filter { o ->
      val matchBank = bank.isBlank() || o.bankName.contains(bank, true)
      val matchCb = minCb <= 0.0 || o.cashbackPercent >= minCb
      val matchExp = includeExpired || (o.offerStatus != "EXPIRED" && o.offerStatus != "ARCHIVED")
      matchBank && matchCb && matchExp
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  // Duplicate offer groups for Admin Console
  val duplicateOfferGroups: StateFlow<List<List<BdOffer>>> = offers.combine(_isAdmin) { list, _ ->
    list.groupBy { it.duplicateHash.ifBlank { it.computeDuplicateHash() } }
      .values
      .filter { it.size > 1 }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  init {
    viewModelScope.launch {
      val admin = repository.checkIsAdmin(uid, email, emailVerified)
      _isAdmin.value = admin
      // Observe userReports with correct query scope matching security rules
      launch {
        repository.observeUserReports(uid, admin)
          .catch { e ->
            if (e is CancellationException && e.cause == null) throw e
            emit(emptyList())
          }
          .collect { _userReports.value = it }
      }
      if (admin) {
        launch {
          repository.observeAdminLogs()
            .catch { e ->
              if (e is CancellationException && e.cause == null) throw e
              emit(emptyList())
            }
            .collect { _adminLogs.value = it }
        }
      }
    }
  }

  fun toggleLanguage() {
    _language.value = if (_language.value == BdLanguage.EN) BdLanguage.BN else BdLanguage.EN
  }

  fun selectTab(tab: BdTab) {
    _activeTab.value = tab
    _detail.value = BdUiDetail.None
  }

  fun openBusinessDetail(businessId: String) {
    _detail.value = BdUiDetail.BusinessDetail(businessId)
    val updated = (listOf(businessId) + _recentlyViewedBusinessIds.value).distinct().take(12)
    _recentlyViewedBusinessIds.value = updated
  }

  fun openOfferDetail(offerId: String) {
    _detail.value = BdUiDetail.OfferDetail(offerId)
    val updated = (listOf(offerId) + _recentlyViewedOfferIds.value).distinct().take(12)
    _recentlyViewedOfferIds.value = updated
  }

  fun closeDetail() {
    _detail.value = BdUiDetail.None
  }

  fun updateUserLocation(lat: Double, lng: Double) {
    _userLatLng.value = lat to lng
  }

  fun clearBusinessFilters() {
    bizQuery.value = ""
    bizDivision.value = "ALL"
    bizDistrict.value = "ALL"
    bizUpazila.value = ""
    bizCategory.value = "ALL"
    bizRadiusKm.value = null
    bizSort.value = BusinessSortOption.RECENTLY_ADDED
  }

  fun clearOfferFilters() {
    offerQuery.value = ""
    offerQuickFilter.value = "All"
    offerTypeFilter.value = "ALL"
    offerDistrictFilter.value = "ALL"
    offerBankFilter.value = ""
    offerMinCashback.value = 0.0
    offerIncludeExpired.value = false
  }

  fun dismissError() {
    _loadError.value = null
  }

  fun saveSearch(queryText: String, moduleType: String, district: String = "", category: String = "") {
    if (queryText.trim().length < 2) return
    viewModelScope.launch {
      repository.recordSearch(queryText, moduleType, district, category)
    }
  }

  fun applyRecentSearch(item: BdSearchHistory) {
    if (item.moduleType == "OFFER") {
      offerQuery.value = item.queryText
      if (item.district.isNotBlank()) offerDistrictFilter.value = item.district
      selectTab(BdTab.OFFERS)
    } else {
      bizQuery.value = item.queryText
      if (item.district.isNotBlank()) bizDistrict.value = item.district
      if (item.category.isNotBlank()) bizCategory.value = item.category
      selectTab(BdTab.BUSINESSES)
    }
  }

  fun deleteSearchHistory(id: String) {
    viewModelScope.launch {
      repository.deleteSearchHistoryItem(id)
    }
  }

  fun toggleSaveBusiness(business: BdBusiness) {
    val isSaved = savedBusinesses.value.any { it.businessId == business.id }
    viewModelScope.launch {
      repository.toggleSaveBusiness(business, isSaved)
        .onSuccess { _toast.tryEmit(if (isSaved) "Removed from Saved" else "Saved business") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun toggleSaveOffer(offer: BdOffer) {
    val isSaved = savedOffers.value.any { it.offerId == offer.id }
    viewModelScope.launch {
      repository.toggleSaveOffer(offer, isSaved)
        .onSuccess { _toast.tryEmit(if (isSaved) "Removed from Saved" else "Saved offer") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun markNotificationRead(id: String) {
    viewModelScope.launch {
      repository.markNotificationRead(id)
    }
  }

  fun deleteNotification(id: String) {
    viewModelScope.launch {
      repository.deleteNotification(id)
    }
  }

  fun submitReport(targetType: String, targetId: String, targetTitle: String, reason: String, details: String) {
    viewModelScope.launch {
      repository.submitUserReport(targetType, targetId, targetTitle, reason, details)
        .onSuccess { _toast.tryEmit("Report submitted for admin review.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun deleteOwnOpenReport(reportId: String) {
    viewModelScope.launch {
      repository.deleteOwnOpenReport(reportId)
        .onSuccess { _toast.tryEmit("Report deleted.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  // ===== Admin Actions =====
  fun saveBusiness(business: BdBusiness, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveBusiness(business)
        .onSuccess {
          _toast.tryEmit("Business saved.")
          onDone()
        }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun deleteBusiness(business: BdBusiness) {
    viewModelScope.launch {
      repository.deleteBusiness(business)
        .onSuccess { _toast.tryEmit("Business deleted.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun saveOffer(offer: BdOffer, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveOffer(offer)
        .onSuccess {
          _toast.tryEmit("Offer saved.")
          onDone()
        }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun updateOfferStatus(offer: BdOffer, status: String, verification: String) {
    viewModelScope.launch {
      repository.updateOfferStatus(offer, status, verification)
        .onSuccess { _toast.tryEmit("Offer updated to $status ($verification).") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun deleteOffer(offer: BdOffer) {
    viewModelScope.launch {
      repository.deleteOffer(offer)
        .onSuccess { _toast.tryEmit("Offer deleted.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun reviewReport(report: BdUserReport, status: String, note: String) {
    viewModelScope.launch {
      repository.reviewReport(report, status, note)
        .onSuccess { _toast.tryEmit("Report marked $status.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun saveDataSource(source: BdDataSource, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveDataSource(source)
        .onSuccess {
          _toast.tryEmit("Data source saved.")
          onDone()
        }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun deleteDataSource(source: BdDataSource) {
    viewModelScope.launch {
      repository.deleteDataSource(source)
        .onSuccess { _toast.tryEmit("Data source deleted.") }
        .onFailure { _toast.tryEmit(unwrapFirestoreErrorMessage(it)) }
    }
  }

  fun syncSourceNow(source: BdDataSource) {
    val existingHashes = offers.value.map { it.duplicateHash.ifBlank { it.computeDuplicateHash() } }.toSet()
    viewModelScope.launch {
      _toast.tryEmit("Syncing ${source.name}...")
      repository.syncPublicJsonSource(source, existingHashes)
        .onSuccess { count -> _toast.tryEmit("Sync complete: $count new offer(s) added as Unverified.") }
        .onFailure { _toast.tryEmit("Sync failed: ${it.message}") }
    }
  }

  fun signOutMessage(context: Context) {
    // Handled by EntryScreen
  }

  private data class QuadFilter(
    val upazila: String,
    val radiusKm: Int?,
    val sort: BusinessSortOption,
    val loc: Pair<Double, Double>?
  )
}
