package com.example.bdbusiness.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.i18n.BdStrings

@Composable
fun BdBusinessDetailScreen(
  businessId: String,
  vm: BdBusinessViewModel,
  s: BdStrings,
  onShare: (String) -> Unit,
  onClose: () -> Unit
) {
  val context = LocalContext.current
  val businesses by vm.businesses.collectAsState()
  val savedBiz by vm.savedBusinesses.collectAsState()
  val userLoc by vm.userLatLng.collectAsState()
  val biz = businesses.find { it.id == businessId }
  var showReport by remember { mutableStateOf(false) }

  if (biz == null) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      BdEmptyState(Icons.Default.Flag, "This business listing is no longer available.")
      Spacer(modifier = Modifier.height(12.dp))
      Button(onClick = onClose) { Text(s.backToHome) }
    }
    return
  }

  val isSaved = savedBiz.any { it.businessId == biz.id }
  val distance = userLoc?.let { (lat, lng) -> BdLocationData.distanceKm(lat, lng, biz.latitude, biz.longitude) }

  val openUrl: (String) -> Unit = { raw ->
    val safeUrl = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))) }
  }

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("bd_business_detail_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(modifier = Modifier.padding(16.dp)) {
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BdVerificationBadge(biz.verificationStatus, s)
            if (distance != null) {
              Text(BdLocationData.formatDistance(distance), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F766E))
            }
          }
          Spacer(modifier = Modifier.height(8.dp))
          Text(biz.companyName, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
          Text("${biz.businessCategory} • ${biz.industry.ifBlank { "General" }}", fontSize = 12.5.sp, color = MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.height(12.dp))

          // Primary Actions Row
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
              onClick = { vm.toggleSaveBusiness(biz) },
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (isSaved) s.saved else s.save, fontSize = 12.sp)
            }
            OutlinedButton(
              onClick = {
                val uri = Uri.parse("geo:${biz.latitude},${biz.longitude}?q=${biz.latitude},${biz.longitude}(${Uri.encode(biz.companyName)})")
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
              },
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(s.navigate, fontSize = 12.sp)
            }
          }
        }
      }
    }

    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Business Profile", fontWeight = FontWeight.Bold, fontSize = 14.sp)
          BdDetailRow("Address", biz.fullAddress)
          BdDetailRow("Location", listOf(biz.area, biz.upazila, biz.district, biz.division, biz.postcode).filter { it.isNotBlank() }.joinToString(", "))
          BdDetailRow("Business Type", biz.businessType)
          BdDetailRow("Dealer/Distributor", biz.dealerDistributorStatus)
          BdDetailRow("Entity Status", biz.entityStatus)
          BdDetailRow("Contact Person", biz.contactPerson)
          BdDetailRow("Last Verified", biz.lastVerifiedDate)
          BdDetailRow("Coordinates", "${biz.latitude}, ${biz.longitude}")
        }
      }
    }

    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text("Contact & Links", fontWeight = FontWeight.Bold, fontSize = 14.sp)
          if (biz.phoneNumber.isNotBlank()) {
            OutlinedButton(
              onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${biz.phoneNumber}"))) } },
              modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
              Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(biz.phoneNumber)
            }
          }
          if (biz.emailAddress.isNotBlank()) {
            OutlinedButton(
              onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${biz.emailAddress}"))) } },
              modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
              Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text(biz.emailAddress)
            }
          }
          if (biz.website.isNotBlank()) {
            OutlinedButton(onClick = { openUrl(biz.website) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Website")
            }
          }
          if (biz.facebookPage.isNotBlank()) {
            OutlinedButton(onClick = { openUrl(biz.facebookPage) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Facebook Page")
            }
          }
          if (biz.linkedinPage.isNotBlank()) {
            OutlinedButton(onClick = { openUrl(biz.linkedinPage) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("LinkedIn Page")
            }
          }
          if (biz.sourceLink.isNotBlank()) {
            OutlinedButton(onClick = { openUrl(biz.sourceLink) }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(8.dp))
              Text("Source Link")
            }
          }
        }
      }
    }

    item {
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
          onClick = {
            onShare("${biz.companyName} (${biz.businessCategory})\n${biz.fullAddress}\n${biz.phoneNumber}\nhttps://maps.google.com/?q=${biz.latitude},${biz.longitude}")
          },
          modifier = Modifier.weight(1f).height(48.dp)
        ) {
          Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(s.share)
        }
        OutlinedButton(
          onClick = { showReport = true },
          modifier = Modifier.weight(1f).height(48.dp)
        ) {
          Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(s.reportIssue)
        }
      }
    }
  }

  if (showReport) {
    BdReportIssueDialog(
      targetTitle = biz.companyName,
      onDismiss = { showReport = false },
      onSubmit = { reason, details ->
        vm.submitReport("BUSINESS", biz.id, biz.companyName, reason, details)
        showReport = false
      }
    )
  }
}

@Composable
fun BdOfferDetailScreen(
  offerId: String,
  vm: BdBusinessViewModel,
  s: BdStrings,
  onShare: (String) -> Unit,
  onClose: () -> Unit
) {
  val context = LocalContext.current
  val language by vm.language.collectAsState()
  val isBn = language == BdLanguage.BN
  val offers by vm.offers.collectAsState()
  val savedOffers by vm.savedOffers.collectAsState()
  val offer = offers.find { it.id == offerId }
  var showReport by remember { mutableStateOf(false) }

  if (offer == null) {
    Column(modifier = Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
      BdEmptyState(Icons.Default.Flag, "This offer is no longer available.")
      Spacer(modifier = Modifier.height(12.dp))
      Button(onClick = onClose) { Text(s.backToHome) }
    }
    return
  }

  val isSaved = savedOffers.any { it.offerId == offer.id }
  val theme = bdBannerTheme(offer.bannerKey)
  val displayTitle = if (isBn && offer.titleBn.isNotBlank()) offer.titleBn else offer.title
  val displayDesc = if (isBn && offer.descriptionBn.isNotBlank()) offer.descriptionBn else offer.description
  val displayTerms = if (isBn && offer.termsBn.isNotBlank()) offer.termsBn else offer.terms

  LazyColumn(
    modifier = Modifier.fillMaxSize().testTag("bd_offer_detail_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      BdDisclaimerStrip(text = s.disclaimerBanner)
    }
    item {
      Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column {
          Box(
            modifier = Modifier
              .fillMaxWidth()
              .background(Brush.linearGradient(listOf(theme.startColor, theme.endColor)))
              .padding(16.dp)
          ) {
            Icon(
              imageVector = theme.icon,
              contentDescription = null,
              tint = Color.White.copy(alpha = 0.16f),
              modifier = Modifier
                .size(72.dp)
                .align(Alignment.BottomEnd)
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = Color.White.copy(alpha = 0.92f)
                ) {
                  Text(
                    text = offer.sourceStatus.uppercase(),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = theme.startColor,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                  )
                }
                Surface(
                  shape = RoundedCornerShape(6.dp),
                  color = Color.Black.copy(alpha = 0.28f)
                ) {
                  Text(
                    text = offer.offerStatus.replace("_", " ").uppercase(),
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                  )
                }
              }
              Text(
                text = displayTitle,
                fontSize = 20.sp,
                lineHeight = 25.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White
              )
              Text(
                text = "${offer.merchantName}${if (offer.bankName.isNotBlank()) " • ${offer.bankName}" else ""}",
                fontSize = 13.sp,
                color = theme.accentColor,
                fontWeight = FontWeight.SemiBold
              )
            }
          }
          Column(modifier = Modifier.padding(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              BdDealTypeBadge(offer.dealType, language)
              BdVerificationBadge(offer.verificationStatus, s)
            }
            if (displayDesc.isNotBlank()) {
              Spacer(modifier = Modifier.height(10.dp))
              Text(displayDesc, fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              Button(
                onClick = { vm.toggleSaveOffer(offer) },
                modifier = Modifier.weight(1f).height(48.dp)
              ) {
                Icon(if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (isSaved) s.saved else s.save, fontSize = 12.sp)
              }
              OutlinedButton(
                onClick = {
                  onShare("$displayTitle\nMerchant: ${offer.merchantName}\nDeal: ${offer.discountText}\nPromo: ${offer.promoCode}\nValid Until: ${offer.validUntil}\nSource: ${offer.sourceLink}")
                },
                modifier = Modifier.weight(1f).height(48.dp)
              ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(s.share, fontSize = 12.sp)
              }
            }
          }
        }
      }
    }

    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Text(if (isBn) "অফারের বিস্তারিত" else "Offer Details", fontWeight = FontWeight.Bold, fontSize = 14.sp)
          BdDetailRow(if (isBn) "ডিলের ধরন" else "Deal Type", dealTypeDisplayLabel(offer.dealType, language))
          BdDetailRow(if (isBn) "অফার টাইপ" else "Offer Type", offer.offerType)
          BdDetailRow(if (isBn) "ক্যাটাগরি" else "Category", offer.category)
          BdDetailRow(if (isBn) "সোর্স স্ট্যাটাস" else "Source Status", offer.sourceStatus)
          BdDetailRow(if (isBn) "ব্যাংক / কার্ড" else "Bank / Card", listOf(offer.bankName, offer.cardType).filter { it.isNotBlank() }.joinToString(" • "))
          BdDetailRow(if (isBn) "ডিসকাউন্ট" else "Discount", if (offer.discountPercent > 0) "${offer.discountPercent}%" else offer.discountText)
          BdDetailRow(if (isBn) "ক্যাশব্যাক" else "Cashback", if (offer.cashbackPercent > 0) "${offer.cashbackPercent}%" else "")
          BdDetailRow(if (isBn) "প্রোমো কোড" else "Promo Code", offer.promoCode)
          BdDetailRow(if (isBn) "অবস্থান" else "Location", listOf(offer.area, offer.district, offer.division).filter { it.isNotBlank() }.joinToString(", "))
          BdDetailRow(if (isBn) "শুরু" else "Valid From", offer.validFrom)
          BdDetailRow(if (isBn) "মেয়াদ" else "Valid Until", offer.validUntil)
          BdDetailRow(if (isBn) "শর্তাবলি" else "Terms", displayTerms)
          BdDetailRow(if (isBn) "সোর্সের নাম" else "Source Name", offer.sourceName)
          BdDetailRow(if (isBn) "সর্বশেষ যাচাই" else "Last Verified", offer.lastVerifiedDate)
          if (offer.sourceLink.isNotBlank()) {
            OutlinedButton(
              onClick = {
                val safe = if (offer.sourceLink.startsWith("http")) offer.sourceLink else "https://${offer.sourceLink}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
              },
              modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Open Official Source Link")
            }
          }
          if (offer.facebookLink.isNotBlank()) {
            OutlinedButton(
              onClick = {
                val safe = if (offer.facebookLink.startsWith("http")) offer.facebookLink else "https://${offer.facebookLink}"
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
              },
              modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text("Open Official Facebook Page")
            }
          }
        }
      }
    }

    item {
      OutlinedButton(
        onClick = { showReport = true },
        modifier = Modifier.fillMaxWidth().height(48.dp)
      ) {
        Icon(Icons.Default.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text("Report Expired / Incorrect Offer")
      }
    }
  }

  if (showReport) {
    BdReportIssueDialog(
      targetTitle = offer.title,
      onDismiss = { showReport = false },
      onSubmit = { reason, details ->
        vm.submitReport("OFFER", offer.id, offer.title, reason, details)
        showReport = false
      }
    )
  }
}

@Composable
private fun BdDetailRow(label: String, value: String) {
  if (value.isBlank()) return
  Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
    Text(
      text = "$label:",
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.width(120.dp)
    )
    Text(
      text = value,
      fontSize = 12.5.sp,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f)
    )
  }
}
