package com.example.phonebook

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContactPhone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.UserEntity
import com.example.ui.common.interactiveBounce
import com.example.ui.viewmodel.AppViewModel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneBookScreen(
  viewModel: AppViewModel,
  currentUser: UserEntity,
  onNavigateBack: () -> Unit
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  val isMentor = currentUser.role.equals("MENTOR", ignoreCase = true)
  val phoneBook by viewModel.phoneBookData.collectAsState()
  val isSyncing by viewModel.isPhoneBookBusy.collectAsState()

  var query by remember { mutableStateOf("") }
  var selectedSheetIdx by remember { mutableIntStateOf(0) }
  var selectedRowItem by remember { mutableStateOf<PhoneBookRowItem?>(null) }
  var confirmClear by remember { mutableStateOf(false) }

  // Auto-check Google Drive once on screen open so every user always sees the latest sheet
  LaunchedEffect(Unit) {
    viewModel.syncPhoneBookFromDrive(silentIfEmpty = true)
  }

  LaunchedEffect(phoneBook.sheets.size) {
    if (selectedSheetIdx >= phoneBook.sheets.size) selectedSheetIdx = 0
  }

  BackHandler { onNavigateBack() }

  val excelPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument()
  ) { uri: Uri? ->
    if (uri != null && isMentor) {
      val fileName = resolveFileName(context, uri)
      viewModel.uploadPhoneBookExcel(context, uri, fileName) { _, msg ->
        scope.launch { snackbarHostState.showSnackbar(msg) }
      }
    }
  }

  val openPicker: () -> Unit = {
    excelPickerLauncher.launch(
      arrayOf(
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-excel",
        "text/csv",
        "text/comma-separated-values",
        "text/plain",
        "*/*"
      )
    )
  }

  val copyText: (String, String) -> Unit = { label, value ->
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, value))
    scope.launch { snackbarHostState.showSnackbar("Copied $label") }
  }

  val dialNumber: (String) -> Unit = { raw ->
    val cleaned = raw.filter { it.isDigit() || it == '+' }
    if (cleaned.isNotBlank()) {
      runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$cleaned"))) }
    }
  }

  val activeSheet = phoneBook.sheets.getOrNull(selectedSheetIdx)
  val filteredRows = remember(activeSheet, query) {
    val sheet = activeSheet ?: return@remember emptyList()
    val q = query.trim()
    sheet.rows.mapIndexedNotNull { idx, row ->
      if (q.isBlank() || row.any { it.contains(q, ignoreCase = true) }) {
        PhoneBookRowItem(
          sheetName = sheet.sheetName,
          rowNumber = idx + 1,
          headers = sheet.headers,
          cells = row
        )
      } else null
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = "Phone Book",
              fontSize = 17.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1
            )
            Text(
              text = if (phoneBook.isEmpty) "Universal Directory • Google Drive"
              else "${phoneBook.totalRows} contact(s) • ${if (phoneBook.driveUrl.isNotBlank()) "Drive Synced" else "Local"}",
              fontSize = 10.5.sp,
              color = Color.White.copy(alpha = 0.85f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        },
        navigationIcon = {
          IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("phone_book_back_btn")) {
            Icon(Icons.Default.ArrowBack, contentDescription = "Back")
          }
        },
        actions = {
          IconButton(
            onClick = {
              viewModel.syncPhoneBookFromDrive(silentIfEmpty = false) { _, msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
              }
            },
            enabled = !isSyncing,
            modifier = Modifier.testTag("phone_book_sync_btn")
          ) {
            if (isSyncing) {
              CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp)
              )
            } else {
              Icon(Icons.Default.CloudSync, contentDescription = "Sync from Google Drive")
            }
          }
          if (isMentor) {
            IconButton(
              onClick = openPicker,
              enabled = !isSyncing,
              modifier = Modifier.testTag("phone_book_upload_icon_btn")
            ) {
              Icon(Icons.Default.UploadFile, contentDescription = "Upload Excel Sheet")
            }
            if (!phoneBook.isEmpty) {
              IconButton(
                onClick = { confirmClear = true },
                enabled = !isSyncing,
                modifier = Modifier.testTag("phone_book_clear_btn")
              ) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Clear Sheet")
              }
            }
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = Color(0xFF0C4A6E),
          titleContentColor = Color.White,
          navigationIconContentColor = Color.White,
          actionIconContentColor = Color.White
        )
      )
    }
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .background(MaterialTheme.colorScheme.background)
        .testTag("phone_book_screen"),
      contentPadding = PaddingValues(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
      // Mentor-only Upload Banner OR Read-Only Cloud Status Banner
      item {
        if (isMentor) {
          MentorUploadCard(
            phoneBook = phoneBook,
            isBusy = isSyncing,
            onUploadClick = openPicker,
            onOpenDrive = {
              runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(phoneBook.driveUrl))) }
            }
          )
        } else if (!phoneBook.isEmpty) {
          ReadOnlyCloudBanner(
            phoneBook = phoneBook,
            onOpenDrive = {
              runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(phoneBook.driveUrl))) }
            }
          )
        }
      }

      // Empty State — ZERO Demo Data
      if (phoneBook.isEmpty) {
        item {
          PhoneBookEmptyState(
            isMentor = isMentor,
            isBusy = isSyncing,
            onUploadClick = openPicker,
            onSyncClick = {
              viewModel.syncPhoneBookFromDrive(silentIfEmpty = false) { _, msg ->
                scope.launch { snackbarHostState.showSnackbar(msg) }
              }
            }
          )
        }
      } else {
        // Real-time Search across ALL columns
        item {
          OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search name, number, ID, position, address, IP...", fontSize = 13.sp) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
              if (query.isNotBlank()) {
                IconButton(onClick = { query = "" }) {
                  Icon(Icons.Default.Clear, contentDescription = "Clear search")
                }
              }
            },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
              .fillMaxWidth()
              .testTag("phone_book_search_input")
          )
        }

        // Multi-sheet tabs (only if Excel contains > 1 sheet)
        if (phoneBook.sheets.size > 1) {
          item {
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
              phoneBook.sheets.forEachIndexed { idx, sheet ->
                FilterChip(
                  selected = selectedSheetIdx == idx,
                  onClick = { selectedSheetIdx = idx },
                  label = { Text("${sheet.sheetName} (${sheet.rows.size})", fontSize = 12.sp) }
                )
              }
            }
          }
        }

        // Exact Sheet Column Headers Legend (1. SL, 2. Name, 3. ID, ...)
        activeSheet?.let { sheet ->
          item {
            ColumnHeadersLegendCard(
              sheetName = sheet.sheetName,
              headers = sheet.headers,
              showingCount = filteredRows.size,
              totalCount = sheet.rows.size
            )
          }
        }

        if (filteredRows.isEmpty()) {
          item {
            Card(
              shape = RoundedCornerShape(16.dp),
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth()
            ) {
              Column(
                modifier = Modifier.padding(24.dp).fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
              ) {
                Icon(
                  Icons.Default.Search,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                  text = "No contacts matched \"$query\"",
                  fontWeight = FontWeight.SemiBold,
                  fontSize = 13.5.sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                TextButton(onClick = { query = "" }, modifier = Modifier.height(48.dp)) {
                  Text("Clear Search")
                }
              }
            }
          }
        } else {
          itemsIndexed(
            items = filteredRows,
            key = { idx, item -> "${item.sheetName}_${item.rowNumber}_$idx" }
          ) { _, item ->
            PhoneBookContactCard(
              item = item,
              onClick = { selectedRowItem = item },
              onCall = dialNumber,
              onCopy = copyText
            )
          }
        }
      }
    }
  }

  selectedRowItem?.let { rowItem ->
    PhoneBookDetailDialog(
      item = rowItem,
      onDismiss = { selectedRowItem = null },
      onCall = dialNumber,
      onCopy = copyText
    )
  }

  if (confirmClear && isMentor) {
    AlertDialog(
      onDismissRequest = { confirmClear = false },
      title = { Text("Clear Phone Book Sheet?") },
      text = {
        Text("This removes the uploaded sheet from the Phone Book directory for all users until a new Excel file is uploaded.")
      },
      confirmButton = {
        Button(
          onClick = {
            confirmClear = false
            viewModel.clearPhoneBookSheet { _, msg ->
              scope.launch { snackbarHostState.showSnackbar(msg) }
            }
          },
          colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
        ) { Text("Clear") }
      },
      dismissButton = {
        TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
      }
    )
  }
}

@Composable
private fun MentorUploadCard(
  phoneBook: PhoneBookData,
  isBusy: Boolean,
  onUploadClick: () -> Unit,
  onOpenDrive: () -> Unit
) {
  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, Color(0xFF0284C7).copy(alpha = 0.45f)),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = Color(0xFF0284C7).copy(alpha = 0.14f)
        ) {
          Text(
            text = "MENTOR ONLY",
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF0284C7),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = "Universal Excel Upload",
          fontWeight = FontWeight.Bold,
          fontSize = 13.5.sp
        )
      }
      if (!phoneBook.isEmpty) {
        val dateText = formatTimestamp(phoneBook.uploadedAt)
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = if (phoneBook.driveUrl.isNotBlank()) Icons.Default.CloudDone else Icons.Default.CloudOff,
            contentDescription = null,
            tint = if (phoneBook.driveUrl.isNotBlank()) Color(0xFF059669) else Color(0xFFD97706),
            modifier = Modifier.size(16.dp)
          )
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = "${phoneBook.fileName} • $dateText",
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
          )
        }
      }
      Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
          onClick = onUploadClick,
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1)),
          modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .testTag("btn_mentor_upload_phone_book")
        ) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(
            text = if (phoneBook.isEmpty) "Upload Excel Sheet" else "Replace Excel Sheet",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold
          )
        }
        if (phoneBook.driveUrl.isNotBlank()) {
          OutlinedButton(
            onClick = onOpenDrive,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.height(48.dp)
          ) {
            Icon(Icons.Default.OpenInNew, contentDescription = "Open in Drive", modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(4.dp))
            Text("Drive", fontSize = 12.sp)
          }
        }
      }
    }
  }
}

@Composable
private fun ReadOnlyCloudBanner(
  phoneBook: PhoneBookData,
  onOpenDrive: () -> Unit
) {
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth()
  ) {
    Row(
      modifier = Modifier.padding(12.dp).fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically
    ) {
      Icon(
        Icons.Default.CloudDone,
        contentDescription = null,
        tint = Color(0xFF059669),
        modifier = Modifier.size(20.dp)
      )
      Spacer(modifier = Modifier.width(8.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = phoneBook.fileName.ifBlank { "Phone Book Sheet" },
          fontSize = 12.5.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis
        )
        Text(
          text = "By ${phoneBook.uploadedBy.ifBlank { "Mentor" }} • ${formatTimestamp(phoneBook.uploadedAt)}",
          fontSize = 10.5.sp,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
      }
      if (phoneBook.driveUrl.isNotBlank()) {
        TextButton(onClick = onOpenDrive, modifier = Modifier.height(48.dp)) {
          Text("Drive", fontSize = 12.sp)
        }
      }
    }
  }
}

@Composable
private fun ColumnHeadersLegendCard(
  sheetName: String,
  headers: List<String>,
  showingCount: Int,
  totalCount: Int
) {
  Card(
    shape = RoundedCornerShape(14.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.TableChart, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
          Spacer(modifier = Modifier.width(6.dp))
          Text("Sheet Columns ($sheetName)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Text(
          text = "$showingCount / $totalCount",
          fontSize = 11.5.sp,
          fontWeight = FontWeight.ExtraBold,
          color = MaterialTheme.colorScheme.primary
        )
      }
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
      ) {
        headers.forEachIndexed { idx, header ->
          Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
          ) {
            Text(
              text = "${idx + 1}. $header",
              fontSize = 11.sp,
              fontWeight = FontWeight.SemiBold,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PhoneBookContactCard(
  item: PhoneBookRowItem,
  onClick: () -> Unit,
  onCall: (String) -> Unit,
  onCopy: (String, String) -> Unit
) {
  val nameIdx = remember(item.headers) {
    item.headers.indexOfFirst { h ->
      val l = h.lowercase()
      l.contains("name") || l.contains("person") || l.contains("employee") || l.contains("staff") || h.contains("নাম")
    }.takeIf { it >= 0 } ?: item.headers.indexOfFirst { h ->
      val l = h.lowercase()
      !l.equals("sl", true) && !l.contains("serial") && !l.equals("no", true) && !l.equals("no.", true)
    }.coerceAtLeast(0)
  }

  val slIdx = remember(item.headers) {
    item.headers.indexOfFirst { h ->
      val l = h.lowercase().trim()
      l == "sl" || l == "sl." || l.contains("serial") || l == "sr" || l == "#"
    }
  }

  val phonePair = remember(item.headers, item.cells) {
    findPhoneEntry(item.headers, item.cells)
  }
  val ipPair = remember(item.headers, item.cells) {
    findIpEntry(item.headers, item.cells)
  }

  val primaryTitle = item.cells.getOrNull(nameIdx)?.takeIf { it.isNotBlank() } ?: "Row #${item.rowNumber}"
  val badgeLabel = if (slIdx >= 0 && !item.cells.getOrNull(slIdx).isNullOrBlank()) {
    "SL ${item.cells[slIdx]}"
  } else {
    "#${item.rowNumber}"
  }

  Card(
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp),
    modifier = Modifier
      .fillMaxWidth()
      .interactiveBounce(pressedScale = 0.985f, onClick = onClick)
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = Color(0xFF0369A1).copy(alpha = 0.14f)
        ) {
          Text(
            text = badgeLabel,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Color(0xFF0369A1),
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
          )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
          text = primaryTitle,
          fontSize = 15.sp,
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f)
        )
      }

      // Show ALL columns dynamically with exact numbered column headers
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item.headers.forEachIndexed { idx, header ->
          val value = item.cells.getOrNull(idx).orEmpty()
          if (value.isNotBlank()) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
              Text(
                text = "${idx + 1}. $header:",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(126.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = value,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
              )
            }
          }
        }
      }

      // Quick Actions: Call, Copy Number, Copy IP
      if (phonePair != null || ipPair != null) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          modifier = Modifier.fillMaxWidth()
        ) {
          if (phonePair != null) {
            Button(
              onClick = { onCall(phonePair.second) },
              shape = RoundedCornerShape(10.dp),
              colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.Call, contentDescription = "Call", modifier = Modifier.size(16.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text("Call", fontSize = 12.sp, maxLines = 1)
            }
            OutlinedButton(
              onClick = { onCopy(phonePair.first, phonePair.second) },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.ContentCopy, contentDescription = "Copy Phone", modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text("Copy #", fontSize = 12.sp, maxLines = 1)
            }
          }
          if (ipPair != null) {
            OutlinedButton(
              onClick = { onCopy(ipPair.first, ipPair.second) },
              shape = RoundedCornerShape(10.dp),
              contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
              modifier = Modifier.weight(1f).height(48.dp)
            ) {
              Icon(Icons.Default.ContentCopy, contentDescription = "Copy IP", modifier = Modifier.size(15.dp))
              Spacer(modifier = Modifier.width(5.dp))
              Text("Copy IP", fontSize = 12.sp, maxLines = 1)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PhoneBookEmptyState(
  isMentor: Boolean,
  isBusy: Boolean,
  onUploadClick: () -> Unit,
  onSyncClick: () -> Unit
) {
  Card(
    shape = RoundedCornerShape(20.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth()
  ) {
    Column(
      modifier = Modifier.padding(28.dp).fillMaxWidth(),
      horizontalAlignment = Alignment.CenterHorizontally
    ) {
      Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF0369A1).copy(alpha = 0.12f),
        modifier = Modifier.size(64.dp)
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            Icons.Default.ContactPhone,
            contentDescription = null,
            tint = Color(0xFF0369A1),
            modifier = Modifier.size(34.dp)
          )
        }
      }
      Spacer(modifier = Modifier.height(14.dp))
      Text(
        text = "No Phone Book Sheet Uploaded Yet",
        fontSize = 16.sp,
        fontWeight = FontWeight.ExtraBold
      )
      Spacer(modifier = Modifier.height(6.dp))
      Text(
        text = if (isMentor) {
          "Upload your Excel (.xlsx / .xls / .csv) sheet. Every column header (SL, Name, ID, Number, Position, Address, IP Number, etc.) will appear automatically and sync to Google Drive for all users."
        } else {
          "Only a Mentor can upload the Phone Book Excel sheet. Once uploaded to Google Drive, all contacts will show here for everyone."
        },
        fontSize = 12.5.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        lineHeight = 18.sp
      )
      Spacer(modifier = Modifier.height(16.dp))
      if (isMentor) {
        Button(
          onClick = onUploadClick,
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0369A1)),
          modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
          Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Upload Excel Sheet to Drive", fontWeight = FontWeight.Bold)
        }
      } else {
        OutlinedButton(
          onClick = onSyncClick,
          enabled = !isBusy,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
          Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text("Check Google Drive")
        }
      }
    }
  }
}

@Composable
private fun PhoneBookDetailDialog(
  item: PhoneBookRowItem,
  onDismiss: () -> Unit,
  onCall: (String) -> Unit,
  onCopy: (String, String) -> Unit
) {
  val fullText = remember(item) {
    item.headers.mapIndexedNotNull { idx, h ->
      val v = item.cells.getOrNull(idx).orEmpty()
      if (v.isNotBlank()) "${idx + 1}. $h: $v" else null
    }.joinToString("\n")
  }
  val phonePair = remember(item) { findPhoneEntry(item.headers, item.cells) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Contact Details (${item.sheetName})", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
      ) {
        item.headers.forEachIndexed { idx, header ->
          val value = item.cells.getOrNull(idx).orEmpty()
          if (value.isNotBlank()) {
            Column {
              Text(
                text = "${idx + 1}. $header",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
              )
              Text(text = value, fontSize = 13.5.sp, color = MaterialTheme.colorScheme.onSurface)
            }
          }
        }
      }
    },
    confirmButton = {
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (phonePair != null) {
          Button(
            onClick = { onCall(phonePair.second) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
          ) { Text("Call") }
        }
        OutlinedButton(onClick = { onCopy("Contact", fullText) }) {
          Text("Copy All")
        }
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("Close") }
    }
  )
}

private fun findPhoneEntry(headers: List<String>, cells: List<String>): Pair<String, String>? {
  headers.forEachIndexed { idx, h ->
    val l = h.lowercase()
    val v = cells.getOrNull(idx)?.trim().orEmpty()
    if (v.isBlank()) return@forEachIndexed
    val headerMatches = l.contains("phone") || l.contains("mobile") || l.contains("number") ||
      l.contains("contact") || l.contains("cell") || l.contains("tel") || h.contains("নাম্বার") || h.contains("ফোন")
    if (headerMatches && !l.contains("ip") && v.count { it.isDigit() } >= 6) {
      return h to v
    }
  }
  headers.forEachIndexed { idx, h ->
    val v = cells.getOrNull(idx)?.trim().orEmpty()
    if (!h.lowercase().contains("ip") && v.matches(Regex("^\\+?\\d[\\d\\s\\-]{6,16}$"))) {
      return h to v
    }
  }
  return null
}

private fun findIpEntry(headers: List<String>, cells: List<String>): Pair<String, String>? {
  headers.forEachIndexed { idx, h ->
    val l = h.lowercase()
    val v = cells.getOrNull(idx)?.trim().orEmpty()
    if (v.isNotBlank() && (l.contains("ip") || l.contains("আইপি") || v.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")))) {
      return h to v
    }
  }
  return null
}

private fun resolveFileName(context: Context, uri: Uri): String {
  context.contentResolver.query(uri, null, null, null, null)?.use { c ->
    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
    if (idx >= 0 && c.moveToFirst()) {
      val name = c.getString(idx)
      if (!name.isNullOrBlank()) return name
    }
  }
  return "phone_book_${System.currentTimeMillis()}.xlsx"
}

private fun formatTimestamp(ms: Long): String {
  if (ms <= 0L) return "Unknown date"
  return SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date(ms))
}
