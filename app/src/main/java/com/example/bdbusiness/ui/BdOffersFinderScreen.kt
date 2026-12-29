package com.example.bdbusiness.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.bdbusiness.data.BdConstants
import com.example.bdbusiness.data.BdLanguage
import com.example.bdbusiness.data.BdLocationData
import com.example.bdbusiness.data.BdOffer
import com.example.bdbusiness.data.OfferSortOption
import com.example.bdbusiness.i18n.BdStrings
import com.example.ui.common.interactiveBounce
import kotlinx.coroutines.delay

private val QUICK_OFFER_FILTERS = listOf(
  "All", "Bank", "Credit Card", "MFS", "Hotel", "Motel & Resort",
  "Restaurant", "Shopping Mall", "Chain Shop", "Airlines", "Travel",
  "Electronics", "Active", "Expiring Soon"
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun BdOffersFinderScreen(
  vm: BdBusinessViewModel,
  s: BdStrings
) {
  val language by vm.language.collectAsState()
  val query by vm.offerQuery.collectAsState()
  val quick by vm.offerQuickFilter.collectAsState()
  val offerType by vm.offerTypeFilter.collectAsState()
  val dealType by vm.offerDealTypeFilter.collectAsState()
  val sortOption by vm.offerSortOption.collectAsState()
  val district by vm.offerDistrictFilter.collectAsState()
  val bankFilter by vm.offerBankFilter.collectAsState()
  val includeExpired by vm.offerIncludeExpired.collectAsState()
  val featuredOffers by vm.featuredOffers.collectAsState()
  val trendingOffers by vm.trendingOffers.collectAsState()
  val results by vm.filteredOffers.collectAsState()
  val savedOffers by vm.savedOffers.collectAsState()

  val isBn = language == BdLanguage.BN
  val context = LocalContext.current
  val openExternal: (String) -> Unit = { raw ->
    val safe = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
  }
  var showAdvanced by remember { mutableStateOf(false) }
  var typeExpanded by remember { mutableStateOf(false) }
  var distExpanded by remember { mutableStateOf(false) }

  val showShowcase = query.isBlank() && quick == "All" && dealType == "ALL" && offerType == "ALL" && district == "ALL" && bankFilter.isBlank()

  LazyColumn(
    modifier = Modifier
      .fillMaxSize()
      .testTag("bd_offers_finder_screen"),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
  ) {
    item {
      BdDisclaimerStrip(text = s.disclaimerBanner)
    }

    item {
      OutlinedTextField(
        value = query,
        onValueChange = { vm.offerQuery.value = it },
        placeholder = {
          Text(
            if (isBn) "ব্যাংক, হোটেল, রেস্টুরেন্ট বা অফার খুঁজুন..." else s.searchOffersHint,
            fontSize = 13.sp
          )
        },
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

    if (showShowcase && featuredOffers.isNotEmpty()) {
      item {
        FeaturedOffersCarousel(
          offers = featuredOffers,
          language = language,
          onOpenOffer = { vm.openOfferDetail(it.id) }
        )
      }
    }

    if (showShowcase && trendingOffers.isNotEmpty()) {
      item {
        TrendingOffersStrip(
          offers = trendingOffers,
          language = language,
          onOpenOffer = { vm.openOfferDetail(it.id) }
        )
      }
    }

    // Deal Type Filter Chips (Offer World style)
    item {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
          text = if (isBn) "ডিলের ধরন" else "Deal Types",
          fontSize = 12.sp,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
          BdConstants.DEAL_TYPES.forEach { dt ->
            FilterChip(
              selected = dealType == dt,
              onClick = { vm.offerDealTypeFilter.value = dt },
              label = { Text(dealTypeDisplayLabel(dt, language), fontSize = 11.5.sp) },
              modifier = Modifier.testTag("bd_deal_type_chip_$dt")
            )
          }
        }
      }
    }

    // Category Quick Filter Chips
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

    // Sort Chips + Advanced Toggle
    item {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
            Text(if (isBn) "ফিল্টার" else "Advanced", fontSize = 12.sp)
          }
          if (query.trim().length >= 2) {
            TextButton(
              onClick = { vm.saveSearch(query, "OFFER", if (district == "ALL") "" else district, quick) },
              modifier = Modifier.height(48.dp)
            ) { Text(if (isBn) "সেভ" else "Log", fontSize = 11.5.sp) }
          }
          Spacer(modifier = Modifier.weight(1f))
          TextButton(onClick = { vm.clearOfferFilters() }, modifier = Modifier.height(48.dp)) {
            Text(if (isBn) "রিসেট" else s.clearFilters, fontSize = 11.5.sp)
          }
        }

        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Icon(
            Icons.Default.Sort,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
          )
          listOf(
            OfferSortOption.FEATURED to (if (isBn) "ফিচার্ড" else "Featured"),
            OfferSortOption.HIGHEST_DISCOUNT to (if (isBn) "সর্বোচ্চ %" else "Highest %"),
            OfferSortOption.EXPIRING_SOON to (if (isBn) "শীঘ্র শেষ" else "Expiring Soon"),
            OfferSortOption.A_TO_Z to "A–Z"
          ).forEach { (option, label) ->
            FilterChip(
              selected = sortOption == option,
              onClick = { vm.offerSortOption.value = option },
              label = { Text(label, fontSize = 11.sp) },
              modifier = Modifier.testTag("bd_sort_chip_${option.name.lowercase()}")
            )
          }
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
              Text(
                if (isBn) "মেয়াদোত্তীর্ণ / আর্কাইভ অফার দেখান" else "Include expired / archived offers",
                fontSize = 12.sp
              )
            }
          }
        }
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
      ) {
        Text(
          text = if (isBn) "${results.size}টি অফিসিয়াল অফার পোর্টাল" else "${results.size} offer portal(s) found",
          fontSize = 12.sp,
          fontWeight = FontWeight.SemiBold,
          color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
          shape = RoundedCornerShape(8.dp),
          color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
        ) {
          Text(
            text = if (isBn) "সোর্স যাচাইযোগ্য" else "Source-Tagged",
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
          )
        }
      }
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
            Text(if (isBn) "অফিসিয়াল বিডি ডিরেক্টরি লোড করুন" else "Load Official BD Directory")
          }
        }
      }
    } else {
      items(results, key = { it.id }) { offer ->
        val isSaved = savedOffers.any { it.offerId == offer.id }
        BdOfferCard(
          offer = offer,
          language = language,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FeaturedOffersCarousel(
  offers: List<BdOffer>,
  language: BdLanguage,
  onOpenOffer: (BdOffer) -> Unit
) {
  val isBn = language == BdLanguage.BN
  val pagerState = rememberPagerState(pageCount = { offers.size })

  LaunchedEffect(offers.size, pagerState.isScrollInProgress) {
    if (offers.size <= 1 || pagerState.isScrollInProgress) return@LaunchedEffect
    while (true) {
      delay(4000L)
      if (!pagerState.isScrollInProgress) {
        val next = (pagerState.currentPage + 1) % offers.size
        pagerState.animateScrollToPage(next)
      }
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Icon(
        Icons.Default.Star,
        contentDescription = null,
        tint = Color(0xFFD97706),
        modifier = Modifier.size(18.dp)
      )
      Text(
        text = if (isBn) "ফিচার্ড অফিসিয়াল পোর্টাল" else "Featured Official Portals",
        fontSize = 14.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface
      )
    }

    HorizontalPager(
      state = pagerState,
      contentPadding = PaddingValues(end = 24.dp),
      pageSpacing = 10.dp,
      modifier = Modifier
        .fillMaxWidth()
        .testTag("bd_featured_offers_carousel")
    ) { page ->
      val offer = offers[page]
      val theme = bdBannerTheme(offer.bannerKey)
      val displayTitle = if (isBn && offer.titleBn.isNotBlank()) offer.titleBn else offer.title
      val displayDesc = if (isBn && offer.descriptionBn.isNotBlank()) offer.descriptionBn else offer.description

      Card(
        shape = RoundedCornerShape(18.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier
          .fillMaxWidth()
          .height(152.dp)
          .interactiveBounce(pressedScale = 0.98f, onClick = { onOpenOffer(offer) })
      ) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .background(Brush.linearGradient(listOf(theme.startColor, theme.endColor)))
            .padding(16.dp)
        ) {
          Icon(
            imageVector = theme.icon,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.16f),
            modifier = Modifier
              .size(84.dp)
              .align(Alignment.BottomEnd)
          )
          Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
          ) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically
            ) {
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.White.copy(alpha = 0.22f)
              ) {
                Text(
                  text = if (isBn) theme.labelBn else theme.labelEn,
                  fontSize = 10.sp,
                  fontWeight = FontWeight.Bold,
                  color = Color.White,
                  modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                )
              }
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.White.copy(alpha = 0.92f)
              ) {
                Text(
                  text = dealTypeDisplayLabel(offer.dealType, language),
                  fontSize = 10.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = theme.startColor,
                  modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                )
              }
              Spacer(modifier = Modifier.weight(1f))
              Surface(
                shape = RoundedCornerShape(6.dp),
                color = Color.Black.copy(alpha = 0.28f)
              ) {
                Text(
                  text = offer.sourceStatus.uppercase(),
                  fontSize = 9.sp,
                  fontWeight = FontWeight.ExtraBold,
                  color = Color.White,
                  modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                )
              }
            }

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
              Text(
                text = displayTitle,
                fontSize = 15.5.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
              Text(
                text = displayDesc,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = Color.White.copy(alpha = 0.88f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
              )
            }
          }
        }
      }
    }

    if (offers.size > 1) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
      ) {
        repeat(offers.size) { idx ->
          val active = pagerState.currentPage == idx
          Box(
            modifier = Modifier
              .padding(horizontal = 3.dp)
              .clip(CircleShape)
              .background(
                if (active) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant
              )
              .size(width = if (active) 18.dp else 6.dp, height = 6.dp)
          )
        }
      }
    }
  }
}

@Composable
private fun TrendingOffersStrip(
  offers: List<BdOffer>,
  language: BdLanguage,
  onOpenOffer: (BdOffer) -> Unit
) {
  val isBn = language == BdLanguage.BN
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Icon(
        Icons.Default.LocalFireDepartment,
        contentDescription = null,
        tint = Color(0xFFE11D48),
        modifier = Modifier.size(18.dp)
      )
      Text(
        text = if (isBn) "ট্রেন্ডিং পোর্টাল" else "Trending Portals",
        fontSize = 14.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onSurface
      )
    }

    LazyRow(
      horizontalArrangement = Arrangement.spacedBy(10.dp),
      modifier = Modifier.testTag("bd_trending_offers_row")
    ) {
      items(offers, key = { "tr_${it.id}" }) { offer ->
        val theme = bdBannerTheme(offer.bannerKey)
        val displayTitle = if (isBn && offer.titleBn.isNotBlank()) offer.titleBn else offer.title
        Card(
          shape = RoundedCornerShape(14.dp),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
          elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
          modifier = Modifier
            .width(190.dp)
            .interactiveBounce(pressedScale = 0.97f, onClick = { onOpenOffer(offer) })
        ) {
          Column {
            Box(
              modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .background(Brush.horizontalGradient(listOf(theme.startColor, theme.endColor)))
            )
            Column(
              modifier = Modifier.padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
              ) {
                BdDealTypeBadge(offer.dealType, language)
                Icon(
                  imageVector = theme.icon,
                  contentDescription = null,
                  tint = theme.startColor.copy(alpha = 0.7f),
                  modifier = Modifier.size(15.dp)
                )
              }
              Text(
                text = displayTitle,
                fontSize = 12.5.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface
              )
              Text(
                text = offer.merchantName,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun BdOfferCard(
  offer: BdOffer,
  language: BdLanguage,
  isSaved: Boolean,
  s: BdStrings,
  onClick: () -> Unit,
  onToggleSave: () -> Unit,
  onOpenUrl: (String) -> Unit
) {
  val isBn = language == BdLanguage.BN
  val theme = bdBannerTheme(offer.bannerKey)
  val displayTitle = if (isBn && offer.titleBn.isNotBlank()) offer.titleBn else offer.title
  val displayDesc = if (isBn && offer.descriptionBn.isNotBlank()) offer.descriptionBn else offer.description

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
    Column {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(4.dp)
          .background(Brush.horizontalGradient(listOf(theme.startColor, theme.endColor)))
      )
      Column(modifier = Modifier.padding(14.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
          Column(modifier = Modifier.weight(1f)) {
            Row(
              horizontalArrangement = Arrangement.spacedBy(5.dp),
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
              BdSourceStatusBadge(offer.sourceStatus)
              BdOfferStatusBadge(offer.offerStatus)
              BdDealTypeBadge(offer.dealType, language)
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
              text = displayTitle,
              fontSize = 15.sp,
              lineHeight = 19.sp,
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

        if (displayDesc.isNotBlank()) {
          Spacer(modifier = Modifier.height(5.dp))
          Text(
            text = displayDesc,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
          )
        }

        Spacer(modifier = Modifier.height(7.dp))
        Row(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalAlignment = Alignment.CenterVertically
        ) {
          Surface(
            shape = RoundedCornerShape(6.dp),
            color = Color(0xFF047857).copy(alpha = 0.14f)
          ) {
            Text(
              text = if (offer.discountPercent > 0) "${offer.discountPercent}% OFF"
              else offer.discountText.ifBlank { offer.offerType },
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
            Icon(
              Icons.Default.Schedule,
              contentDescription = null,
              modifier = Modifier.size(13.dp),
              tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
              text = when {
                offer.validUntil.isNotBlank() -> if (isBn) "মেয়াদ: ${offer.validUntil}" else "Valid until ${offer.validUntil}"
                else -> if (isBn) "অফিসিয়াল পেজে মেয়াদ যাচাই করুন" else "Check official portal for live dates"
              },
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
                Text(if (isBn) "অফিসিয়াল সাইট" else "Official Site", fontSize = 11.5.sp, maxLines = 1)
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
                Text(if (isBn) "ফেসবুক" else "Facebook", fontSize = 11.5.sp, maxLines = 1)
              }
            }
          }
        }
      }
    }
  }
}
