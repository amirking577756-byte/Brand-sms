package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class ChatPalette(
    val wallpaper: Color,
    val myBubbleStart: Color,
    val myBubbleEnd: Color,
    val myBubbleText: Color,
    val myBubbleMeta: Color,
    val agentBubble: Color,
    val agentBubbleText: Color,
    val agentBubbleMeta: Color,
    val datePillBg: Color,
    val datePillText: Color,
    val composerBarBg: Color,
    val closedBannerBg: Color,
    val closedBannerText: Color,
    val connectingBannerBg: Color
)

private val LightChatPalette = ChatPalette(
    wallpaper = LightChatWallpaper,
    myBubbleStart = BrandViolet,
    myBubbleEnd = BrandVioletLight,
    myBubbleText = Color.White,
    myBubbleMeta = TickDeliveredOnViolet,
    agentBubble = LightAgentBubble,
    agentBubbleText = LightAgentBubbleText,
    agentBubbleMeta = TickOnLight,
    datePillBg = LightDatePill,
    datePillText = LightDatePillText,
    composerBarBg = LightComposerBg,
    closedBannerBg = ClosedBannerBgLight,
    closedBannerText = ClosedBannerTextLight,
    connectingBannerBg = ConnectingBannerBgLight
)

private val DarkChatPalette = ChatPalette(
    wallpaper = DarkChatWallpaper,
    myBubbleStart = BrandViolet,
    myBubbleEnd = BrandVioletLight,
    myBubbleText = Color.White,
    myBubbleMeta = TickDeliveredOnViolet,
    agentBubble = DarkAgentBubble,
    agentBubbleText = DarkAgentBubbleText,
    agentBubbleMeta = DarkOnSurfaceVariant,
    datePillBg = DarkDatePill,
    datePillText = DarkDatePillText,
    composerBarBg = DarkComposerBg,
    closedBannerBg = ClosedBannerBgDark,
    closedBannerText = ClosedBannerTextDark,
    connectingBannerBg = ConnectingBannerBgDark
)

val LocalChatPalette = staticCompositionLocalOf { LightChatPalette }

private val DarkColorScheme = darkColorScheme(
    primary = BrandVioletLight,
    onPrimary = Color.White,
    primaryContainer = BrandVioletContainerDark,
    onPrimaryContainer = Color(0xFFE5DEFF),
    secondary = BrandViolet,
    onSecondary = Color.White,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    error = ErrorRed,
    onError = Color.White,
    errorContainer = ErrorBannerBgDark,
    onErrorContainer = Color(0xFFFFB4AB)
)

private val LightColorScheme = lightColorScheme(
    primary = BrandViolet,
    onPrimary = Color.White,
    primaryContainer = BrandVioletContainerLight,
    onPrimaryContainer = BrandVioletDeep,
    secondary = BrandVioletLight,
    onSecondary = Color.White,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    error = ErrorRed,
    onError = Color.White,
    errorContainer = ErrorBannerBgLight,
    onErrorContainer = Color(0xFFB71C1C)
)

@Composable
fun BrandSmsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val chatPalette = if (darkTheme) DarkChatPalette else LightChatPalette

    CompositionLocalProvider(LocalChatPalette provides chatPalette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            content = content
        )
    }
}
