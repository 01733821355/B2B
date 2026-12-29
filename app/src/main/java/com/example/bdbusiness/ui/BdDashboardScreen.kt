package com.example.bdbusiness.ui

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
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.BusinessCenter
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Storefront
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdDashboardStats
import com.example.bdbusiness.data.BdExportHelper
import com.example.bdbusiness.data.BdTab
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce

@Composable
fun BdDashboardScreen(
  vm: BdBusinessViewModel,
  s: BdStrings,
  stats: BdDashboardStats,
  isAdmin: Boolean,
  onBackToHome: () -> Unit
) {
  val context = LocalContext.current
  val businesses by vm.businesses.collectAsState()
  val offers by vm.offers.collectAsState()
  val recentBizIds by vm.recentlyViewedBusinessIds.collectAsState()
  val recentBiz = recentBizIds.mapNotNull { id -> businesses.find { it.id == id } }.take(4)

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bd_dashboard_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    // Hero Header
    item {
      Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
      ) {
        Box(
          modifier = Modifier
            .fillMaxWidth()
            .background(
              Brush.linearGradient(
                listOf(Color(0xFF064E3B), Color(0xFF0F766E), Color(0xFF0C4A6E))
              )
            )
            .padding(18.dp)
        ) {
          Column {
            Text(
              text = s.moduleTitle,
              fontSize = 20.sp,
              fontWeight = FontWeight.ExtraBold,
              color = Color.White
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
              text = s.moduleSubtitle,
              fontSize = 12.sp,
              color = Color.White.copy(alpha = 0.88f)
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                  .interactiveBounce(onClick = onBackToHome)
                  .testTag("bd_dashboard_back_home")
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(Icons.Default.ArrowBack, contentDescription = s.backToHome, tint = Color.White, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text(s.backToHome, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
              }
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color.White.copy(alpha = 0.16f),
                modifier = Modifier
                  .interactiveBounce(onClick = { vm.restoreDirectory() })
                  .testTag("bd_dashboard_refresh_dir")
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                  verticalAlignment = Alignment.CenterVertically
                ) {
                  Icon(Icons.Default.Refresh, contentDescription = "Refresh Directory", tint = Color.White, modifier = Modifier.size(14.dp))
                  Spacer(modifier = Modifier.width(4.dp))
                  Text("Refresh", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
              }
              if (isAdmin) {
                Surface(
                  shape = RoundedCornerShape(10.dp),
                  color = Color(0xFFF59E0B),
                  modifier = Modifier
                    .interactiveBounce(onClick = { vm.selectTab(BdTab.ADMIN) })
                    .testTag("bd_open_admin_badge")
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                  ) {
                    Icon(Icons.Default.AdminPanelSettings, contentDescription = s.adminConsole, tint = Color(0xFF0F172A), modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(s.adminConsole, color = Color(0xFF0F172A), fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold)
                  }
                }
              }
            }
          }
        }
      }
    }

    // Disclaimer Strip
    item {
      BdDisclaimerStrip(text = s.disclaimerBanner)
    }

    // Live Firestore Summary KPI Cards (2x3 grid)
    item {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          BdStatTile(s.totalBusinesses, stats.totalBusinesses.toString(), Icons.Default.Business, Color(0xFF0F766E), Modifier.weight(1f)) {
            vm.selectTab(BdTab.BUSINESSES)
          }
          BdStatTile(s.dealersDistributors, stats.dealersAndDistributors.toString(), Icons.Default.Storefront, Color(0xFF1D4ED8), Modifier.weight(1f)) {
            vm.bizCategory.value = "Dealer"
            vm.selectTab(BdTab.BUSINESSES)
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          BdStatTile(s.corporateCompanies, stats.corporateCompanies.toString(), Icons.Default.BusinessCenter, Color(0xFF6D28D9), Modifier.weight(1f)) {
            vm.bizCategory.value = "Corporate"
            vm.selectTab(BdTab.BUSINESSES)
          }
          BdStatTile(s.activeOffers, stats.activeOffers.toString(), Icons.Default.LocalOffer, Color(0xFF047857), Modifier.weight(1f)) {
            vm.offerQuickFilter.value = "Active"
            vm.selectTab(BdTab.OFFERS)
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
          BdStatTile(s.expiringSoon, stats.expiringSoonOffers.toString(), Icons.Default.Schedule, Color(0xFFD97706), Modifier.weight(1f)) {
            vm.offerQuickFilter.value = "Expiring Soon"
            vm.selectTab(BdTab.OFFERS)
          }
          BdStatTile(s.savedItems, stats.savedItems.toString(), Icons.Default.Bookmark, Color(0xFFBE185D), Modifier.weight(1f)) {
            vm.selectTab(BdTab.SAVED)
          }
        }
      }
    }

    // 8 Module Navigation Sections
    item {
      Text(
        text = "Quick Navigation",
        fontSize = 14.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 4.dp)
      )
    }

    item {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          BdSectionCard(s.businessFinder, Icons.Default.Business, Modifier.weight(1f)) { vm.selectTab(BdTab.BUSINESSES) }
          BdSectionCard(s.offersFinder, Icons.Default.LocalOffer, Modifier.weight(1f)) { vm.selectTab(BdTab.OFFERS) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          BdSectionCard(s.mapExplorer, Icons.Default.Map, Modifier.weight(1f)) { vm.selectTab(BdTab.MAP) }
          BdSectionCard(s.savedBusinesses, Icons.Default.Bookmark, Modifier.weight(1f)) { vm.selectTab(BdTab.SAVED) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          BdSectionCard(s.savedOffers, Icons.Default.LocalOffer, Modifier.weight(1f)) { vm.selectTab(BdTab.SAVED) }
          BdSectionCard(s.recentSearches, Icons.Default.History, Modifier.weight(1f)) { vm.selectTab(BdTab.HISTORY) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
          BdSectionCard(
            if (stats.unreadNotifications > 0) "${s.notifications} (${stats.unreadNotifications})" else s.notifications,
            Icons.Default.Notifications,
            Modifier.weight(1f)
          ) { vm.selectTab(BdTab.NOTIFICATIONS) }
          BdSectionCard(s.myReports, Icons.Default.Flag, Modifier.weight(1f)) { vm.selectTab(BdTab.REPORTS) }
        }
      }
    }

    // Export Reports Bar (CSV / Excel via FileProvider)
    item {
      Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
      ) {
        Column(modifier = Modifier.padding(14.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Download, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Export Directory & Offers", fontSize = 13.sp, fontWeight = FontWeight.Bold)
          }
          Spacer(modifier = Modifier.height(10.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
              onClick = {
                BdExportHelper.exportBusinessesCsv(context, businesses)
                  .onSuccess { context.startActivity(it) }
              },
              modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Biz CSV", fontSize = 11.sp) }
            OutlinedButton(
              onClick = {
                BdExportHelper.exportBusinessesExcel(context, businesses)
                  .onSuccess { context.startActivity(it) }
              },
              modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Biz XLS", fontSize = 11.sp) }
            OutlinedButton(
              onClick = {
                BdExportHelper.exportOffersCsv(context, offers)
                  .onSuccess { context.startActivity(it) }
              },
              modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Offers CSV", fontSize = 11.sp) }
            OutlinedButton(
              onClick = {
                BdExportHelper.exportOffersExcel(context, offers)
                  .onSuccess { context.startActivity(it) }
              },
              modifier = Modifier.weight(1f).height(48.dp)
            ) { Text("Offers XLS", fontSize = 11.sp) }
          }
        }
      }
    }

    // Recently Viewed Businesses
    if (recentBiz.isNotEmpty()) {
      item {
        Text("Recently Viewed", fontSize = 14.sp, fontWeight = FontWeight.Bold)
      }
      item {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          recentBiz.forEach { b ->
            Card(
              modifier = Modifier
                .fillMaxWidth()
                .interactiveBounce(onClick = { vm.openBusinessDetail(b.id) }),
              shape = RoundedCornerShape(14.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
              ) {
                Icon(Icons.Default.Storefront, contentDescription = null, tint = Color(0xFF0F766E))
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(b.companyName, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                  Text("${b.businessCategory} • ${b.district}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                BdVerificationBadge(b.verificationStatus, s)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BdStatTile(
  label: String,
  value: String,
  icon: ImageVector,
  accent: Color,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  Card(
    modifier = modifier.interactiveBounce(pressedScale = 0.96f, onClick = onClick),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Surface(
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.14f),
        modifier = Modifier.size(34.dp)
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(icon, contentDescription = label, tint = accent, modifier = Modifier.size(18.dp))
        }
      }
      Spacer(modifier = Modifier.height(10.dp))
      Text(
        text = value,
        fontSize = 22.sp,
        fontWeight = FontWeight.Black,
        color = MaterialTheme.colorScheme.onSurface
      )
      Text(
        text = label,
        fontSize = 11.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1
      )
    }
  }
}

@Composable
private fun BdSectionCard(
  title: String,
  icon: ImageVector,
  modifier: Modifier = Modifier,
  onClick: () -> Unit
) {
  Card(
    modifier = modifier
      .height(54.dp)
      .interactiveBounce(pressedScale = 0.97f, onClick = onClick),
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
  ) {
    Row(
      modifier = Modifier
        .fillMaxSize()
        .padding(horizontal = 12.dp),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
      Spacer(modifier = Modifier.width(8.dp))
      Text(
        text = title,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        color = MaterialTheme.colorScheme.onSurface
      )
    }
  }
}
