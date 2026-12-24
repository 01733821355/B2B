package com.example.bdbusiness.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.common.interactiveBounce

/**
 * Premium additive Home Page feature card for BD Business & Offers.
 * Preserves 100% of existing RM Suite layout and styling.
 */
@Composable
fun BdBusinessEntryCard(
  onClick: () -> Unit,
  modifier: Modifier = Modifier
) {
  Card(
    modifier = modifier
      .fillMaxWidth()
      .interactiveBounce(pressedScale = 0.975f, onClick = onClick)
      .testTag("bd_business_offers_entry_card"),
    shape = RoundedCornerShape(18.dp),
    colors = CardDefaults.cardColors(containerColor = Color.Transparent),
    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
    border = BorderStroke(1.2.dp, Color(0xFF10B981).copy(alpha = 0.55f))
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .background(
          Brush.linearGradient(
            listOf(
              Color(0xFF064E3B),
              Color(0xFF0F766E),
              Color(0xFF0B3B5E)
            )
          )
        )
        .padding(16.dp)
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
      ) {
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = Color.White.copy(alpha = 0.16f),
          border = BorderStroke(1.dp, Color(0xFF6EE7B7).copy(alpha = 0.55f)),
          modifier = Modifier.size(52.dp)
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Default.Storefront,
              contentDescription = "BD Business & Offers",
              tint = Color(0xFFA7F3D0),
              modifier = Modifier.size(26.dp)
            )
          }
        }

        Spacer(modifier = Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
          ) {
            Text(
              text = "BD Business & Offers",
              fontSize = 15.5.sp,
              fontWeight = FontWeight.ExtraBold,
              color = Color.White
            )
            Surface(
              shape = RoundedCornerShape(6.dp),
              color = Color(0xFFF59E0B).copy(alpha = 0.9f)
            ) {
              Text(
                text = "NEW",
                fontSize = 9.sp,
                fontWeight = FontWeight.Black,
                color = Color(0xFF0F172A),
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
              )
            }
          }
          Spacer(modifier = Modifier.height(3.dp))
          Text(
            text = "Discover Businesses, Companies & Exclusive Offers Across Bangladesh.",
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            color = Color.White.copy(alpha = 0.88f)
          )
          Spacer(modifier = Modifier.height(6.dp))
          Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
          ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Default.LocationOn,
                contentDescription = null,
                tint = Color(0xFF6EE7B7),
                modifier = Modifier.size(12.dp)
              )
              Spacer(modifier = Modifier.width(3.dp))
              Text("64 Districts", fontSize = 10.sp, color = Color(0xFFD1FAE5), fontWeight = FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                Icons.Default.LocalOffer,
                contentDescription = null,
                tint = Color(0xFFFDE68A),
                modifier = Modifier.size(12.dp)
              )
              Spacer(modifier = Modifier.width(3.dp))
              Text("Live Offers", fontSize = 10.sp, color = Color(0xFFFEF3C7), fontWeight = FontWeight.SemiBold)
            }
          }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Surface(
          shape = CircleShape,
          color = Color.White.copy(alpha = 0.18f),
          modifier = Modifier.size(36.dp)
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Default.ArrowForward,
              contentDescription = "Open BD Business & Offers",
              tint = Color.White,
              modifier = Modifier.size(18.dp)
            )
          }
        }
      }
    }
  }
}
