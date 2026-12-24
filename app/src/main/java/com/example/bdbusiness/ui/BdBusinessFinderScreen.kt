package com.example.bdbusiness.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.core.content.ContextCompat
import com.example.bdbusiness.data.BdBusiness
import com.example.bdbusiness.data.BdConstants
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.data.BusinessSortOption
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce
import com.google.android.gms.location.LocationServices

@SuppressLint("MissingPermission")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BdBusinessFinderScreen(
  vm: BdBusinessViewModel,
  s: BdStrings
) {
  val context = LocalContext.current
  val query by vm.bizQuery.collectAsState()
  val division by vm.bizDivision.collectAsState()
  val district by vm.bizDistrict.collectAsState()
  val upazila by vm.bizUpazila.collectAsState()
  val category by vm.bizCategory.collectAsState()
  val radiusKm by vm.bizRadiusKm.collectAsState()
  val sort by vm.bizSort.collectAsState()
  val userLoc by vm.userLatLng.collectAsState()
  val results by vm.filteredBusinesses.collectAsState()
  val savedBiz by vm.savedBusinesses.collectAsState()

  var showFilters by remember { mutableStateOf(false) }
  var divExpanded by remember { mutableStateOf(false) }
  var distExpanded by remember { mutableStateOf(false) }
  var gpsStatus by remember { mutableStateOf<String?>(null) }

  val fetchLocation: () -> Unit = {
    val client = LocationServices.getFusedLocationProviderClient(context)
    client.lastLocation.addOnSuccessListener { loc ->
      if (loc != null) {
        vm.updateUserLocation(loc.latitude, loc.longitude)
        vm.bizSort.value = BusinessSortOption.NEAREST_FIRST
        gpsStatus = "GPS locked (${String.format("%.3f", loc.latitude)}, ${String.format("%.3f", loc.longitude)})"
      } else {
        gpsStatus = "Location unavailable. Turn on device GPS and retry."
      }
    }.addOnFailureListener {
      gpsStatus = "Unable to read GPS location."
    }
  }

  val permissionLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.RequestMultiplePermissions()
  ) { grants ->
    val fine = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true
    val coarse = grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    if (fine || coarse) {
      fetchLocation()
    } else {
      gpsStatus = "Location permission denied. Showing all Bangladesh results."
    }
  }

  val requestGps: () -> Unit = {
    val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
    val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
    if (hasFine || hasCoarse) {
      fetchLocation()
    } else {
      permissionLauncher.launch(
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
      )
    }
  }

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bd_business_finder_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp)
  ) {
    // Search Bar & Controls
    item {
      OutlinedTextField(
        value = query,
        onValueChange = { vm.bizQuery.value = it },
        placeholder = { Text(s.searchBusinessesHint, fontSize = 13.sp) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
          if (query.isNotBlank()) {
            IconButton(onClick = { vm.bizQuery.value = "" }) {
              Icon(Icons.Default.Clear, contentDescription = "Clear search")
            }
          }
        },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("bd_biz_search_input")
      )
    }

    // GPS + Filter + Save Search row
    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        OutlinedButton(
          onClick = requestGps,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.height(48.dp).testTag("bd_biz_gps_btn")
        ) {
          Icon(Icons.Default.MyLocation, contentDescription = s.nearbyGps, modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(s.nearbyGps, fontSize = 12.sp)
        }
        OutlinedButton(
          onClick = { showFilters = !showFilters },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.height(48.dp).testTag("bd_biz_filter_toggle")
        ) {
          Icon(Icons.Default.FilterList, contentDescription = "Filters", modifier = Modifier.size(16.dp))
          Spacer(modifier = Modifier.width(4.dp))
          Text("Filters", fontSize = 12.sp)
        }
        if (query.trim().length >= 2) {
          TextButton(
            onClick = {
              vm.saveSearch(query, "BUSINESS", if (district == "ALL") "" else district, if (category == "ALL") "" else category)
            },
            modifier = Modifier.height(48.dp)
          ) { Text("Log", fontSize = 11.5.sp) }
        }
        Spacer(modifier = Modifier.weight(1f))
        TextButton(onClick = { vm.clearBusinessFilters() }, modifier = Modifier.height(48.dp)) {
          Text(s.clearFilters, fontSize = 11.5.sp)
        }
      }
      if (gpsStatus != null) {
        Text(
          text = gpsStatus.orEmpty(),
          fontSize = 11.sp,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(top = 4.dp)
        )
      }
    }

    // Radius Chips (when GPS is active or user wants to filter)
    if (userLoc != null || showFilters) {
      item {
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
          FilterChip(
            selected = radiusKm == null,
            onClick = { vm.bizRadiusKm.value = null },
            label = { Text(s.allLocations, fontSize = 11.5.sp) }
          )
          BdConstants.RADIUS_OPTIONS_KM.forEach { km ->
            FilterChip(
              selected = radiusKm == km,
              onClick = {
                if (userLoc == null) requestGps()
                vm.bizRadiusKm.value = km
              },
              label = { Text("$km km", fontSize = 11.5.sp) }
            )
          }
        }
      }
    }

    // Expandable Location Filters
    item {
      AnimatedVisibility(visible = showFilters) {
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)),
          modifier = Modifier.fillMaxWidth()
        ) {
          Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              ExposedDropdownMenuBox(
                expanded = divExpanded,
                onExpandedChange = { divExpanded = !divExpanded },
                modifier = Modifier.weight(1f)
              ) {
                OutlinedTextField(
                  value = if (division == "ALL") "All Divisions" else division,
                  onValueChange = {},
                  readOnly = true,
                  label = { Text("Division", fontSize = 11.sp) },
                  trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = divExpanded) },
                  modifier = Modifier.menuAnchor().fillMaxWidth()
                )
                ExposedDropdownMenu(expanded = divExpanded, onDismissRequest = { divExpanded = false }) {
                  DropdownMenuItem(text = { Text("All Divisions") }, onClick = {
                    vm.bizDivision.value = "ALL"
                    vm.bizDistrict.value = "ALL"
                    divExpanded = false
                  })
                  BdLocationData.divisions.forEach { d ->
                    DropdownMenuItem(text = { Text(d) }, onClick = {
                      vm.bizDivision.value = d
                      vm.bizDistrict.value = "ALL"
                      divExpanded = false
                    })
                  }
                }
              }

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
                    vm.bizDistrict.value = "ALL"
                    distExpanded = false
                  })
                  BdLocationData.districtsForDivision(division).forEach { dist ->
                    DropdownMenuItem(text = { Text(dist) }, onClick = {
                      vm.bizDistrict.value = dist
                      distExpanded = false
                    })
                  }
                }
              }
            }

            OutlinedTextField(
              value = upazila,
              onValueChange = { vm.bizUpazila.value = it },
              label = { Text("Upazila / Area / Postcode") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth()
            )
          }
        }
      }
    }

    // 12 Business Categories Horizontal Strip
    item {
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        FilterChip(
          selected = category == "ALL",
          onClick = { vm.bizCategory.value = "ALL" },
          label = { Text(s.allCategories, fontSize = 11.5.sp) }
        )
        BdConstants.BUSINESS_CATEGORIES.forEach { cat ->
          FilterChip(
            selected = category == cat,
            onClick = { vm.bizCategory.value = cat },
            label = { Text(cat, fontSize = 11.5.sp) }
          )
        }
      }
    }

    // Sort Options
    item {
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Text("Sort:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FilterChip(selected = sort == BusinessSortOption.NEAREST_FIRST, onClick = { vm.bizSort.value = BusinessSortOption.NEAREST_FIRST }, label = { Text(s.sortNearest, fontSize = 11.sp) })
        FilterChip(selected = sort == BusinessSortOption.A_TO_Z, onClick = { vm.bizSort.value = BusinessSortOption.A_TO_Z }, label = { Text(s.sortAZ, fontSize = 11.sp) })
        FilterChip(selected = sort == BusinessSortOption.RECENTLY_ADDED, onClick = { vm.bizSort.value = BusinessSortOption.RECENTLY_ADDED }, label = { Text(s.sortRecent, fontSize = 11.sp) })
        FilterChip(selected = sort == BusinessSortOption.RECENTLY_VERIFIED, onClick = { vm.bizSort.value = BusinessSortOption.RECENTLY_VERIFIED }, label = { Text(s.sortVerified, fontSize = 11.sp) })
      }
    }

    item {
      Text(
        text = "${results.size} business(es) found",
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant
      )
    }

    if (results.isEmpty()) {
      item {
        BdEmptyState(icon = Icons.Default.Business, message = s.noBusinessesEmpty)
      }
    } else {
      items(results, key = { it.first.id }) { (biz, distanceKm) ->
        val isSaved = savedBiz.any { it.businessId == biz.id }
        BdBusinessCard(
          business = biz,
          distanceKm = distanceKm,
          isSaved = isSaved,
          s = s,
          onClick = { vm.openBusinessDetail(biz.id) },
          onToggleSave = { vm.toggleSaveBusiness(biz) }
        )
      }
    }
  }
}

@Composable
private fun BdBusinessCard(
  business: BdBusiness,
  distanceKm: Double?,
  isSaved: Boolean,
  s: BdStrings,
  onClick: () -> Unit,
  onToggleSave: () -> Unit
) {
  Card(
    modifier = Modifier
      .fillMaxWidth()
      .interactiveBounce(pressedScale = 0.98f, onClick = onClick)
      .testTag("bd_biz_card_${business.id}"),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
  ) {
    Column(modifier = Modifier.padding(14.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = business.companyName,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface
          )
          Spacer(modifier = Modifier.height(3.dp))
          Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = Color(0xFF0F766E).copy(alpha = 0.14f)
            ) {
              Text(
                text = business.businessCategory,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0F766E),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
              )
            }
            BdVerificationBadge(business.verificationStatus, s)
          }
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
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
          Icons.Default.LocationOn,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(14.dp)
        )
        Spacer(modifier = Modifier.width(4.dp))
        val locText = listOf(business.area, business.upazila, business.district, business.division)
          .filter { it.isNotBlank() }
          .distinct()
          .joinToString(", ")
        Text(
          text = locText.ifBlank { business.fullAddress.ifBlank { "Bangladesh" } },
          fontSize = 12.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.weight(1f)
        )
        if (distanceKm != null) {
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer
          ) {
            Text(
              text = BdLocationData.formatDistance(distanceKm),
              fontSize = 10.5.sp,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
            )
          }
        }
      }
      if (business.industry.isNotBlank() || business.phoneNumber.isNotBlank()) {
        Spacer(modifier = Modifier.height(4.dp))
        Text(
          text = listOf(business.industry, business.phoneNumber).filter { it.isNotBlank() }.joinToString(" • "),
          fontSize = 11.5.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
    }
  }
}
