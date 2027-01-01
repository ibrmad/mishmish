package dev.chat.core.design.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.chat.core.design.R
import dev.chat.core.design.components.LocalReducedMotion
import dev.chat.core.design.components.readReducedMotion

val FigtreeFontFamily = FontFamily(
    Font(R.font.figtree_regular, FontWeight.Normal),
    Font(R.font.figtree_medium, FontWeight.Medium),
    Font(R.font.figtree_semibold, FontWeight.SemiBold),
    Font(R.font.figtree_bold, FontWeight.Bold),
)

@Immutable
data class ChatPalette(
    val canvasBackground: Color,
    val chromeSurface: Color,
    val cardSurface: Color,
    val cardBorder: Color,
    val subtleSurface: Color,
    val incomingBubble: Color,
    val incomingBubbleBorder: Color,
    val outgoingBubble: Color,
    val outgoingBubbleBorder: Color,
    val outgoingText: Color,
    val outgoingSecondaryText: Color,
    val incomingText: Color,
    val secondaryText: Color,
    val accent: Color,
    val accentContent: Color,
    val accentSoft: Color,
    val unreadBadge: Color,
    val mutedBadge: Color,
    val onlineGreen: Color,
    val onlineSoft: Color,
    val callGreen: Color,
    val positiveFill: Color,
    val destructive: Color,
    val destructiveFill: Color,
    val destructiveSoft: Color,
    val warning: Color,
    val warningSoft: Color,
    val spoilerParticles: Color,
    val divider: Color,
    val avatarSwatches: List<Color>,
    val isDark: Boolean,
)

private val WarmLightPalette = ChatPalette(
    canvasBackground = Color(0xFFF4EFE8),
    chromeSurface = Color(0xFFEFE8DE),
    cardSurface = Color(0xFFFCF9F5),
    cardBorder = Color(0xFFE6DDD1),
    subtleSurface = Color(0xFFEDE5DA),
    incomingBubble = Color(0xFFFCF9F5),
    incomingBubbleBorder = Color(0xFFE6DDD1),
    outgoingBubble = Color(0xFF27221E),
    outgoingBubbleBorder = Color(0xFF27221E),
    outgoingText = Color(0xFFFAF7F2),
    outgoingSecondaryText = Color(0xFFC2B8AE),
    incomingText = Color(0xFF241F1C),
    secondaryText = Color(0xFF635B54),
    accent = Color(0xFFC4411B),
    accentContent = Color(0xFFB53814),
    accentSoft = Color(0xFFFDECE6),
    unreadBadge = Color(0xFFC4411B),
    mutedBadge = Color(0xFF786F66),
    onlineGreen = Color(0xFF27724E),
    onlineSoft = Color(0xFFE4F2EB),
    callGreen = Color(0xFF27724E),
    positiveFill = Color(0xFF27724E),
    destructive = Color(0xFFB93022),
    destructiveFill = Color(0xFFB93022),
    destructiveSoft = Color(0xFFFBE8E5),
    warning = Color(0xFF9E5A10),
    warningSoft = Color(0xFFFAF0DC),
    spoilerParticles = Color(0xFF8C8278),
    divider = Color(0xFFEDE6DC),
    avatarSwatches = listOf(
        Color(0xFFB04325), // Terracotta clay (>= 4.5:1 even after 14% highlight stop)
        Color(0xFF8A590C), // Warm ochre marigold
        Color(0xFF2D684B), // Warm sage leaf
        Color(0xFF335B78), // Coastal slate
        Color(0xFF75435E), // Warm plum fig
        Color(0xFF3A322C), // Deep espresso
    ),
    isDark = false,
)

private val WarmDarkPalette = ChatPalette(
    canvasBackground = Color(0xFF141210),
    chromeSurface = Color(0xFF1B1815),
    cardSurface = Color(0xFF201C19),
    cardBorder = Color(0xFF302A25),
    subtleSurface = Color(0xFF26221E),
    incomingBubble = Color(0xFF231F1B),
    incomingBubbleBorder = Color(0xFF302A25),
    outgoingBubble = Color(0xFF3B2E26),
    outgoingBubbleBorder = Color(0xFF4B3B31),
    outgoingText = Color(0xFFF8F4EE),
    outgoingSecondaryText = Color(0xFFB9AEA3),
    incomingText = Color(0xFFF5F0E9),
    secondaryText = Color(0xFF9F968D),
    accent = Color(0xFFC4411B),
    accentContent = Color(0xFFF2734B),
    accentSoft = Color(0xFF3A2119),
    unreadBadge = Color(0xFFC4411B),
    mutedBadge = Color(0xFF585049),
    onlineGreen = Color(0xFF52B788),
    onlineSoft = Color(0xFF1D3329),
    callGreen = Color(0xFF27724E),
    positiveFill = Color(0xFF27724E),
    destructive = Color(0xFFF07260),
    destructiveFill = Color(0xFFC23626),
    destructiveSoft = Color(0xFF331815),
    warning = Color(0xFFE29A3B),
    warningSoft = Color(0xFF382914),
    spoilerParticles = Color(0xFF9A9086),
    divider = Color(0xFF28231F),
    avatarSwatches = listOf(
        Color(0xFFB34729), // Warm terracotta (>= 4.5:1 with #FAF7F2)
        Color(0xFF8C5A0D), // Warm ochre marigold
        Color(0xFF2F6C4E), // Sage leaf
        Color(0xFF386280), // Coastal slate
        Color(0xFF7D4866), // Plum fig
        Color(0xFF524740), // Roasted umber
    ),
    isDark = true,
)

val LocalChatPalette = staticCompositionLocalOf { WarmLightPalette }

private val WarmLightColorScheme = lightColorScheme(
    primary = Color(0xFFC4411B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFDECE6),
    onPrimaryContainer = Color(0xFF9B2F10),
    inversePrimary = Color(0xFFF2734B),
    secondary = Color(0xFF5D524A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFEDE5DA),
    onSecondaryContainer = Color(0xFF241F1C),
    background = Color(0xFFF4EFE8),
    onBackground = Color(0xFF241F1C),
    surface = Color(0xFFF4EFE8),
    onSurface = Color(0xFF241F1C),
    surfaceVariant = Color(0xFFEDE5DA),
    onSurfaceVariant = Color(0xFF635B54),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F4EE),
    surfaceContainer = Color(0xFFEFE8DE),
    surfaceContainerHigh = Color(0xFFE9E0D4),
    surfaceContainerHighest = Color(0xFFE1D7C9),
    outline = Color(0xFFD7CCC0),
    outlineVariant = Color(0xFFE6DDD1),
    inverseSurface = Color(0xFF241F1C),
    inverseOnSurface = Color(0xFFFAF7F2),
    error = Color(0xFFB93022),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFBE8E5),
    onErrorContainer = Color(0xFF8C1D18),
)

private val WarmDarkColorScheme = darkColorScheme(
    primary = Color(0xFFC4411B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF3A2119),
    onPrimaryContainer = Color(0xFFFAD3C6),
    inversePrimary = Color(0xFFC4411B),
    secondary = Color(0xFFADA49B),
    onSecondary = Color(0xFF171412),
    secondaryContainer = Color(0xFF2C2722),
    onSecondaryContainer = Color(0xFFF5F0E9),
    background = Color(0xFF141210),
    onBackground = Color(0xFFF5F0E9),
    surface = Color(0xFF141210),
    onSurface = Color(0xFFF5F0E9),
    surfaceVariant = Color(0xFF2C2722),
    onSurfaceVariant = Color(0xFF9F968D),
    surfaceContainerLowest = Color(0xFF12100E),
    surfaceContainerLow = Color(0xFF1E1A17),
    surfaceContainer = Color(0xFF221E1A),
    surfaceContainerHigh = Color(0xFF2C2722),
    surfaceContainerHighest = Color(0xFF36302A),
    outline = Color(0xFF473F38),
    outlineVariant = Color(0xFF332D27),
    inverseSurface = Color(0xFFF5F0E9),
    inverseOnSurface = Color(0xFF171412),
    error = Color(0xFFE05A47),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFF3D1F1B),
    onErrorContainer = Color(0xFFFAD2CC),
)

private val CleanPlatformTextStyle = PlatformTextStyle(includeFontPadding = false)
private val CleanLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.Both,
)

private val ChatTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.7).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    headlineLarge = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.6).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    headlineMedium = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.4).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    headlineSmall = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.25).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    titleLarge = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    titleMedium = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.15).sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    titleSmall = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    bodyLarge = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.5.sp,
        lineHeight = 22.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    bodyMedium = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.5.sp,
        lineHeight = 20.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    bodySmall = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.5.sp,
        lineHeight = 17.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    labelLarge = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    labelMedium = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
    labelSmall = TextStyle(
        fontFamily = FigtreeFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        lineHeight = 15.sp,
        platformStyle = CleanPlatformTextStyle,
        lineHeightStyle = CleanLineHeightStyle,
    ),
)

private val ChatShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun ChatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    forceDarkStatusBars: Boolean = false,
    forceDarkNavigationBars: Boolean = false,
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) WarmDarkPalette else WarmLightPalette
    val reducedMotion = readReducedMotion()
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkTheme && !forceDarkStatusBars
            insetsController.isAppearanceLightNavigationBars = !darkTheme && !forceDarkNavigationBars
        }
    }

    CompositionLocalProvider(
        LocalChatPalette provides palette,
        LocalReducedMotion provides reducedMotion,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) WarmDarkColorScheme else WarmLightColorScheme,
            typography = ChatTypography,
            shapes = ChatShapes,
            content = content,
        )
    }
}
