package com.example.bdbusiness.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce

@Composable
fun BdSavedScreen(vm: BdBusinessViewModel, s: BdStrings) {
  val savedBiz by vm.savedBusinesses.collectAsState()
  val savedOffers by vm.savedOffers.collectAsState()
  var selectedTab by remember { mutableIntStateOf(0) }

  Column(modifier = Modifier.fillMaxSize()) {
    TabRow(selectedTabIndex = selectedTab) {
      Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("${s.savedBusinesses} (${savedBiz.size})", fontSize = 12.sp) })
      Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("${s.savedOffers} (${savedOffers.size})", fontSize = 12.sp) })
    }
    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      if (selectedTab == 0) {
        if (savedBiz.isEmpty()) {
          item { BdEmptyState(Icons.Default.Bookmark, s.noSavedEmpty) }
        } else {
          items(savedBiz, key = { it.id }) { item ->
            Card(
              modifier = Modifier.fillMaxWidth().interactiveBounce(onClick = { vm.openBusinessDetail(item.businessId) }),
              shape = RoundedCornerShape(14.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Storefront, contentDescription = null, tint = Color(0xFF0F766E))
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(item.companyName, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                  Text("${item.businessCategory} • ${item.district}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
            }
          }
        }
      } else {
        if (savedOffers.isEmpty()) {
          item { BdEmptyState(Icons.Default.Bookmark, s.noSavedEmpty) }
        } else {
          items(savedOffers, key = { it.id }) { item ->
            Card(
              modifier = Modifier.fillMaxWidth().interactiveBounce(onClick = { vm.openOfferDetail(item.offerId) }),
              shape = RoundedCornerShape(14.dp),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
              Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LocalOffer, contentDescription = null, tint = Color(0xFF047857))
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                  Text(item.title, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                  Text("${item.merchantName}${if (item.validUntil.isNotBlank()) " • Until ${item.validUntil}" else ""}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun BdHistoryScreen(vm: BdBusinessViewModel, s: BdStrings) {
  val history by vm.searchHistory.collectAsState()
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    if (history.isEmpty()) {
      item { BdEmptyState(Icons.Default.History, s.noHistoryEmpty) }
    } else {
      items(history, key = { it.id }) { item ->
        Card(
          modifier = Modifier.fillMaxWidth().interactiveBounce(onClick = { vm.applyRecentSearch(item) }),
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(item.queryText, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
              Text(
                listOf(item.moduleType, item.district, item.category).filter { it.isNotBlank() }.joinToString(" • "),
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
              )
            }
            IconButton(onClick = { vm.deleteSearchHistory(item.id) }) {
              Icon(Icons.Default.Delete, contentDescription = "Delete search", modifier = Modifier.size(18.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
fun BdNotificationsScreen(vm: BdBusinessViewModel, s: BdStrings) {
  val items by vm.notifications.collectAsState()
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    if (items.isEmpty()) {
      item { BdEmptyState(Icons.Default.Notifications, s.noNotificationsEmpty) }
    } else {
      items(items, key = { it.id }) { n ->
        val unread = n.readState == "UNREAD"
        Card(
          modifier = Modifier.fillMaxWidth().interactiveBounce(onClick = {
            if (unread) vm.markNotificationRead(n.id)
          }),
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(
            containerColor = if (unread) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface
          ),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Notifications, contentDescription = null, tint = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text(n.title, fontWeight = if (unread) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 13.5.sp)
              Text(n.body, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(onClick = { vm.deleteNotification(n.id) }) {
              Icon(Icons.Default.Delete, contentDescription = "Delete notification", modifier = Modifier.size(18.dp))
            }
          }
        }
      }
    }
  }
}

@Composable
fun BdMyReportsScreen(vm: BdBusinessViewModel, s: BdStrings) {
  val reports by vm.userReports.collectAsState()
  LazyColumn(
    modifier = Modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp)
  ) {
    if (reports.isEmpty()) {
      item { BdEmptyState(Icons.Default.Flag, s.noReportsEmpty) }
    } else {
      items(reports, key = { it.id }) { rep ->
        Card(
          shape = RoundedCornerShape(14.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
              Text(rep.targetTitle, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
              ) {
                Text(rep.status, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
              }
            }
            Text("${rep.targetType} • ${rep.reason.replace("_", " ")}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (rep.details.isNotBlank()) Text(rep.details, fontSize = 12.sp)
            if (rep.adminNote.isNotBlank()) {
              Text("Admin Note: ${rep.adminNote}", fontSize = 11.5.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            if (rep.status == "OPEN") {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { vm.deleteOwnOpenReport(rep.id) }) { Text("Withdraw", fontSize = 11.5.sp) }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
fun BdPrivacyPolicyDialog(onDismiss: () -> Unit) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Default.PrivacyTip, contentDescription = null) },
    title = { Text("Privacy & Data Notice", fontWeight = FontWeight.Bold) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          "1. No Extra Login: BD Business & Offers uses your existing RM Suite session directly—no Google Sign-In is required.",
          fontSize = 12.sp
        )
        Text(
          "2. Location Permission: GPS location is requested only when you tap Nearby GPS, solely to calculate distances within Bangladesh. Location is not tracked in the background by this module.",
          fontSize = 12.sp
        )
        Text(
          "3. Public Business & Offer Sources: Listings can be curated manually by Admin/Mentor roles or synced from authorized HTTPS public JSON/API feeds. Unverified listings are clearly labeled.",
          fontSize = 12.sp
        )
        Text(
          "4. Local On-Device Storage: Your businesses, offers, bookmarks, search history, notifications, and reports are stored privately on this device inside an isolated module file.",
          fontSize = 12.sp
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    }
  )
}
