package com.example.bdbusiness.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.bdbusiness.data.BdAuthHelper
import com.example.bdbusiness.data.BdAuthOutcome
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.data.BdRepository
import com.example.bdbusiness.data.BdTab
import com.example.bdbusiness.data.BdUiDetail
import com.example.bdbusiness.i18n.bdStringsFor
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Isolated entry point for BD Business & Offers.
 * Gates Firestore access behind Google Sign-In (Credential Manager) while preserving
 * 100% of the host RM File Management Suite authentication & data.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BdBusinessEntryScreen(
  onBackToHome: () -> Unit
) {
  val context = LocalContext.current
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  var firebaseUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
  var isSigningIn by remember { mutableStateOf(false) }
  var authError by remember { mutableStateOf<String?>(null) }
  var showSha1Hint by remember { mutableStateOf(false) }
  var sha1Copied by remember { mutableStateOf(false) }
  var showPrivacyDialog by remember { mutableStateOf(false) }
  var autoSignInJob by remember { mutableStateOf<Job?>(null) }
  val installedSha1 = remember(context) { BdAuthHelper.getInstalledApkSha1(context) }

  DisposableEffect(Unit) {
    val listener = FirebaseAuth.AuthStateListener { auth ->
      firebaseUser = auth.currentUser
    }
    Firebase.auth.addAuthStateListener(listener)
    onDispose {
      autoSignInJob?.cancel()
      Firebase.auth.removeAuthStateListener(listener)
    }
  }

  // Attempt silent auto sign-in once if not signed in; tracked so interactive click cancels it cleanly
  LaunchedEffect(Unit) {
    if (Firebase.auth.currentUser == null) {
      autoSignInJob = launch {
        BdAuthHelper.attemptAutoSignIn(context)
      }
    }
  }

  val handleAuthOutcome: (BdAuthOutcome) -> Unit = { outcome ->
    when (outcome) {
      is BdAuthOutcome.Success -> {
        authError = null
        showSha1Hint = false
      }
      is BdAuthOutcome.Cancelled -> {
        authError = "Sign-in cancelled: ${outcome.diagnostic}"
        showSha1Hint = outcome.showSha1Hint
      }
      is BdAuthOutcome.Failure -> {
        authError = outcome.message
        showSha1Hint = outcome.showSha1Hint
      }
    }
  }

  val user = firebaseUser
  if (user == null) {
    BackHandler { onBackToHome() }
    Scaffold(
      topBar = {
        TopAppBar(
          title = { Text("BD Business & Offers", fontWeight = FontWeight.Bold, fontSize = 17.sp) },
          navigationIcon = {
            IconButton(
              onClick = onBackToHome,
              modifier = Modifier.testTag("bd_auth_back_home_btn")
            ) {
              Icon(Icons.Default.ArrowBack, contentDescription = "Back to Home")
            }
          },
          actions = {
            IconButton(onClick = { showPrivacyDialog = true }) {
              Icon(Icons.Default.PrivacyTip, contentDescription = "Privacy Policy")
            }
          },
          colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color(0xFF064E3B),
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White
          )
        )
      }
    ) { padding ->
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(padding)
          .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
      ) {
        Card(
          modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 460.dp)
            .padding(20.dp),
          shape = RoundedCornerShape(22.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
          Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
          ) {
            Surface(
              shape = CircleShape,
              color = Color(0xFF0F766E).copy(alpha = 0.14f),
              modifier = Modifier.size(68.dp)
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  Icons.Default.Storefront,
                  contentDescription = null,
                  tint = Color(0xFF0F766E),
                  modifier = Modifier.size(34.dp)
                )
              }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
              text = "BD Business & Offers",
              fontSize = 20.sp,
              fontWeight = FontWeight.ExtraBold,
              textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
              text = "Discover Businesses, Companies & Exclusive Offers Across Bangladesh.",
              fontSize = 12.5.sp,
              textAlign = TextAlign.Center,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(14.dp))
            Text(
              text = "Sign in with Google to access live cloud data, bookmarks, location search, and issue reporting. Your existing RM Suite session stays unchanged.",
              fontSize = 12.sp,
              textAlign = TextAlign.Center,
              color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (authError != null) {
              Spacer(modifier = Modifier.height(12.dp))
              Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth()
              ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                  Text(
                    text = authError.orEmpty(),
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onErrorContainer
                  )
                  if (showSha1Hint) {
                    Text(
                      text = "Tips: Ensure a Google account is signed in on this device. If you installed the APK from GitHub Releases, register this APK's SHA-1 in Firebase Console (com.example):",
                      fontSize = 10.5.sp,
                      color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                    )
                    Text(
                      text = installedSha1,
                      fontSize = 10.sp,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    TextButton(
                      onClick = {
                        clipboard.setText(AnnotatedString(installedSha1))
                        sha1Copied = true
                      },
                      modifier = Modifier.height(48.dp)
                    ) {
                      Icon(Icons.Default.ContentCopy, contentDescription = "Copy SHA-1", modifier = Modifier.size(14.dp))
                      Spacer(modifier = Modifier.width(6.dp))
                      Text(if (sha1Copied) "SHA-1 Copied!" else "Copy SHA-1", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                  }
                }
              }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Button(
              onClick = {
                if (!isSigningIn) {
                  autoSignInJob?.cancel()
                  isSigningIn = true
                  authError = null
                  sha1Copied = false
                  scope.launch {
                    handleAuthOutcome(BdAuthHelper.signInWithGoogleInteractive(context))
                    isSigningIn = false
                  }
                }
              },
              enabled = !isSigningIn,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("bd_google_signin_btn")
            ) {
              if (isSigningIn) {
                CircularProgressIndicator(
                  color = MaterialTheme.colorScheme.onPrimary,
                  strokeWidth = 2.dp,
                  modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text("Signing in...")
              } else {
                Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign in with Google", fontWeight = FontWeight.Bold)
              }
            }
            if (authError != null) {
              Spacer(modifier = Modifier.height(8.dp))
              OutlinedButton(
                onClick = {
                  if (!isSigningIn) {
                    autoSignInJob?.cancel()
                    isSigningIn = true
                    authError = null
                    scope.launch {
                      handleAuthOutcome(BdAuthHelper.signInWithGoogleIdPicker(context))
                      isSigningIn = false
                    }
                  }
                },
                enabled = !isSigningIn,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                  .fillMaxWidth()
                  .height(48.dp)
                  .testTag("bd_google_alt_signin_btn")
              ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Try Alternative Google Sign-In", fontSize = 12.5.sp)
              }
            }
            Spacer(modifier = Modifier.height(10.dp))
            OutlinedButton(
              onClick = onBackToHome,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
            ) {
              Text("Back to RM Suite Home")
            }
          }
        }
      }
    }

    if (showPrivacyDialog) {
      BdPrivacyPolicyDialog(onDismiss = { showPrivacyDialog = false })
    }
    return
  }

  // Strictly scope ViewModel & all Firestore streams to authenticated UID
  key(user.uid) {
    val appContext = context.applicationContext
    val vm: BdBusinessViewModel = viewModel(
      key = "bd_vm_${user.uid}",
      factory = viewModelFactory {
        initializer {
          BdBusinessViewModel(
            uid = user.uid,
            email = user.email,
            emailVerified = user.isEmailVerified,
            repository = BdRepository(appContext)
          )
        }
      }
    )

    BdModuleShell(
      vm = vm,
      userEmail = user.email.orEmpty(),
      onBackToHome = onBackToHome,
      onSignOut = {
        scope.launch {
          BdAuthHelper.signOut(context)
        }
      }
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BdModuleShell(
  vm: BdBusinessViewModel,
  userEmail: String,
  onBackToHome: () -> Unit,
  onSignOut: () -> Unit
) {
  val context = LocalContext.current
  val lang by vm.language.collectAsState()
  val s = remember(lang) { bdStringsFor(lang) }
  val activeTab by vm.activeTab.collectAsState()
  val detail by vm.detail.collectAsState()
  val isAdmin by vm.isAdmin.collectAsState()
  val stats by vm.dashboardStats.collectAsState()
  val loadError by vm.loadError.collectAsState()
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
            if (userEmail.isNotBlank()) {
              Text(
                text = if (isAdmin) "Admin • $userEmail" else userEmail,
                fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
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
          IconButton(onClick = onSignOut, modifier = Modifier.testTag("bd_signout_btn")) {
            Icon(Icons.Default.Logout, contentDescription = s.signOut, tint = Color.White)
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
      if (loadError != null) {
        Surface(
          color = MaterialTheme.colorScheme.errorContainer,
          modifier = Modifier.fillMaxWidth()
        ) {
          Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
          ) {
            Text(
              text = loadError.orEmpty(),
              color = MaterialTheme.colorScheme.onErrorContainer,
              fontSize = 11.5.sp,
              modifier = Modifier.weight(1f)
            )
            OutlinedButton(onClick = { vm.dismissError() }) {
              Text("OK", fontSize = 11.sp)
            }
          }
        }
      }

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
