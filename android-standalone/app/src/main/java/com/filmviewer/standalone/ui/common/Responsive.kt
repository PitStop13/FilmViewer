package com.filmviewer.standalone.ui.common

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

@Volatile
private var cachedIsTv: Boolean? = null

fun isTvDevice(context: Context): Boolean {
    cachedIsTv?.let { return it }
    val appCtx = context.applicationContext ?: context
    val uiMode = (appCtx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType
    val pm = appCtx.packageManager
    val isTv = uiMode == Configuration.UI_MODE_TYPE_TELEVISION ||
        pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        pm.hasSystemFeature("amazon.hardware.fire_tv")
    cachedIsTv = isTv
    return isTv
}

@Composable
fun rememberIsTv(): Boolean {
    val ctx = LocalContext.current
    return remember { isTvDevice(ctx) }
}

enum class DeviceFormFactor {
    TV_COMPACT, // 27"-32" 720p / narrow TV
    TV_STANDARD, // 40"-55" 1080p or 4K scaled TV
    TABLET,
    MOBILE_PORTRAIT,
    MOBILE_LANDSCAPE
}

data class ResponsiveMetrics(
    val formFactor: DeviceFormFactor,
    val isTv: Boolean,
    val screenWidthDp: Int,
    val screenHeightDp: Int,
    val sidePadding: Dp,
    val cardWidth: Dp,
    val cardHeight: Dp,
    val wideCardWidth: Dp,
    val wideCardHeight: Dp,
    val heroHeight: Dp,
    val gridColumns: Int,
    val heroTitleSize: TextUnit,
    val sectionTitleSize: TextUnit,
    val bodySize: TextUnit,
    val railExpandedWidth: Dp,
    val railCollapsedWidth: Dp
) {
    val isCompactWidth: Boolean get() = !isTv && screenWidthDp < 600
    val isCompactLandscape: Boolean get() = formFactor == DeviceFormFactor.MOBILE_LANDSCAPE
    val useSideRail: Boolean get() = isTv || screenWidthDp >= 640
    val tvScale: Float get() = if (isTv) 0.70f else 1f
}

@Composable
fun rememberResponsiveMetrics(): ResponsiveMetrics {
    val context = LocalContext.current
    val cfg = LocalConfiguration.current
    val isTelevision = remember { isTvDevice(context) }
    val w = cfg.screenWidthDp
    val h = cfg.screenHeightDp

    return remember(w, h, isTelevision) {
        val isLandscape = w > h
        val shortestSide = min(w, h)
        when {
        isTelevision -> {
            // TV metrics scaled ~30% smaller for crisp 1080p/4K viewing without zoom/oversized rail
            val isCompactTv = w < 900 || h < 520
            ResponsiveMetrics(
                formFactor = if (isCompactTv) DeviceFormFactor.TV_COMPACT else DeviceFormFactor.TV_STANDARD,
                isTv = true,
                screenWidthDp = w,
                screenHeightDp = h,
                sidePadding = if (isCompactTv) 16.dp else 22.dp,
                cardWidth = if (isCompactTv) 94.dp else 108.dp,
                cardHeight = if (isCompactTv) 138.dp else 160.dp,
                wideCardWidth = if (isCompactTv) 150.dp else 172.dp,
                wideCardHeight = if (isCompactTv) 86.dp else 98.dp,
                heroHeight = if (isCompactTv) 172.dp else if (h >= 720) 244.dp else 206.dp,
                gridColumns = when {
                    w >= 1180 -> 8
                    w >= 920 -> 7
                    else -> 5
                },
                heroTitleSize = if (isCompactTv) 17.sp else 21.sp,
                sectionTitleSize = if (isCompactTv) 12.sp else 13.5.sp,
                bodySize = if (isCompactTv) 9.5.sp else 10.5.sp,
                railExpandedWidth = if (isCompactTv) 134.dp else 148.dp,
                railCollapsedWidth = 52.dp
            )
        }
        shortestSide >= 600 -> {
            ResponsiveMetrics(
                formFactor = DeviceFormFactor.TABLET,
                isTv = false,
                screenWidthDp = w,
                screenHeightDp = h,
                sidePadding = 22.dp,
                cardWidth = 144.dp,
                cardHeight = 214.dp,
                wideCardWidth = 224.dp,
                wideCardHeight = 128.dp,
                heroHeight = if (isLandscape) 290.dp else 270.dp,
                gridColumns = when {
                    w >= 1000 -> 5
                    w >= 720 -> 4
                    else -> 3
                },
                heroTitleSize = 26.sp,
                sectionTitleSize = 18.sp,
                bodySize = 14.sp,
                railExpandedWidth = 196.dp,
                railCollapsedWidth = 72.dp
            )
        }
        isLandscape -> {
            ResponsiveMetrics(
                formFactor = DeviceFormFactor.MOBILE_LANDSCAPE,
                isTv = false,
                screenWidthDp = w,
                screenHeightDp = h,
                sidePadding = 16.dp,
                cardWidth = 116.dp,
                cardHeight = 172.dp,
                wideCardWidth = 186.dp,
                wideCardHeight = 106.dp,
                heroHeight = 200.dp,
                gridColumns = if (w >= 720) 4 else 3,
                heroTitleSize = 20.sp,
                sectionTitleSize = 16.sp,
                bodySize = 12.5.sp,
                railExpandedWidth = 176.dp,
                railCollapsedWidth = 64.dp
            )
        }
        else -> {
            ResponsiveMetrics(
                formFactor = DeviceFormFactor.MOBILE_PORTRAIT,
                isTv = false,
                screenWidthDp = w,
                screenHeightDp = h,
                sidePadding = 14.dp,
                cardWidth = if (w < 380) 110.dp else 120.dp,
                cardHeight = if (w < 380) 164.dp else 178.dp,
                wideCardWidth = if (w < 380) 180.dp else 196.dp,
                wideCardHeight = if (w < 380) 104.dp else 112.dp,
                heroHeight = if (w < 380) 220.dp else 246.dp,
                gridColumns = if (w >= 480) 3 else 2,
                heroTitleSize = if (w < 380) 19.sp else 21.sp,
                sectionTitleSize = 16.sp,
                bodySize = 13.sp,
                railExpandedWidth = 0.dp,
                railCollapsedWidth = 0.dp
            )
        }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
val TvBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        val leadingPadding = containerSize * 0.14f
        val trailingPadding = containerSize * 0.10f
        val targetStart = leadingPadding
        val targetEnd = (containerSize - trailingPadding).coerceAtLeast(targetStart + size)
        return when {
            offset < targetStart -> offset - targetStart
            offset + size > targetEnd -> (offset + size) - targetEnd
            else -> 0f
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
val TvHorizontalBringIntoViewSpec = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (containerSize <= 0f) return 0f
        val edgePadding = minOf(containerSize * 0.05f, 40f)
        val targetStart = edgePadding
        val targetEnd = (containerSize - edgePadding).coerceAtLeast(targetStart + size)
        return when {
            offset < targetStart -> offset - targetStart
            offset + size > targetEnd -> (offset + size) - targetEnd
            else -> 0f
        }
    }
}
