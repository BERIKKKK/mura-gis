package io.github.berikkkk.muragis.mobile.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import io.github.berikkkk.muragis.mobile.R

/**
 * Планшет режимі (android/docs/TABLET.md): бір қолданба, бейімделгіш интерфейс. Терезенің ең кіші ені ≥ 600 dp болса —
 * планшет (бұрғанда өзгермейді; split-screen-де терезе тарылса — телефон интерфейсі). Телефонда desktop модульдері
 * (Қорғау аймағы, кейін Жоспар) көрсетілмейді.
 */
const val TABLET_MIN_DP = 600

@Composable
fun isTablet(): Boolean = LocalConfiguration.current.smallestScreenWidthDp >= TABLET_MIN_DP

/** Бүйір панельдің ені (мәзір беттері, Қорғау аймағы). */
val SIDE_PANEL_WIDTH = 420.dp

/** Compose контекстінен MainActivity (ContextWrapper-лерді ашып). */
tailrec fun Context.mainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.mainActivity()
    else -> null
}

enum class RailItem { MENU, MONUMENTS, ROUTES, ZONES, PLAN }

/** Модульдер жолағы (сол жақта): desktop-тағы қызметтер жолағының реті — Ескерткіштер → Маршруттар → Қорғау аймағы → Жоспар. */
@Composable
fun ModuleRail(active: RailItem?, onClick: (RailItem) -> Unit) {
    Column(
        Modifier.fillMaxHeight().width(84.dp).background(Chrome.bg).padding(vertical = 10.dp, horizontal = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RailButton(Icons.Filled.Menu, stringResource(R.string.rail_menu), active == RailItem.MENU) { onClick(RailItem.MENU) }
        Spacer(Modifier.height(6.dp))
        RailButton(Icons.Filled.Place, stringResource(R.string.rail_monuments), active == RailItem.MONUMENTS) { onClick(RailItem.MONUMENTS) }
        RailButton(Icons.Filled.Route, stringResource(R.string.rail_routes), active == RailItem.ROUTES) { onClick(RailItem.ROUTES) }
        RailButton(Icons.Filled.Shield, stringResource(R.string.rail_zones), active == RailItem.ZONES) { onClick(RailItem.ZONES) }
        RailButton(Icons.Filled.Architecture, stringResource(R.string.rail_plan), active == RailItem.PLAN) { onClick(RailItem.PLAN) }
    }
}

@Composable
private fun RailButton(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) Chrome.accent.copy(alpha = 0.2f) else Color.Transparent)
            .clickable(role = Role.Tab, onClickLabel = label, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(if (on) Chrome.accent else Chrome.bg2), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = if (on) Chrome.onAccent else Chrome.fg)
        }
        Text(label, color = if (on) Chrome.accent else Chrome.dim, fontSize = 11.sp, lineHeight = 13.sp, textAlign = TextAlign.Center,
            maxLines = 2, modifier = Modifier.padding(top = 4.dp))
    }
}
