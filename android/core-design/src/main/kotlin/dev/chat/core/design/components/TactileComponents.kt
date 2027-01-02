package dev.chat.core.design.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.chat.core.design.theme.FigtreeFontFamily
import dev.chat.core.design.theme.LocalChatPalette

/**
 * Warm Tactile Surface container: crisp alabaster/hearth card framed once by a single 1dp warm hairline.
 */
@Composable
fun TactileCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    containerColor: Color = LocalChatPalette.current.cardSurface,
    borderColor: Color = LocalChatPalette.current.cardBorder,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Column(content = content)
    }
}

/**
 * Earthen-neutral circular avatar harmonizing with the sandstone ground.
 * Renders the real Matrix avatar image via Coil when [avatarModel] is provided, with the warm
 * gradient monogram underneath as an instant placeholder and fallback.
 */
@Composable
fun TactileAvatar(
    seedKey: String,
    displayName: String,
    size: Dp = 50.dp,
    avatarModel: Any? = null,
    modifier: Modifier = Modifier,
) {
    val palette = LocalChatPalette.current
    val initial = remember(displayName) {
        displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "#"
    }
    val swatch = remember(seedKey, palette.avatarSwatches) {
        val index = (seedKey.hashCode() and 0x7FFFFFFF) % palette.avatarSwatches.size
        palette.avatarSwatches[index]
    }
    val fontSizeSp = remember(size) { (size.value * 0.37f).sp }
    val avatarGradient = remember(swatch) {
        Brush.verticalGradient(
            listOf(
                lerp(swatch, Color.White, 0.14f),
                lerp(swatch, Color.Black, 0.08f),
            ),
        )
    }

    val rimColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        Color.Black.copy(alpha = 0.08f)
    }

    var imageLoaded by remember(avatarModel) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .then(
                if (imageLoaded) {
                    Modifier.background(palette.subtleSurface)
                } else {
                    Modifier.background(avatarGradient)
                },
            )
            .border(0.75.dp, rimColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageLoaded) {
            Text(
                text = initial,
                color = Color(0xFFFAF7F2),
                fontFamily = FigtreeFontFamily,
                fontSize = fontSizeSp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (avatarModel != null) {
            AsyncImage(
                model = avatarModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { imageLoaded = true },
                onError = { imageLoaded = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")
