package com.example.bdbusiness.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class BdLanguage { EN, BN }

object BdConstants {
  const val BOOTSTRAP_ADMIN_EMAIL = "mdbappyhossain018@gmail.com"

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
    "Bank", "Credit Card", "Travel", "Restaurant", "Shopping",
    "Lifestyle", "Airlines", "Hotel", "Electronics", "Other"
  )

  val VERIFICATION_STATUSES = listOf("VERIFIED", "PENDING", "UNVERIFIED", "REJECTED")
  val OFFER_STATUSES = listOf("ACTIVE", "EXPIRING_SOON", "EXPIRED", "ARCHIVED")
  val REPORT_REASONS = listOf(
    "INCORRECT_INFO", "EXPIRED", "DUPLICATE", "CLOSED_BUSINESS", "SUSPICIOUS", "OTHER"
  )
  val SOURCE_TYPES = listOf("OFFICIAL_API", "RSS_FEED", "PUBLIC_JSON", "MANUAL")
  val RADIUS_OPTIONS_KM = listOf(1, 5, 10, 25, 50)
}

@Keep
@IgnoreExtraProperties
data class BdBusiness(
  @DocumentId val id: String = "",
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
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
) {
  fun toCreateMap(authorUid: String): Map<String, Any> = mapOf(
    "companyName" to companyName.trim().take(200),
    "fullAddress" to fullAddress.trim().take(400),
    "division" to division.trim().take(80),
    "district" to district.trim().take(80),
    "upazila" to upazila.trim().take(80),
    "area" to area.trim().take(120),
    "postcode" to postcode.trim().take(20),
    "businessCategory" to if (businessCategory in BdConstants.BUSINESS_CATEGORIES) businessCategory else "Other",
    "industry" to industry.trim().take(100),
    "businessType" to businessType.trim().take(100),
    "dealerDistributorStatus" to dealerDistributorStatus.trim().take(60),
    "entityStatus" to entityStatus.trim().take(60),
    "contactPerson" to contactPerson.trim().take(120),
    "phoneNumber" to phoneNumber.trim().take(40),
    "emailAddress" to emailAddress.trim().take(150),
    "website" to website.trim().take(300),
    "facebookPage" to facebookPage.trim().take(300),
    "linkedinPage" to linkedinPage.trim().take(300),
    "googleMapsUrl" to googleMapsUrl.trim().take(400),
    "latitude" to latitude.coerceIn(-90.0, 90.0),
    "longitude" to longitude.coerceIn(-180.0, 180.0),
    "sourceLink" to sourceLink.trim().take(400),
    "lastVerifiedDate" to lastVerifiedDate.trim().take(40),
    "verificationStatus" to if (verificationStatus in BdConstants.VERIFICATION_STATUSES) verificationStatus else "PENDING",
    "createdBy" to authorUid,
    "createdAt" to FieldValue.serverTimestamp(),
    "updatedAt" to FieldValue.serverTimestamp()
  )

  fun toUpdateMap(): Map<String, Any> = mapOf(
    "companyName" to companyName.trim().take(200),
    "fullAddress" to fullAddress.trim().take(400),
    "division" to division.trim().take(80),
    "district" to district.trim().take(80),
    "upazila" to upazila.trim().take(80),
    "area" to area.trim().take(120),
    "postcode" to postcode.trim().take(20),
    "businessCategory" to if (businessCategory in BdConstants.BUSINESS_CATEGORIES) businessCategory else "Other",
    "industry" to industry.trim().take(100),
    "businessType" to businessType.trim().take(100),
    "dealerDistributorStatus" to dealerDistributorStatus.trim().take(60),
    "entityStatus" to entityStatus.trim().take(60),
    "contactPerson" to contactPerson.trim().take(120),
    "phoneNumber" to phoneNumber.trim().take(40),
    "emailAddress" to emailAddress.trim().take(150),
    "website" to website.trim().take(300),
    "facebookPage" to facebookPage.trim().take(300),
    "linkedinPage" to linkedinPage.trim().take(300),
    "googleMapsUrl" to googleMapsUrl.trim().take(400),
    "latitude" to latitude.coerceIn(-90.0, 90.0),
    "longitude" to longitude.coerceIn(-180.0, 180.0),
    "sourceLink" to sourceLink.trim().take(400),
    "lastVerifiedDate" to lastVerifiedDate.trim().take(40),
    "verificationStatus" to if (verificationStatus in BdConstants.VERIFICATION_STATUSES) verificationStatus else "PENDING",
    "updatedAt" to FieldValue.serverTimestamp()
  )
}

@Keep
@IgnoreExtraProperties
data class BdOffer(
  @DocumentId val id: String = "",
  val title: String = "",
  val description: String = "",
  val merchantName: String = "",
  val bankName: String = "",
  val cardType: String = "",
  val offerType: String = "Other",
  val category: String = "Other",
  val discountText: String = "",
  val cashbackPercent: Double = 0.0,
  val promoCode: String = "",
  val division: String = "",
  val district: String = "",
  val area: String = "",
  val validFrom: String = "",
  val validUntil: String = "",
  val terms: String = "",
  val sourceName: String = "",
  val sourceLink: String = "",
  val verificationStatus: String = "UNVERIFIED",
  val offerStatus: String = "ACTIVE",
  val duplicateHash: String = "",
  val lastVerifiedDate: String = "",
  val createdBy: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
) {
  fun computeDuplicateHash(): String {
    val norm = "${merchantName.lowercase().trim()}|${title.lowercase().trim()}|${bankName.lowercase().trim()}|${validUntil.trim()}"
    return norm.hashCode().toUInt().toString(16)
  }

  fun toCreateMap(authorUid: String): Map<String, Any> = mapOf(
    "title" to title.trim().take(220),
    "description" to description.trim().take(1200),
    "merchantName" to merchantName.trim().take(150),
    "bankName" to bankName.trim().take(120),
    "cardType" to cardType.trim().take(120),
    "offerType" to offerType.trim().ifBlank { "Other" }.take(80),
    "category" to category.trim().ifBlank { "Other" }.take(60),
    "discountText" to discountText.trim().take(100),
    "cashbackPercent" to cashbackPercent.coerceIn(0.0, 100.0),
    "promoCode" to promoCode.trim().take(60),
    "division" to division.trim().take(80),
    "district" to district.trim().take(80),
    "area" to area.trim().take(120),
    "validFrom" to validFrom.trim().take(30),
    "validUntil" to validUntil.trim().take(30),
    "terms" to terms.trim().take(1000),
    "sourceName" to sourceName.trim().take(150),
    "sourceLink" to sourceLink.trim().take(400),
    "verificationStatus" to if (verificationStatus in BdConstants.VERIFICATION_STATUSES) verificationStatus else "PENDING",
    "offerStatus" to if (offerStatus in BdConstants.OFFER_STATUSES) offerStatus else "ACTIVE",
    "duplicateHash" to duplicateHash.ifBlank { computeDuplicateHash() }.take(128),
    "lastVerifiedDate" to lastVerifiedDate.trim().take(40),
    "createdBy" to authorUid,
    "createdAt" to FieldValue.serverTimestamp(),
    "updatedAt" to FieldValue.serverTimestamp()
  )

  fun toUpdateMap(): Map<String, Any> = mapOf(
    "title" to title.trim().take(220),
    "description" to description.trim().take(1200),
    "merchantName" to merchantName.trim().take(150),
    "bankName" to bankName.trim().take(120),
    "cardType" to cardType.trim().take(120),
    "offerType" to offerType.trim().ifBlank { "Other" }.take(80),
    "category" to category.trim().ifBlank { "Other" }.take(60),
    "discountText" to discountText.trim().take(100),
    "cashbackPercent" to cashbackPercent.coerceIn(0.0, 100.0),
    "promoCode" to promoCode.trim().take(60),
    "division" to division.trim().take(80),
    "district" to district.trim().take(80),
    "area" to area.trim().take(120),
    "validFrom" to validFrom.trim().take(30),
    "validUntil" to validUntil.trim().take(30),
    "terms" to terms.trim().take(1000),
    "sourceName" to sourceName.trim().take(150),
    "sourceLink" to sourceLink.trim().take(400),
    "verificationStatus" to if (verificationStatus in BdConstants.VERIFICATION_STATUSES) verificationStatus else "PENDING",
    "offerStatus" to if (offerStatus in BdConstants.OFFER_STATUSES) offerStatus else "ACTIVE",
    "duplicateHash" to duplicateHash.ifBlank { computeDuplicateHash() }.take(128),
    "lastVerifiedDate" to lastVerifiedDate.trim().take(40),
    "updatedAt" to FieldValue.serverTimestamp()
  )
}

@Keep
@IgnoreExtraProperties
data class BdSavedBusiness(
  @DocumentId val id: String = "",
  val userId: String = "",
  val businessId: String = "",
  val companyName: String = "",
  val district: String = "",
  val businessCategory: String = "",
  @ServerTimestamp val savedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdSavedOffer(
  @DocumentId val id: String = "",
  val userId: String = "",
  val offerId: String = "",
  val title: String = "",
  val merchantName: String = "",
  val validUntil: String = "",
  @ServerTimestamp val savedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdSearchHistory(
  @DocumentId val id: String = "",
  val userId: String = "",
  val queryText: String = "",
  val moduleType: String = "BUSINESS",
  val district: String = "",
  val category: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdNotification(
  @DocumentId val id: String = "",
  val userId: String = "",
  val title: String = "",
  val body: String = "",
  val notifType: String = "SYSTEM",
  val targetId: String = "",
  val readState: String = "UNREAD",
  @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdUserReport(
  @DocumentId val id: String = "",
  val userId: String = "",
  val userEmail: String = "",
  val targetType: String = "OFFER",
  val targetId: String = "",
  val targetTitle: String = "",
  val reason: String = "INCORRECT_INFO",
  val details: String = "",
  val status: String = "OPEN",
  val adminNote: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdDataSource(
  @DocumentId val id: String = "",
  val name: String = "",
  val sourceType: String = "RSS_FEED",
  val category: String = "",
  val url: String = "",
  val enabledState: String = "ENABLED",
  val lastRunAt: String = "",
  val lastStatus: String = "NEVER",
  val lastError: String = "",
  val itemsCollected: Int = 0,
  @ServerTimestamp val createdAt: Timestamp? = null,
  @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BdAdminLog(
  @DocumentId val id: String = "",
  val adminUid: String = "",
  val adminEmail: String = "",
  val action: String = "",
  val targetType: String = "",
  val targetId: String = "",
  val summary: String = "",
  @ServerTimestamp val createdAt: Timestamp? = null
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
