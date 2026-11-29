package io.github.berikkkk.muragis.mobile.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp

/**
 * Планшет режимі (android/docs/TABLET.md): бір қолданба, бейімделгіш интерфейс. Терезенің ең кіші ені ≥ 600 dp болса —
 * планшет (бұрғанда өзгермейді; split-screen-де терезе тарылса — телефон интерфейсі). Телефонда desktop модульдері
 * (Қорғау аймағы, Жоспар) көрсетілмейді. Модульдер — астыңғы құралдар жолағында (MainScreen → ToolBar), мәзір беттері мен
 * модульдер — сол жақтағы бүйір панельде.
 */
const val TABLET_MIN_DP = 600

@Composable
fun isTablet(): Boolean = LocalConfiguration.current.smallestScreenWidthDp >= TABLET_MIN_DP

/** Бүйір панельдің ені (мәзір беттері, Қорғау аймағы, Жоспар). */
val SIDE_PANEL_WIDTH = 420.dp

/** Compose контекстінен MainActivity (ContextWrapper-лерді ашып). */
tailrec fun Context.mainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.mainActivity()
    else -> null
}
