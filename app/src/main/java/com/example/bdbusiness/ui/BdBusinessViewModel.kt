package com.example.bdbusiness.ui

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
import com.example.bdbusiness.data.OfferSortOption
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Isolated ViewModel for BD Business & Offers.
 * Uses the existing RM Suite logged-in user (no Google Sign-In required).
 */
class BdBusinessViewModel(
  private val userCode: String,
  private val userDisplayLabel: String,
  isModuleAdmin: Boolean,
  private val repository: BdRepository
) : ViewModel() {

  private val _language = MutableStateFlow(BdLanguage.EN)
  val language: StateFlow<BdLanguage> = _language.asStateFlow()

  private val _activeTab = MutableStateFlow(BdTab.DASHBOARD)
  val activeTab: StateFlow<BdTab> = _activeTab.asStateFlow()

  private val _detail = MutableStateFlow<BdUiDetail>(BdUiDetail.None)
  val detail: StateFlow<BdUiDetail> = _detail.asStateFlow()

  private val _isAdmin = MutableStateFlow(isModuleAdmin)
  val isAdmin: StateFlow<Boolean> = _isAdmin.asStateFlow()

  private val _toast = MutableSharedFlow<String>(extraBufferCapacity = 8)
  val toast: SharedFlow<String> = _toast.asSharedFlow()

  private val _userLatLng = MutableStateFlow<Pair<Double, Double>?>(null)
  val userLatLng: StateFlow<Pair<Double, Double>?> = _userLatLng.asStateFlow()

  private val _recentlyViewedBusinessIds = MutableStateFlow<List<String>>(emptyList())
  val recentlyViewedBusinessIds: StateFlow<List<String>> = _recentlyViewedBusinessIds.asStateFlow()

  private val _recentlyViewedOfferIds = MutableStateFlow<List<String>>(emptyList())
  val recentlyViewedOfferIds: StateFlow<List<String>> = _recentlyViewedOfferIds.asStateFlow()

  // Business filters
  val bizQuery = MutableStateFlow("")
  val bizDivision = MutableStateFlow("ALL")
  val bizDistrict = MutableStateFlow("ALL")
  val bizUpazila = MutableStateFlow("")
  val bizCategory = MutableStateFlow("ALL")
  val bizRadiusKm = MutableStateFlow<Int?>(null)
  val bizSort = MutableStateFlow(BusinessSortOption.RECENTLY_ADDED)

  // Offer filters
  val offerQuery = MutableStateFlow("")
  val offerQuickFilter = MutableStateFlow("All")
  val offerTypeFilter = MutableStateFlow("ALL")
  val offerDealTypeFilter = MutableStateFlow("ALL")
  val offerSortOption = MutableStateFlow(OfferSortOption.FEATURED)
  val offerDistrictFilter = MutableStateFlow("ALL")
  val offerBankFilter = MutableStateFlow("")
  val offerMinCashback = MutableStateFlow(0.0)
  val offerIncludeExpired = MutableStateFlow(false)

  // Local reactive streams
  val businesses: StateFlow<List<BdBusiness>> = repository.businesses
  val offers: StateFlow<List<BdOffer>> = repository.offers
  val savedBusinesses: StateFlow<List<BdSavedBusiness>> = repository.savedBusinesses
    .map { list -> list.filter { it.userId == userCode } }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val savedOffers: StateFlow<List<BdSavedOffer>> = repository.savedOffers
    .map { list -> list.filter { it.userId == userCode } }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val searchHistory: StateFlow<List<BdSearchHistory>> = repository.searchHistory
    .map { list -> list.filter { it.userId == userCode } }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val notifications: StateFlow<List<BdNotification>> = repository.notifications
    .map { list -> list.filter { it.userId == userCode } }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val userReports: StateFlow<List<BdUserReport>> = repository.userReports
    .map { list -> if (isModuleAdmin) list else list.filter { it.userId == userCode } }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
  val sources: StateFlow<List<BdDataSource>> = repository.sources
  val adminLogs: StateFlow<List<BdAdminLog>> = repository.adminLogs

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
      openReports = userReports.value.count { it.status == "OPEN" }
    )
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), BdDashboardStats())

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
      BusinessSortOption.RECENTLY_ADDED -> withDistance.sortedByDescending { it.first.createdAtMs }
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val featuredOffers: StateFlow<List<BdOffer>> = offers
    .map { list ->
      list.filter { it.featured && it.offerStatus != "EXPIRED" && it.offerStatus != "ARCHIVED" }
        .take(8)
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val trendingOffers: StateFlow<List<BdOffer>> = offers
    .map { list ->
      list.filter { it.trending && it.offerStatus != "EXPIRED" && it.offerStatus != "ARCHIVED" }
        .take(12)
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val filteredOffers: StateFlow<List<BdOffer>> = combine(
    offers, offerQuery, offerQuickFilter, offerTypeFilter, offerDistrictFilter
  ) { list, q, quick, type, dist ->
    list.filter { o ->
      val matchQ = q.isBlank() ||
        o.title.contains(q, true) ||
        o.titleBn.contains(q, true) ||
        o.description.contains(q, true) ||
        o.descriptionBn.contains(q, true) ||
        o.merchantName.contains(q, true) ||
        o.bankName.contains(q, true) ||
        o.cardType.contains(q, true) ||
        o.promoCode.contains(q, true) ||
        o.area.contains(q, true) ||
        o.district.contains(q, true) ||
        o.category.contains(q, true) ||
        o.offerType.contains(q, true) ||
        o.dealType.contains(q, true)
      val matchQuick = when (quick) {
        "All" -> true
        "Active" -> o.offerStatus == "ACTIVE" || o.offerStatus == "EXPIRING_SOON"
        "Expiring Soon" -> o.offerStatus == "EXPIRING_SOON"
        "Motel & Resort" -> o.category.contains("Motel", true) || o.category.contains("Resort", true) || o.title.contains("Resort", true) || o.title.contains("Motel", true)
        "Hotel" -> o.category.equals("Hotel", true) || o.category.contains("Motel", true) || o.title.contains("Hotel", true)
        "Shopping Mall" -> o.category.equals("Shopping Mall", true) || o.title.contains("Mall", true)
        "Chain Shop" -> o.category.equals("Chain Shop", true) || o.category.equals("Shopping", true)
        "Airlines" -> o.category.equals("Airlines", true)
        "Travel" -> o.category.equals("Travel", true) || o.category.equals("Airlines", true)
        else -> o.category.equals(quick, true) || o.offerType.contains(quick, true)
      }
      val matchType = type == "ALL" || o.offerType.equals(type, true)
      val matchDist = dist == "ALL" || o.district.equals(dist, true) || o.district.isBlank()
      matchQ && matchQuick && matchType && matchDist
    }
  }.combine(
    combine(offerBankFilter, offerMinCashback, offerIncludeExpired, offerDealTypeFilter, offerSortOption) { b, c, exp, deal, sort ->
      OfferExtraFilter(b, c, exp, deal, sort)
    }
  ) { preFiltered, extra ->
    val filtered = preFiltered.filter { o ->
      val matchBank = extra.bank.isBlank() || o.bankName.contains(extra.bank, true)
      val matchCb = extra.minCb <= 0.0 || o.cashbackPercent >= extra.minCb
      val matchExp = extra.includeExpired || (o.offerStatus != "EXPIRED" && o.offerStatus != "ARCHIVED")
      val matchDeal = extra.dealType == "ALL" || o.dealType.equals(extra.dealType, true)
      matchBank && matchCb && matchExp && matchDeal
    }
    when (extra.sort) {
      OfferSortOption.FEATURED -> filtered.sortedWith(
        compareByDescending<BdOffer> { it.featured }
          .thenByDescending { it.trending }
          .thenByDescending { it.updatedAtMs }
      )
      OfferSortOption.HIGHEST_DISCOUNT -> filtered.sortedWith(
        compareByDescending<BdOffer> { it.discountPercent }
          .thenByDescending { it.cashbackPercent }
          .thenByDescending { it.featured }
      )
      OfferSortOption.EXPIRING_SOON -> filtered.sortedWith(
        compareBy<BdOffer> { if (it.offerStatus == "EXPIRING_SOON") 0 else 1 }
          .thenBy { if (it.expiresAtMillis > 0L) it.expiresAtMillis else Long.MAX_VALUE }
          .thenBy { it.validUntil.ifBlank { "9999-99-99" } }
      )
      OfferSortOption.A_TO_Z -> filtered.sortedBy { it.title.lowercase() }
    }
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  val duplicateOfferGroups: StateFlow<List<List<BdOffer>>> = offers
    .map { list ->
      list.groupBy { it.duplicateHash.ifBlank { it.computeDuplicateHash() } }
        .values
        .filter { it.size > 1 }
    }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

  fun toggleLanguage() {
    _language.value = if (_language.value == BdLanguage.EN) BdLanguage.BN else BdLanguage.EN
  }

  fun selectTab(tab: BdTab) {
    _activeTab.value = tab
    _detail.value = BdUiDetail.None
  }

  fun openBusinessDetail(businessId: String) {
    _detail.value = BdUiDetail.BusinessDetail(businessId)
    _recentlyViewedBusinessIds.value = (listOf(businessId) + _recentlyViewedBusinessIds.value).distinct().take(12)
  }

  fun openOfferDetail(offerId: String) {
    _detail.value = BdUiDetail.OfferDetail(offerId)
    _recentlyViewedOfferIds.value = (listOf(offerId) + _recentlyViewedOfferIds.value).distinct().take(12)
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
    offerDealTypeFilter.value = "ALL"
    offerSortOption.value = OfferSortOption.FEATURED
    offerDistrictFilter.value = "ALL"
    offerBankFilter.value = ""
    offerMinCashback.value = 0.0
    offerIncludeExpired.value = false
  }

  fun restoreDirectory() {
    viewModelScope.launch {
      val (addedBiz, addedOff) = repository.restoreSeedDirectory()
      if (addedBiz > 0 || addedOff > 0) {
        _toast.tryEmit("Loaded $addedBiz businesses & $addedOff offer portals.")
      } else {
        _toast.tryEmit("Directory is up to date (${businesses.value.size} businesses, ${offers.value.size} offers).")
      }
    }
  }

  fun saveSearch(queryText: String, moduleType: String, district: String = "", category: String = "") {
    if (queryText.trim().length < 2) return
    viewModelScope.launch {
      repository.recordSearch(userCode, queryText, moduleType, district, category)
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
    viewModelScope.launch { repository.deleteSearchHistory(id) }
  }

  fun toggleSaveBusiness(business: BdBusiness) {
    viewModelScope.launch {
      val savedNow = repository.toggleSaveBusiness(userCode, business)
      _toast.tryEmit(if (savedNow) "Saved business" else "Removed from Saved")
    }
  }

  fun toggleSaveOffer(offer: BdOffer) {
    viewModelScope.launch {
      val savedNow = repository.toggleSaveOffer(userCode, offer)
      _toast.tryEmit(if (savedNow) "Saved offer" else "Removed from Saved")
    }
  }

  fun markNotificationRead(id: String) {
    viewModelScope.launch { repository.markNotificationRead(id) }
  }

  fun deleteNotification(id: String) {
    viewModelScope.launch { repository.deleteNotification(id) }
  }

  fun submitReport(targetType: String, targetId: String, targetTitle: String, reason: String, details: String) {
    viewModelScope.launch {
      repository.submitUserReport(userCode, userDisplayLabel, targetType, targetId, targetTitle, reason, details)
      _toast.tryEmit("Report submitted.")
    }
  }

  fun deleteOwnOpenReport(reportId: String) {
    viewModelScope.launch {
      repository.deleteOwnOpenReport(reportId)
      _toast.tryEmit("Report deleted.")
    }
  }

  fun saveBusiness(business: BdBusiness, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveBusiness(userCode, userDisplayLabel, business)
      _toast.tryEmit("Business saved.")
      onDone()
    }
  }

  fun deleteBusiness(business: BdBusiness) {
    viewModelScope.launch {
      repository.deleteBusiness(userCode, userDisplayLabel, business)
      _toast.tryEmit("Business deleted.")
    }
  }

  fun saveOffer(offer: BdOffer, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveOffer(userCode, userDisplayLabel, offer)
      _toast.tryEmit("Offer saved.")
      onDone()
    }
  }

  fun updateOfferStatus(offer: BdOffer, status: String, verification: String) {
    viewModelScope.launch {
      repository.updateOfferStatus(userCode, userDisplayLabel, offer, status, verification)
      _toast.tryEmit("Offer updated to $status ($verification).")
    }
  }

  fun deleteOffer(offer: BdOffer) {
    viewModelScope.launch {
      repository.deleteOffer(userCode, userDisplayLabel, offer)
      _toast.tryEmit("Offer deleted.")
    }
  }

  fun reviewReport(report: BdUserReport, status: String, note: String) {
    viewModelScope.launch {
      repository.reviewReport(userCode, userDisplayLabel, report, status, note)
      _toast.tryEmit("Report marked $status.")
    }
  }

  fun saveDataSource(source: BdDataSource, onDone: () -> Unit = {}) {
    viewModelScope.launch {
      repository.saveDataSource(userCode, userDisplayLabel, source)
      _toast.tryEmit("Data source saved.")
      onDone()
    }
  }

  fun deleteDataSource(source: BdDataSource) {
    viewModelScope.launch {
      repository.deleteDataSource(userCode, userDisplayLabel, source)
      _toast.tryEmit("Data source deleted.")
    }
  }

  fun syncSourceNow(source: BdDataSource) {
    viewModelScope.launch {
      _toast.tryEmit("Syncing ${source.name}...")
      repository.syncPublicJsonSource(userCode, userDisplayLabel, source)
        .onSuccess { count -> _toast.tryEmit("Sync complete: $count new FEED offer(s) added.") }
        .onFailure { _toast.tryEmit("Sync failed: ${it.message}") }
    }
  }

  private data class QuadFilter(
    val upazila: String,
    val radiusKm: Int?,
    val sort: BusinessSortOption,
    val loc: Pair<Double, Double>?
  )

  private data class OfferExtraFilter(
    val bank: String,
    val minCb: Double,
    val includeExpired: Boolean,
    val dealType: String,
    val sort: OfferSortOption
  )
}
