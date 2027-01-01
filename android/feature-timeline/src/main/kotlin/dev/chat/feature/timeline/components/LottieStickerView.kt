package dev.chat.feature.timeline.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.animateLottieCompositionAsState
import com.airbnb.lottie.compose.rememberLottieComposition
import com.airbnb.lottie.model.LottieCompositionCache
import dev.chat.core.design.components.rememberReducedMotion
import dev.chat.core.rust.media.MatrixMediaRequest

/** Clears parsed Lottie sticker compositions from memory on sign-out for E2EE hygiene. */
fun clearLottieStickerCache() {
    LottieCompositionCache.getInstance().clear()
}

/**
 * Renders a Telegram `.tgs` (gzipped Lottie) or Lottie JSON Matrix sticker decoded safely through
 * Rust's `ffiDecodeTgsSticker`, respecting system reduced-motion settings.
 */
@Composable
internal fun LottieStickerView(
    request: MatrixMediaRequest,
    fallbackEmoji: String,
    resolveLottieStickerJson: suspend (MatrixMediaRequest) -> String?,
    modifier: Modifier = Modifier,
    fallbackFontSize: TextUnit = 68.sp,
) {
    val reduced = rememberReducedMotion()
    var lottieJson by remember(request) { mutableStateOf<String?>(null) }

    LaunchedEffect(request) {
        lottieJson = resolveLottieStickerJson(request)
    }

    val json = lottieJson
    if (json == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(text = fallbackEmoji, fontSize = fallbackFontSize)
        }
        return
    }

    // Deterministic per-sticker cache key eliminates repeated JSON re-parsing on scroll;
    // wiped explicitly via clearLottieStickerCache() on sign-out.
    val cacheKey = remember(request.mxcUri, request.encryptedFileJson) {
        "tgs:${request.mxcUri}:${request.encryptedFileJson.hashCode()}"
    }
    val composition by rememberLottieComposition(
        spec = LottieCompositionSpec.JsonString(json),
        cacheKey = cacheKey,
    )
    if (composition == null) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Text(text = fallbackEmoji, fontSize = fallbackFontSize)
        }
        return
    }

    val progress by animateLottieCompositionAsState(
        composition = composition,
        isPlaying = !reduced,
        iterations = LottieConstants.IterateForever,
    )

    LottieAnimation(
        composition = composition,
        progress = { if (reduced) 0f else progress },
        modifier = modifier.fillMaxSize(),
    )
}
