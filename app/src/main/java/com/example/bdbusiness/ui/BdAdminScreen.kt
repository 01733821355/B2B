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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdBusiness
import com.example.bdbusiness.data.BdDataSource
import com.example.bdbusiness.data.BdOffer
import com.example.bdbusiness.i18n.BdStrings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun BdAdminScreen(vm: BdBusinessViewModel, s: BdStrings) {
  val businesses by vm.businesses.collectAsState()
  val offers by vm.offers.collectAsState()
  val reports by vm.userReports.collectAsState()
  val sources by vm.sources.collectAsState()
  val logs by vm.adminLogs.collectAsState()
  val duplicates by vm.duplicateOfferGroups.collectAsState()

  var tab by remember { mutableIntStateOf(0) }
  var showAddBiz by remember { mutableStateOf(false) }
  var showAddOffer by remember { mutableStateOf(false) }
  var showAddSource by remember { mutableStateOf(false) }

  Column(modifier = Modifier.fillMaxSize()) {
    ScrollableTabRow(selectedTabIndex = tab) {
      Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Businesses (${businesses.size})") })
      Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Offers (${offers.size})") })
      Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Reports (${reports.size})") })
      Tab(selected = tab == 3, onClick = { tab = 3 }, text = { Text("Sources (${sources.size})") })
      Tab(selected = tab == 4, onClick = { tab = 4 }, text = { Text("Duplicates (${duplicates.size})") })
      Tab(selected = tab == 5, onClick = { tab = 5 }, text = { Text("Audit Logs (${logs.size})") })
    }

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
      when (tab) {
        0 -> {
          item {
            Button(onClick = { showAddBiz = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.Add, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Add Verified Business")
            }
          }
          items(businesses, key = { it.id }) { biz ->
            Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
              Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(biz.companyName, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                  Text("${biz.businessCategory} • ${biz.district} • ${biz.verificationStatus}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { vm.deleteBusiness(biz) }) {
                  Icon(Icons.Default.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.error)
                }
              }
            }
          }
        }

        1 -> {
          item {
            Button(onClick = { showAddOffer = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.Add, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Add Offer")
            }
          }
          items(offers, key = { it.id }) { off ->
            Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(off.title, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Text("${off.merchantName} • ${off.offerStatus} • ${off.verificationStatus}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                  OutlinedButton(onClick = { vm.updateOfferStatus(off, "ACTIVE", "VERIFIED") }) {
                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Verify", fontSize = 11.sp)
                  }
                  OutlinedButton(onClick = { vm.updateOfferStatus(off, "EXPIRED", off.verificationStatus) }) {
                    Text("Expire", fontSize = 11.sp)
                  }
                  OutlinedButton(onClick = { vm.deleteOffer(off) }) {
                    Text("Delete", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                  }
                }
              }
            }
          }
        }

        2 -> {
          items(reports, key = { it.id }) { rep ->
            Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${rep.targetTitle} (${rep.status})", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("${rep.targetType} • ${rep.reason} • ${rep.userEmail}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (rep.details.isNotBlank()) Text(rep.details, fontSize = 11.5.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedButton(onClick = { vm.reviewReport(rep, "RESOLVED", "Verified and updated by admin.") }) {
                    Text("Resolve", fontSize = 11.sp)
                  }
                  OutlinedButton(onClick = { vm.reviewReport(rep, "DISMISSED", "No issue found.") }) {
                    Text("Dismiss", fontSize = 11.sp)
                  }
                }
              }
            }
          }
        }

        3 -> {
          item {
            Button(onClick = { showAddSource = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
              Icon(Icons.Default.Add, contentDescription = null)
              Spacer(modifier = Modifier.width(6.dp))
              Text("Add Authorized Data Source")
            }
          }
          items(sources, key = { it.id }) { src ->
            Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
              Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(src.name, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                Text("${src.sourceType} • Status: ${src.lastStatus} • Collected: ${src.itemsCollected}", fontSize = 11.sp)
                if (src.lastRunAt.isNotBlank()) Text("Last run: ${src.lastRunAt}", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (src.lastError.isNotBlank()) Text("Error: ${src.lastError}", fontSize = 10.5.sp, color = MaterialTheme.colorScheme.error)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                  OutlinedButton(onClick = { vm.syncSourceNow(src) }) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync JSON", fontSize = 11.sp)
                  }
                  OutlinedButton(onClick = { vm.deleteDataSource(src) }) {
                    Text("Delete", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
                  }
                }
              }
            }
          }
        }

        4 -> {
          if (duplicates.isEmpty()) {
            item { Text("No duplicate offers detected.", fontSize = 13.sp, color = Color.Gray) }
          } else {
            items(duplicates) { group ->
              Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, Color(0xFFD97706))) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text("Duplicate Group (${group.size} items)", fontWeight = FontWeight.Bold, color = Color(0xFFD97706))
                  group.forEach { g ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                      Text("${g.title} • ${g.merchantName}", fontSize = 12.sp, modifier = Modifier.weight(1f))
                      TextButton(onClick = { vm.deleteOffer(g) }) { Text("Remove", fontSize = 11.sp, color = MaterialTheme.colorScheme.error) }
                    }
                  }
                }
              }
            }
          }
        }

        5 -> {
          items(logs, key = { it.id }) { log ->
            Card(shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text("${log.action} (${log.targetType})", fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                Text(log.summary, fontSize = 12.sp)
                Text(log.adminEmail, fontSize = 10.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }
      }
    }
  }

  if (showAddBiz) {
    BdAddBusinessDialog(
      onDismiss = { showAddBiz = false },
      onSave = { biz ->
        vm.saveBusiness(biz) { showAddBiz = false }
      }
    )
  }
  if (showAddOffer) {
    BdAddOfferDialog(
      onDismiss = { showAddOffer = false },
      onSave = { off ->
        vm.saveOffer(off) { showAddOffer = false }
      }
    )
  }
  if (showAddSource) {
    BdAddSourceDialog(
      onDismiss = { showAddSource = false },
      onSave = { src ->
        vm.saveDataSource(src) { showAddSource = false }
      }
    )
  }
}

@Composable
private fun BdAddBusinessDialog(onDismiss: () -> Unit, onSave: (BdBusiness) -> Unit) {
  var name by remember { mutableStateOf("") }
  var category by remember { mutableStateOf("Corporate") }
  var industry by remember { mutableStateOf("") }
  var division by remember { mutableStateOf("Dhaka") }
  var district by remember { mutableStateOf("Dhaka") }
  var upazila by remember { mutableStateOf("") }
  var area by remember { mutableStateOf("") }
  var address by remember { mutableStateOf("") }
  var phone by remember { mutableStateOf("") }
  var website by remember { mutableStateOf("") }
  var lat by remember { mutableStateOf("23.8103") }
  var lng by remember { mutableStateOf("90.4125") }
  val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Add Business") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Company Name *") }, singleLine = true)
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category (Dealer/Distributor/Corporate...)") }, singleLine = true)
        OutlinedTextField(value = industry, onValueChange = { industry = it }, label = { Text("Industry") }, singleLine = true)
        OutlinedTextField(value = division, onValueChange = { division = it }, label = { Text("Division") }, singleLine = true)
        OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text("District") }, singleLine = true)
        OutlinedTextField(value = upazila, onValueChange = { upazila = it }, label = { Text("Upazila") }, singleLine = true)
        OutlinedTextField(value = area, onValueChange = { area = it }, label = { Text("Area") }, singleLine = true)
        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Full Address") })
        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, singleLine = true)
        OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website URL") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedTextField(value = lat, onValueChange = { lat = it }, label = { Text("Lat") }, modifier = Modifier.weight(1f), singleLine = true)
          OutlinedTextField(value = lng, onValueChange = { lng = it }, label = { Text("Lng") }, modifier = Modifier.weight(1f), singleLine = true)
        }
      }
    },
    confirmButton = {
      Button(
        enabled = name.isNotBlank(),
        onClick = {
          onSave(
            BdBusiness(
              companyName = name,
              businessCategory = category,
              industry = industry,
              division = division,
              district = district,
              upazila = upazila,
              area = area,
              fullAddress = address,
              phoneNumber = phone,
              website = website,
              latitude = lat.toDoubleOrNull() ?: 23.8103,
              longitude = lng.toDoubleOrNull() ?: 90.4125,
              verificationStatus = "VERIFIED",
              lastVerifiedDate = today
            )
          )
        }
      ) { Text("Save") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
  )
}

@Composable
private fun BdAddOfferDialog(onDismiss: () -> Unit, onSave: (BdOffer) -> Unit) {
  var title by remember { mutableStateOf("") }
  var merchant by remember { mutableStateOf("") }
  var bank by remember { mutableStateOf("") }
  var offerType by remember { mutableStateOf("Cashback") }
  var category by remember { mutableStateOf("Bank") }
  var discount by remember { mutableStateOf("") }
  var promo by remember { mutableStateOf("") }
  var district by remember { mutableStateOf("Dhaka") }
  var validUntil by remember { mutableStateOf("") }
  var sourceLink by remember { mutableStateOf("") }
  val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Add Offer") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Offer Title *") }, singleLine = true)
        OutlinedTextField(value = merchant, onValueChange = { merchant = it }, label = { Text("Merchant / Brand *") }, singleLine = true)
        OutlinedTextField(value = bank, onValueChange = { bank = it }, label = { Text("Bank Name (optional)") }, singleLine = true)
        OutlinedTextField(value = offerType, onValueChange = { offerType = it }, label = { Text("Offer Type") }, singleLine = true)
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
        OutlinedTextField(value = discount, onValueChange = { discount = it }, label = { Text("Discount Text") }, singleLine = true)
        OutlinedTextField(value = promo, onValueChange = { promo = it }, label = { Text("Promo Code") }, singleLine = true)
        OutlinedTextField(value = district, onValueChange = { district = it }, label = { Text("District") }, singleLine = true)
        OutlinedTextField(value = validUntil, onValueChange = { validUntil = it }, label = { Text("Valid Until (YYYY-MM-DD)") }, singleLine = true)
        OutlinedTextField(value = sourceLink, onValueChange = { sourceLink = it }, label = { Text("Official Source URL") }, singleLine = true)
      }
    },
    confirmButton = {
      Button(
        enabled = title.isNotBlank() && merchant.isNotBlank(),
        onClick = {
          onSave(
            BdOffer(
              title = title,
              merchantName = merchant,
              bankName = bank,
              offerType = offerType,
              category = category,
              discountText = discount,
              promoCode = promo,
              district = district,
              validUntil = validUntil,
              sourceLink = sourceLink,
              sourceName = "Admin Verified Entry",
              verificationStatus = "VERIFIED",
              offerStatus = "ACTIVE",
              lastVerifiedDate = today
            )
          )
        }
      ) { Text("Save") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
  )
}

@Composable
private fun BdAddSourceDialog(onDismiss: () -> Unit, onSave: (BdDataSource) -> Unit) {
  var name by remember { mutableStateOf("") }
  var url by remember { mutableStateOf("https://") }
  var category by remember { mutableStateOf("Bank") }
  var type by remember { mutableStateOf("PUBLIC_JSON") }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Add Authorized Source") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Source Name *") }, singleLine = true)
        OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("HTTPS Feed / API URL *") }, singleLine = true)
        OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
        OutlinedTextField(value = type, onValueChange = { type = it }, label = { Text("Type (PUBLIC_JSON/OFFICIAL_API/RSS_FEED/MANUAL)") }, singleLine = true)
      }
    },
    confirmButton = {
      Button(
        enabled = name.isNotBlank() && url.startsWith("https://"),
        onClick = {
          onSave(
            BdDataSource(
              name = name,
              url = url,
              category = category,
              sourceType = type,
              enabledState = "ENABLED",
              lastStatus = "NEVER"
            )
          )
        }
      ) { Text("Save") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
  )
}
