package com.example.bdbusiness.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.data.BdRepository
import com.example.bdbusiness.data.BdTab
import com.example.bdbusiness.data.BdUiDetail
import com.example.bdbusiness.i18n.bdStringsFor
import kotlinx.coroutines.flow.collectLatest

/**
 * Direct entry point for BD Business & Offers.
 * Uses the existing RM Suite logged-in session — no Google Sign-In screen or prompt.
 */
@Composable
fun BdBusinessEntryScreen(
  rmCode: String = "RM",
  displayName: String = "",
  isModuleAdmin: Boolean = false,
  onBackToHome: () -> Unit
) {
  val context = LocalContext.current
  val appContext = context.applicationContext
  val safeCode = rmCode.ifBlank { "default_user" }
  val label = if (displayName.isNotBlank()) "$displayName ($safeCode)" else safeCode

  key(safeCode) {
    val vm: BdBusinessViewModel = viewModel(
      key = "bd_local_vm_$safeCode",
      factory = viewModelFactory {
        initializer {
          BdBusinessViewModel(
            userCode = safeCode,
            userDisplayLabel = label,
            isModuleAdmin = isModuleAdmin,
            repository = BdRepository(appContext)
          )
        }
      }
    )

    BdModuleShell(
      vm = vm,
      userLabel = label,
      onBackToHome = onBackToHome
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BdModuleShell(
  vm: BdBusinessViewModel,
  userLabel: String,
  onBackToHome: () -> Unit
) {
  val context = LocalContext.current
  val lang by vm.language.collectAsState()
  val s = remember(lang) { bdStringsFor(lang) }
  val activeTab by vm.activeTab.collectAsState()
  val detail by vm.detail.collectAsState()
  val isAdmin by vm.isAdmin.collectAsState()
  val stats by vm.dashboardStats.collectAsState()
  val snackbarHostState = remember { SnackbarHostState() }
  var showPrivacy by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    vm.toast.collectLatest { msg ->
      snackbarHostState.showSnackbar(msg)
    }
  }

  BackHandler {
    when {
      detail !is BdUiDetail.None -> vm.closeDetail()
      activeTab != BdTab.DASHBOARD -> vm.selectTab(BdTab.DASHBOARD)
      else -> onBackToHome()
    }
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        title = {
          Column {
            Text(
              text = s.moduleTitle,
              fontSize = 16.sp,
              fontWeight = FontWeight.ExtraBold,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
            Text(
              text = if (isAdmin) "Admin • $userLabel" else userLabel,
              fontSize = 10.sp,
              color = Color.White.copy(alpha = 0.8f),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis
            )
          }
        },
        navigationIcon = {
          IconButton(
            onClick = {
              when {
                detail !is BdUiDetail.None -> vm.closeDetail()
                activeTab != BdTab.DASHBOARD -> vm.selectTab(BdTab.DASHBOARD)
                else -> onBackToHome()
              }
            },
            modifier = Modifier.testTag("bd_top_back_btn")
          ) {
            Icon(Icons.Default.ArrowBack, contentDescription = s.backToHome)
          }
        },
        actions = {
          Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color.White.copy(alpha = 0.16f),
            modifier = Modifier
              .padding(end = 2.dp)
              .testTag("bd_lang_toggle_btn")
          ) {
            IconButton(onClick = { vm.toggleLanguage() }) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Translate, contentDescription = "Switch Language", tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(2.dp))
                Text(
                  text = if (lang == BdLanguage.EN) "BN" else "EN",
                  color = Color.White,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.ExtraBold
                )
              }
            }
          }
          IconButton(onClick = { showPrivacy = true }, modifier = Modifier.testTag("bd_privacy_btn")) {
            Icon(Icons.Default.PrivacyTip, contentDescription = s.privacyPolicy, tint = Color.White)
          }
        },
        colors = TopAppBarDefaults.topAppBarColors(
          containerColor = Color(0xFF064E3B),
          titleContentColor = Color.White,
          navigationIconContentColor = Color.White,
          actionIconContentColor = Color.White
        )
      )
    },
    bottomBar = {
      if (detail is BdUiDetail.None) {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
          NavigationBarItem(
            selected = activeTab == BdTab.DASHBOARD,
            onClick = { vm.selectTab(BdTab.DASHBOARD) },
            icon = { Icon(Icons.Default.Dashboard, contentDescription = s.dashboard) },
            label = { Text(if (lang == BdLanguage.EN) "Home" else "হোম", maxLines = 1, fontSize = 11.sp) }
          )
          NavigationBarItem(
            selected = activeTab == BdTab.BUSINESSES,
            onClick = { vm.selectTab(BdTab.BUSINESSES) },
            icon = { Icon(Icons.Default.Business, contentDescription = s.businessFinder) },
            label = { Text(if (lang == BdLanguage.EN) "Biz" else "ব্যবসা", maxLines = 1, fontSize = 11.sp) }
          )
          NavigationBarItem(
            selected = activeTab == BdTab.OFFERS,
            onClick = { vm.selectTab(BdTab.OFFERS) },
            icon = { Icon(Icons.Default.LocalOffer, contentDescription = s.offersFinder) },
            label = { Text(if (lang == BdLanguage.EN) "Offers" else "অফার", maxLines = 1, fontSize = 11.sp) }
          )
          NavigationBarItem(
            selected = activeTab == BdTab.MAP,
            onClick = { vm.selectTab(BdTab.MAP) },
            icon = { Icon(Icons.Default.Map, contentDescription = s.mapExplorer) },
            label = { Text(if (lang == BdLanguage.EN) "Map" else "ম্যাপ", maxLines = 1, fontSize = 11.sp) }
          )
          NavigationBarItem(
            selected = activeTab == BdTab.SAVED,
            onClick = { vm.selectTab(BdTab.SAVED) },
            icon = { Icon(Icons.Default.Bookmark, contentDescription = s.savedItems) },
            label = { Text(if (lang == BdLanguage.EN) "Saved" else "সেভ", maxLines = 1, fontSize = 11.sp) }
          )
        }
      }
    }
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .background(MaterialTheme.colorScheme.background)
    ) {
      val shareText: (String) -> Unit = { txt ->
        val send = Intent(Intent.ACTION_SEND).apply {
          type = "text/plain"
          putExtra(Intent.EXTRA_TEXT, txt)
        }
        context.startActivity(Intent.createChooser(send, s.share))
      }

      when (val d = detail) {
        is BdUiDetail.BusinessDetail -> BdBusinessDetailScreen(
          businessId = d.businessId,
          vm = vm,
          s = s,
          onShare = shareText,
          onClose = { vm.closeDetail() }
        )
        is BdUiDetail.OfferDetail -> BdOfferDetailScreen(
          offerId = d.offerId,
          vm = vm,
          s = s,
          onShare = shareText,
          onClose = { vm.closeDetail() }
        )
        BdUiDetail.None -> {
          when (activeTab) {
            BdTab.DASHBOARD -> BdDashboardScreen(
              vm = vm,
              s = s,
              stats = stats,
              isAdmin = isAdmin,
              onBackToHome = onBackToHome
            )
            BdTab.BUSINESSES -> BdBusinessFinderScreen(vm = vm, s = s)
            BdTab.OFFERS -> BdOffersFinderScreen(vm = vm, s = s)
            BdTab.MAP -> BdMapExplorerScreen(vm = vm, s = s)
            BdTab.SAVED -> BdSavedScreen(vm = vm, s = s)
            BdTab.HISTORY -> BdHistoryScreen(vm = vm, s = s)
            BdTab.NOTIFICATIONS -> BdNotificationsScreen(vm = vm, s = s)
            BdTab.REPORTS -> BdMyReportsScreen(vm = vm, s = s)
            BdTab.ADMIN -> if (isAdmin) BdAdminScreen(vm = vm, s = s) else BdDashboardScreen(vm, s, stats, false, onBackToHome)
          }
        }
      }
    }
  }

  if (showPrivacy) {
    BdPrivacyPolicyDialog(onDismiss = { showPrivacy = false })
  }
}
