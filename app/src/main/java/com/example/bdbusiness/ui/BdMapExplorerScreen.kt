package com.example.bdbusiness.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import com.example.BuildConfig
import com.example.bdbusiness.data.BdConstants
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.MarkerState
import com.google.maps.android.compose.rememberCameraPositionState

@Composable
fun BdMapExplorerScreen(
  vm: BdBusinessViewModel,
  s: BdStrings
) {
  val context = LocalContext.current
  val businesses by vm.businesses.collectAsState()
  val userLoc by vm.userLatLng.collectAsState()
  var selectedCategory by remember { mutableStateOf("ALL") }
  var selectedDivision by remember { mutableStateOf("ALL") }

  val mapsApiKey = try {
    BuildConfig.GOOGLE_MAPS_API_KEY
  } catch (_: Throwable) {
    ""
  }
  val hasValidMapsKey = mapsApiKey.isNotBlank() && !mapsApiKey.startsWith("MY_")

  val visibleBusinesses = remember(businesses, selectedCategory, selectedDivision) {
    businesses.filter { b ->
      val catOk = selectedCategory == "ALL" || b.businessCategory.equals(selectedCategory, true)
      val divOk = selectedDivision == "ALL" || b.division.equals(selectedDivision, true)
      catOk && divOk
    }
  }

  Column(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bd_map_explorer_screen")
  ) {
    // Filter strips
    Row(
      modifier = Modifier
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 12.dp, vertical = 6.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      FilterChip(
        selected = selectedDivision == "ALL",
        onClick = { selectedDivision = "ALL" },
        label = { Text(s.allLocations, fontSize = 11.sp) }
      )
      BdLocationData.divisions.forEach { d ->
        FilterChip(
          selected = selectedDivision == d,
          onClick = { selectedDivision = d },
          label = { Text(d, fontSize = 11.sp) }
        )
      }
    }

    Row(
      modifier = Modifier
        .horizontalScroll(rememberScrollState())
        .padding(horizontal = 12.dp, vertical = 2.dp),
      horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
      FilterChip(
        selected = selectedCategory == "ALL",
        onClick = { selectedCategory = "ALL" },
        label = { Text(s.allCategories, fontSize = 11.sp) }
      )
      BdConstants.BUSINESS_CATEGORIES.forEach { c ->
        FilterChip(
          selected = selectedCategory == c,
          onClick = { selectedCategory = c },
          label = { Text(c, fontSize = 11.sp) }
        )
      }
    }

    if (hasValidMapsKey) {
      val initialCenter = remember(selectedDivision, userLoc) {
        when {
          selectedDivision != "ALL" -> {
            val pair = BdLocationData.divisionCenters[selectedDivision] ?: (23.8103 to 90.4125)
            LatLng(pair.first, pair.second)
          }
          userLoc != null -> LatLng(userLoc!!.first, userLoc!!.second)
          else -> LatLng(23.8103, 90.4125) // Dhaka, Bangladesh
        }
      }
      val cameraState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(initialCenter, if (selectedDivision == "ALL") 7f else 11f)
      }

      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(320.dp)
          .padding(horizontal = 12.dp, vertical = 6.dp)
      ) {
        GoogleMap(
          modifier = Modifier.fillMaxSize(),
          cameraPositionState = cameraState
        ) {
          visibleBusinesses.forEach { biz ->
            Marker(
              state = MarkerState(position = LatLng(biz.latitude, biz.longitude)),
              title = biz.companyName,
              snippet = "${biz.businessCategory} • ${biz.district}",
              onInfoWindowClick = { vm.openBusinessDetail(biz.id) }
            )
          }
        }
      }
    } else {
      // Honest configuration notice when GOOGLE_MAPS_API_KEY is not configured in Secrets
      Card(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 12.dp, vertical = 6.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.35f)),
        border = BorderStroke(1.dp, Color(0xFFD97706).copy(alpha = 0.55f))
      ) {
        Row(
          modifier = Modifier.padding(14.dp),
          verticalAlignment = Alignment.Top
        ) {
          Icon(
            Icons.Default.WarningAmber,
            contentDescription = null,
            tint = Color(0xFFD97706),
            modifier = Modifier.size(22.dp)
          )
          Spacer(modifier = Modifier.width(10.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(s.mapKeyMissingTitle, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            Spacer(modifier = Modifier.height(3.dp))
            Text(s.mapKeyMissingDesc, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }

    // List of coordinate-linked businesses for quick navigation
    LazyColumn(
      modifier = Modifier.weight(1f),
      contentPadding = PaddingValues(12.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      if (visibleBusinesses.isEmpty()) {
        item { BdEmptyState(Icons.Default.Map, s.noBusinessesEmpty) }
      } else {
        items(visibleBusinesses, key = { it.id }) { biz ->
          Card(
            modifier = Modifier
              .fillMaxWidth()
              .interactiveBounce(onClick = { vm.openBusinessDetail(biz.id) }),
            shape = RoundedCornerShape(14.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Row(
              modifier = Modifier.padding(12.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Icon(Icons.Default.LocationOn, contentDescription = null, tint = Color(0xFF0F766E))
              Spacer(modifier = Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(biz.companyName, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Text(
                  "${biz.businessCategory} • ${biz.district} (${String.format("%.4f", biz.latitude)}, ${String.format("%.4f", biz.longitude)})",
                  fontSize = 11.sp,
                  color = MaterialTheme.colorScheme.onSurfaceVariant
                )
              }
              OutlinedButton(
                onClick = {
                  val uri = Uri.parse("geo:${biz.latitude},${biz.longitude}?q=${biz.latitude},${biz.longitude}(${Uri.encode(biz.companyName)})")
                  context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                },
                modifier = Modifier.height(48.dp)
              ) {
                Icon(Icons.Default.Navigation, contentDescription = s.navigate, modifier = Modifier.size(16.dp))
              }
            }
          }
        }
      }
    }
  }
}
