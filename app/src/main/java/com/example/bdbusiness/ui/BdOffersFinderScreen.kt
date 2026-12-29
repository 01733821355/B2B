package com.example.bdbusiness.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdConstants
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.data.BdOffer
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce

private val QUICK_OFFER_FILTERS = listOf(
  "All", "Bank", "Credit Card", "MFS", "Hotel", "Motel & Resort",
  "Restaurant", "Shopping Mall", "Chain Shop", "Airlines", "Travel",
  "Electronics", "Active", "Expiring Soon"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BdOffersFinderScreen(
  vm: BdBusinessViewModel,
  s: BdStrings
) {
  val query by vm.offerQuery.collectAsState()
  val quick by vm.offerQuickFilter.collectAsState()
  val offerType by vm.offerTypeFilter.collectAsState()
  val district by vm.offerDistrictFilter.collectAsState()
  val bankFilter by vm.offerBankFilter.collectAsState()
  val includeExpired by vm.offerIncludeExpired.collectAsState()
  val results by vm.filteredOffers.collectAsState()
  val savedOffers by vm.savedOffers.collectAsState()

  val context = LocalContext.current
  val openExternal: (String) -> Unit = { raw ->
    val safe = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
  }
  var showAdvanced by remember { mutableStateOf(false) }
  var typeExpanded by remember { mutableStateOf(false) }
  var distExpanded by remember { mutableStateOf(false) }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bd_offers_finder_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    item {
      BdDisclaimerStrip(text = s.disclaimerBanner)
    }

    item {
      OutlinedTextField(
        value = query,
        onValueChange = { vm.offerQuery.value = it },
        placeholder = { Text(s.searchOffersHint, fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
          if (query.isNotBlank()) {
            IconButton(onClick = { vm.offerQuery.value = "" }) {
              Icon(Icons.Default.Clear, contentDescription = "Clear search")
            }
          }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("bd_offer_search_input")
      )
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        OutlinedButton(
          onClick = { showAdvanced = !showAdvanced },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.height(48.dp)
        ) {
          Icon(Icons.Default.FilterList, contentDescription = "Advanced Filters", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Advanced", fontSize = 12.sp)
        }
        if (query.trim().length >= 2) {
          TextButton(
            onClick = { vm.saveSearch(query, "OFFER", if (district == "ALL") "" else district, quick) },
            modifier = Modifier.height(48.dp)
          ) { Text("Log", fontSize = 11.5.sp) }
        }
        Spacer(modifier = Modifier.weight(1f))
        TextButton(onClick = { vm.clearOfferFilters() }, modifier = Modifier.height(48.dp)) {
          Text(s.clearFilters, fontSize = 11.5.sp)
        }
      }
    }

    item {
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        QUICK_OFFER_FILTERS.forEach { label ->
          FilterChip(
            selected = quick == label,
            onClick = { vm.offerQuickFilter.value = label },
            label = { Text(label, fontSize = 11.5.sp) }
          )
        }
      }
    }

    item {
      AnimatedVisibility(visible = showAdvanced) {
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            ExposedDropdownMenuBox(
              expanded = typeExpanded,
              onExpandedChange = { typeExpanded = !typeExpanded }
            ) {
              OutlinedTextField(
                value = if (offerType == "ALL") "All Offer Types" else offerType,
                onValueChange = {},
                readOnly = true,
                label = { Text("Offer Type", fontSize = 11.sp) },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = typeExpanded) },
                modifier = Modifier.menuAnchor().fillMaxWidth()
              )
              ExposedDropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                DropdownMenuItem(text = { Text("All Offer Types") }, onClick = {
                  vm.offerTypeFilter.value = "ALL"
                  typeExpanded = false
                })
                BdConstants.OFFER_TYPES.forEach { t ->
                  DropdownMenuItem(text = { Text(t) }, onClick = {
                    vm.offerTypeFilter.value = t
                    typeExpanded = false
                  })
                }
              }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                value = bankFilter,
                onValueChange = { vm.offerBankFilter.value = it },
                label = { Text("Bank Name") },
                singleLine = true,
                modifier = Modifier.weight(1f)
              )
              ExposedDropdownMenuBox(
                expanded = distExpanded,
                onExpandedChange = { distExpanded = !distExpanded },
                modifier = Modifier.weight(1f)
              ) {
                OutlinedTextField(
                  value = if (district == "ALL") "All Districts" else district,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("District", fontSize = 11.sp) },
                  trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = distExpanded) },
                  modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = distExpanded, onDismissRequest = { distExpanded = false }) {
                  DropdownMenuItem(text = { Text("All Districts") }, onClick = {
                    vm.offerDistrictFilter.value = "ALL"
                    distExpanded = false
                  })
                  BdLocationData.allDistricts.forEach { d ->
                    DropdownMenuItem(text = { Text(d) }, onClick = {
                      vm.offerDistrictFilter.value = d
                      distExpanded = false
                    })
                  }
                }
              }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
              Checkbox(
                checked = includeExpired,
                onCheckedChange = { vm.offerIncludeExpired.value = it }
              )
              Text("Include expired / archived offers", fontSize = 12.sp)
            }
          }
        }
      }
    }

    item {
      Text(
        text = "${results.size} offer(s) found",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    if (results.isEmpty()) {
      item {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
          BdEmptyState(icon = Icons.Default.LocalOffer, message = s.noOffersEmpty)
          Spacer(modifier = Modifier.height(8.dp))
          OutlinedButton(
            onClick = { vm.restoreDirectory() },
            modifier = Modifier.height(48.dp)
          ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Load Official BD Directory")
          }
        }
      }
    } else {
      items(results, key = { it.id }) { offer ->
        val isSaved = savedOffers.any { it.offerId == offer.id }
        BdOfferCard(
          offer = offer,
          isSaved = isSaved,
          s = s,
          onClick = { vm.openOfferDetail(offer.id) },
          onToggleSave = { vm.toggleSaveOffer(offer) },
          onOpenUrl = openExternal
        )
      }
    }
  }
}

@Composable
private fun BdOfferCard(
  offer: BdOffer,
  isSaved: Boolean,
  s: BdStrings,
  onClick: () -> Unit,
  onToggleSave: () -> Unit,
  onOpenUrl: (String) -> Unit
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .interactiveBounce(pressedScale = 0.98f, onClick = onClick)
      .testTag("bd_offer_card_${offer.id}"),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Column(modifier = Modifier.weight(1f)) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            BdOfferStatusBadge(offer.offerStatus)
            BdVerificationBadge(offer.verificationStatus, s)
          }
          Spacer(modifier = Modifier.height(6.dp))
          Text(
            text = offer.title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
          )
          Text(
            text = listOf(offer.merchantName, offer.bankName).filter { it.isNotBlank() }.joinToString(" • "),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold
          )
        }
        IconButton(onClick = onToggleSave) {
          Icon(
            imageVector = if (isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
            contentDescription = if (isSaved) s.saved else s.save,
            tint = if (isSaved) Color(0xFFBE185D) else MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
      }

      Spacer(modifier = Modifier.height(6.dp))
      Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Surface(
          shape = RoundedCornerShape(6.dp),
          color = Color(0xFF047857).copy(alpha = 0.14f)
        ) {
          Text(
            text = offer.discountText.ifBlank { offer.offerType },
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF047857),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
          )
        }
        if (offer.promoCode.isNotBlank()) {
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color(0xFF1D4ED8).copy(alpha = 0.12f)
          ) {
            Text(
              text = "Code: ${offer.promoCode}",
              fontSize = 10.sp,
              fontWeight = FontWeight.Bold,
              color = Color(0xFF1D4ED8),
              modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
            )
          }
        }
      }

      Spacer(modifier = Modifier.height(6.dp))
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(13.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
          Spacer(modifier = Modifier.width(4.dp))
          Text(
            text = if (offer.validUntil.isNotBlank()) "Valid until ${offer.validUntil}" else "Check merchant for validity",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
          )
        }
        if (offer.sourceName.isNotBlank()) {
          Text(offer.sourceName, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }
      if (offer.sourceLink.isNotBlank() || offer.facebookLink.isNotBlank()) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          if (offer.sourceLink.isNotBlank()) {
            OutlinedButton(
              onClick = { onOpenUrl(offer.sourceLink) },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text("Official Site", fontSize = 11.5.sp, maxLines = 1)
            }
          }
          if (offer.facebookLink.isNotBlank()) {
            OutlinedButton(
              onClick = { onOpenUrl(offer.facebookLink) },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text("Facebook", fontSize = 11.5.sp, maxLines = 1)
            }
          }
        }
      }
    }
  }
}
