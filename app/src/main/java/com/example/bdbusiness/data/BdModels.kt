package com.example.bdbusiness.data

enum class BdLanguage { EN, BN }

object BdConstants {
  val BUSINESS_CATEGORIES = listOf(
    "Dealer", "Distributor", "Corporate", "Retailer", "Manufacturer",
    "Importer", "Exporter", "Wholesaler", "Supplier", "Service Provider", "SME", "Other"
  )

  val OFFER_TYPES = listOf(
    "Cashback", "0% EMI", "Buy 1 Get 1 (BOGO)", "Buy 1 Get 2 (BOG2)",
    "Buy 1 Get 3 (B1G3)", "Buy 1 Get 4 (B1G4)", "Flat Discount",
    "Percentage Discount", "Special Bank Card Offer", "Seasonal Offer",
    "Exclusive Offer", "Promo Code", "Other"
  )

  val OFFER_CATEGORIES = listOf(
    "Bank", "Credit Card", "MFS", "Hotel", "Motel & Resort", "Restaurant",
    "Shopping Mall", "Chain Shop", "Airlines", "Travel", "Shopping",
    "Lifestyle", "Electronics", "Other"
  )

  val DEAL_TYPES = listOf(
    "ALL", "B1G1", "BANK_CARD", "CASHBACK", "EMI", "DISCOUNT", "ONLINE_DEAL"
  )

  val VERIFICATION_STATUSES = listOf("VERIFIED", "PENDING", "UNVERIFIED", "REJECTED")
  val SOURCE_STATUSES = listOf("VERIFIED", "FEED", "PENDING", "DEMO")
  val OFFER_STATUSES = listOf("ACTIVE", "EXPIRING_SOON", "EXPIRED", "ARCHIVED")
  val REPORT_REASONS = listOf(
    "INCORRECT_INFO", "EXPIRED", "DUPLICATE", "CLOSED_BUSINESS", "SUSPICIOUS", "OTHER"
  )
  val SOURCE_TYPES = listOf("OFFICIAL_API", "RSS_FEED", "PUBLIC_JSON", "MANUAL")
  val RADIUS_OPTIONS_KM = listOf(1, 5, 10, 25, 50)
}

enum class OfferSortOption {
  FEATURED,
  HIGHEST_DISCOUNT,
  EXPIRING_SOON,
  A_TO_Z
}

data class BdBusiness(
  val id: String = "",
  val companyName: String = "",
  val fullAddress: String = "",
  val division: String = "",
  val district: String = "",
  val upazila: String = "",
  val area: String = "",
  val postcode: String = "",
  val businessCategory: String = "Other",
  val industry: String = "",
  val businessType: String = "",
  val dealerDistributorStatus: String = "",
  val entityStatus: String = "",
  val contactPerson: String = "",
  val phoneNumber: String = "",
  val emailAddress: String = "",
  val website: String = "",
  val facebookPage: String = "",
  val linkedinPage: String = "",
  val googleMapsUrl: String = "",
  val latitude: Double = 23.8103,
  val longitude: Double = 90.4125,
  val sourceLink: String = "",
  val lastVerifiedDate: String = "",
  val verificationStatus: String = "UNVERIFIED",
  val createdBy: String = "",
  val createdAtMs: Long = 0L,
  val updatedAtMs: Long = 0L
)

data class BdOffer(
  val id: String = "",
  val title: String = "",
  val titleBn: String = "",
  val description: String = "",
  val descriptionBn: String = "",
  val merchantName: String = "",
  val bankName: String = "",
  val cardType: String = "",
  val offerType: String = "Other",
  val dealType: String = "ONLINE_DEAL",
  val category: String = "Other",
  val discountText: String = "",
  val discountPercent: Int = 0,
  val cashbackPercent: Double = 0.0,
  val promoCode: String = "",
  val division: String = "",
  val district: String = "",
  val area: String = "",
  val validFrom: String = "",
  val validUntil: String = "",
  val expiresAtMillis: Long = 0L,
  val terms: String = "",
  val termsBn: String = "",
  val sourceName: String = "",
  val sourceLink: String = "",
  val facebookLink: String = "",
  val sourceStatus: String = "PENDING",
  val bannerKey: String = "",
  val featured: Boolean = false,
  val trending: Boolean = false,
  val verificationStatus: String = "UNVERIFIED",
  val offerStatus: String = "ACTIVE",
  val duplicateHash: String = "",
  val lastVerifiedDate: String = "",
  val createdBy: String = "",
  val createdAtMs: Long = 0L,
  val updatedAtMs: Long = 0L
) {
  fun computeDuplicateHash(): String {
    val norm = "${merchantName.lowercase().trim()}|${title.lowercase().trim()}|${bankName.lowercase().trim()}|${validUntil.trim()}"
    return norm.hashCode().toUInt().toString(16)
  }
}

data class BdSavedBusiness(
  val id: String = "",
  val userId: String = "",
  val businessId: String = "",
  val companyName: String = "",
  val district: String = "",
  val businessCategory: String = "",
  val savedAtMs: Long = 0L
)

data class BdSavedOffer(
  val id: String = "",
  val userId: String = "",
  val offerId: String = "",
  val title: String = "",
  val merchantName: String = "",
  val validUntil: String = "",
  val savedAtMs: Long = 0L
)

data class BdSearchHistory(
  val id: String = "",
  val userId: String = "",
  val queryText: String = "",
  val moduleType: String = "BUSINESS",
  val district: String = "",
  val category: String = "",
  val createdAtMs: Long = 0L
)

data class BdNotification(
  val id: String = "",
  val userId: String = "",
  val title: String = "",
  val body: String = "",
  val notifType: String = "SYSTEM",
  val targetId: String = "",
  val readState: String = "UNREAD",
  val createdAtMs: Long = 0L
)

data class BdUserReport(
  val id: String = "",
  val userId: String = "",
  val userEmail: String = "",
  val targetType: String = "OFFER",
  val targetId: String = "",
  val targetTitle: String = "",
  val reason: String = "INCORRECT_INFO",
  val details: String = "",
  val status: String = "OPEN",
  val adminNote: String = "",
  val createdAtMs: Long = 0L,
  val updatedAtMs: Long = 0L
)

data class BdDataSource(
  val id: String = "",
  val name: String = "",
  val sourceType: String = "PUBLIC_JSON",
  val category: String = "",
  val url: String = "",
  val enabledState: String = "ENABLED",
  val lastRunAt: String = "",
  val lastStatus: String = "NEVER",
  val lastError: String = "",
  val itemsCollected: Int = 0,
  val createdAtMs: Long = 0L,
  val updatedAtMs: Long = 0L
)

data class BdAdminLog(
  val id: String = "",
  val adminUid: String = "",
  val adminEmail: String = "",
  val action: String = "",
  val targetType: String = "",
  val targetId: String = "",
  val summary: String = "",
  val createdAtMs: Long = 0L
)

enum class BusinessSortOption {
  NEAREST_FIRST,
  A_TO_Z,
  RECENTLY_ADDED,
  RECENTLY_VERIFIED
}

enum class BdTab {
  DASHBOARD,
  BUSINESSES,
  OFFERS,
  MAP,
  SAVED,
  HISTORY,
  NOTIFICATIONS,
  REPORTS,
  ADMIN
}

sealed interface BdUiDetail {
  data object None : BdUiDetail
  data class BusinessDetail(val businessId: String) : BdUiDetail
  data class OfferDetail(val offerId: String) : BdUiDetail
}

data class BdDashboardStats(
  val totalBusinesses: Int = 0,
  val dealersAndDistributors: Int = 0,
  val corporateCompanies: Int = 0,
  val activeOffers: Int = 0,
  val expiringSoonOffers: Int = 0,
  val savedItems: Int = 0,
  val unreadNotifications: Int = 0,
  val openReports: Int = 0
)
