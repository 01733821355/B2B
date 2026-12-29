package com.example.bdbusiness.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FlightTakeoff
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.RssFeed
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdConstants
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.i18n.BdStrings

@Composable
fun BdVerificationBadge(status: String, s: BdStrings, modifier: Modifier = Modifier) {
  val (bg, fg, label, icon) = when (status.uppercase()) {
    "VERIFIED" -> QuadBadge(Color(0xFF065F46), Color(0xFFD1FAE5), s.verified, Icons.Default.CheckCircle)
    "PENDING" -> QuadBadge(Color(0xFF92400E), Color(0xFFFEF3C7), s.pending, Icons.Default.HourglassEmpty)
    "REJECTED" -> QuadBadge(Color(0xFF991B1B), Color(0xFFFEE2E2), s.rejected, Icons.Default.ErrorOutline)
    else -> QuadBadge(Color(0xFF475569), Color(0xFFF1F5F9), s.unverified, Icons.Default.WarningAmber)
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = bg.copy(alpha = 0.16f),
    border = BorderStroke(1.dp, bg.copy(alpha = 0.5f))
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Icon(icon, contentDescription = label, tint = bg, modifier = Modifier.size(12.dp))
      Text(label, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = bg)
    }
  }
  @Suppress("UNUSED_VARIABLE")
  val unused = fg
}

@Composable
fun BdOfferStatusBadge(status: String, modifier: Modifier = Modifier) {
  val (color, label) = when (status.uppercase()) {
    "ACTIVE" -> Color(0xFF0F766E) to "ACTIVE"
    "EXPIRING_SOON" -> Color(0xFFD97706) to "EXPIRING SOON"
    "EXPIRED" -> Color(0xFFDC2626) to "EXPIRED"
    else -> Color(0xFF64748B) to "ARCHIVED"
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
  ) {
    Text(
      text = label,
      fontSize = 9.5.sp,
      fontWeight = FontWeight.ExtraBold,
      color = color,
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
    )
  }
}

@Composable
fun BdEmptyState(
  icon: ImageVector,
  message: String,
  modifier: Modifier = Modifier
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(24.dp),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(38.dp)
      )
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = message,
        fontSize = 13.sp,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }
  }
}

@Composable
fun BdDisclaimerStrip(text: String, modifier: Modifier = Modifier) {
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(12.dp),
    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f))
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(
        Icons.Default.Info,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.size(16.dp)
      )
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = text,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = MaterialTheme.colorScheme.onSurface
      )
    }
  }
}

@Composable
fun BdReportIssueDialog(
  targetTitle: String,
  onDismiss: () -> Unit,
  onSubmit: (reason: String, details: String) -> Unit
) {
  var selectedReason by remember { mutableStateOf(BdConstants.REPORT_REASONS.first()) }
  var details by remember { mutableStateOf("") }

  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Default.Flag, contentDescription = null) },
    title = { Text("Report Listing Issue", fontWeight = FontWeight.Bold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = targetTitle,
          fontSize = 12.5.sp,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(4.dp))
        BdConstants.REPORT_REASONS.forEach { reason ->
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { selectedReason = reason }
              .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            RadioButton(selected = selectedReason == reason, onClick = { selectedReason = reason })
            Text(reason.replace("_", " "), fontSize = 12.5.sp)
          }
        }
        OutlinedTextField(
          value = details,
          onValueChange = { if (it.length <= 1000) details = it },
          label = { Text("Additional details (optional)") },
          modifier = Modifier.fillMaxWidth().testTag("bd_report_details_input"),
          maxLines = 3
        )
      }
    },
    confirmButton = {
      Button(
        onClick = { onSubmit(selectedReason, details) },
        modifier = Modifier.testTag("bd_report_submit_btn")
      ) { Text("Submit Report") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Cancel") }
    }
  )
}

@Composable
fun BdSourceStatusBadge(sourceStatus: String, modifier: Modifier = Modifier) {
  val (color, label, icon) = when (sourceStatus.uppercase()) {
    "VERIFIED" -> Triple(Color(0xFF065F46), "VERIFIED", Icons.Default.CheckCircle)
    "FEED" -> Triple(Color(0xFF1D4ED8), "FEED", Icons.Default.RssFeed)
    "DEMO" -> Triple(Color(0xFF7C3AED), "DEMO", Icons.Default.Info)
    else -> Triple(Color(0xFF92400E), "PENDING", Icons.Default.HourglassEmpty)
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(8.dp),
    color = color.copy(alpha = 0.14f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
      Icon(icon, contentDescription = label, tint = color, modifier = Modifier.size(11.dp))
      Text(label, fontSize = 9.5.sp, fontWeight = FontWeight.ExtraBold, color = color)
    }
  }
}

fun dealTypeDisplayLabel(dealType: String, language: BdLanguage): String = when (dealType.uppercase()) {
  "ALL" -> if (language == BdLanguage.BN) "সব ডিল" else "All Deals"
  "B1G1" -> if (language == BdLanguage.BN) "১+১ ফ্রি" else "B1G1"
  "BANK_CARD" -> if (language == BdLanguage.BN) "ব্যাংক কার্ড" else "Bank Card"
  "CASHBACK" -> if (language == BdLanguage.BN) "ক্যাশব্যাক" else "Cashback"
  "EMI" -> if (language == BdLanguage.BN) "০% ইএমআই" else "0% EMI"
  "DISCOUNT" -> if (language == BdLanguage.BN) "ডিসকাউন্ট" else "Discount"
  else -> if (language == BdLanguage.BN) "অনলাইন ডিল" else "Online Deal"
}

@Composable
fun BdDealTypeBadge(dealType: String, language: BdLanguage, modifier: Modifier = Modifier) {
  val color = when (dealType.uppercase()) {
    "B1G1" -> Color(0xFFBE123C)
    "BANK_CARD" -> Color(0xFF1E40AF)
    "CASHBACK" -> Color(0xFF047857)
    "EMI" -> Color(0xFF6D28D9)
    "DISCOUNT" -> Color(0xFFB45309)
    else -> Color(0xFF0F766E)
  }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(7.dp),
    color = color.copy(alpha = 0.13f),
    border = BorderStroke(1.dp, color.copy(alpha = 0.35f))
  ) {
    Text(
      text = dealTypeDisplayLabel(dealType, language),
      fontSize = 10.sp,
      fontWeight = FontWeight.Bold,
      color = color,
      modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
    )
  }
}

data class BdBannerTheme(
  val startColor: Color,
  val endColor: Color,
  val accentColor: Color,
  val icon: ImageVector,
  val labelEn: String,
  val labelBn: String
)

fun bdBannerTheme(bannerKey: String): BdBannerTheme = when (bannerKey.lowercase()) {
  "dining" -> BdBannerTheme(
    startColor = Color(0xFF881337),
    endColor = Color(0xFFD97706),
    accentColor = Color(0xFFFEF3C7),
    icon = Icons.Default.Restaurant,
    labelEn = "Dining & Buffet",
    labelBn = "ডাইনিং ও বুফে"
  )
  "banking" -> BdBannerTheme(
    startColor = Color(0xFF064E3B),
    endColor = Color(0xFF0F766E),
    accentColor = Color(0xFFD1FAE5),
    icon = Icons.Default.AccountBalance,
    labelEn = "Bank & MFS",
    labelBn = "ব্যাংক ও এমএফএস"
  )
  "travel" -> BdBannerTheme(
    startColor = Color(0xFF0C4A6E),
    endColor = Color(0xFF0284C7),
    accentColor = Color(0xFFE0F2FE),
    icon = Icons.Default.FlightTakeoff,
    labelEn = "Hotels & Flights",
    labelBn = "হোটেল ও ফ্লাইট"
  )
  else -> BdBannerTheme(
    startColor = Color(0xFF312E81),
    endColor = Color(0xFF0F766E),
    accentColor = Color(0xFFE0E7FF),
    icon = Icons.Default.ShoppingBag,
    labelEn = "Shopping & Tech",
    labelBn = "শপিং ও টেক"
  )
}

private data class QuadBadge(val bg: Color, val fg: Color, val label: String, val icon: ImageVector)
