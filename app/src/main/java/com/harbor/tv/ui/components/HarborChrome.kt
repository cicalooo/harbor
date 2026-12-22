package com.harbor.tv.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.harbor.tv.ui.theme.HarborColors
import kotlinx.coroutines.delay

/** Fades a page in while it rises into place. Runs once, when the page is composed. */
@Composable
fun Modifier.riseIn(): Modifier {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(260, easing = FastOutSlowInEasing)) }
    return graphicsLayer {
        alpha = appear.value
        translationY = (1f - appear.value) * 14.dp.toPx()
    }
}

/** The current title's artwork, heavily blurred and dimmed, behind the whole app. */
@Composable
fun AmbientBackdrop(url: String, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(url) }
    LaunchedEffect(url) {
        delay(350L) // Holding a D-pad direction should not load every title passed
        shown = url
    }
    val context = LocalContext.current
    Box(modifier) {
        Crossfade(targetState = shown, animationSpec = tween(900), label = "ambient") { artwork ->
            if (artwork.isNotBlank()) {
                AsyncImage(
                    // Tiny on purpose: it is blurred anyway, and Android 11 and older cannot blur at all
                    model = remember(artwork) {
                        ImageRequest.Builder(context).data(artwork).size(96, 54).precision(Precision.INEXACT).build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.42f,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(40.dp),
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to HarborColors.Bg.copy(alpha = 0.35f),
                        1f to HarborColors.Bg.copy(alpha = 0.88f),
                    ),
                ),
        )
    }
}

/** Fade and arrow on the right edge of a row that has more cards. */
@Composable
fun MoreToScrollHint(visible: Boolean, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.CenterEnd) {
        AnimatedVisibility(visible = visible, enter = fadeIn(tween(250)), exit = fadeOut(tween(250))) {
            Box(
                contentAlignment = Alignment.CenterEnd,
                modifier = Modifier
                    .width(76.dp)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, HarborColors.Bg.copy(alpha = 0.92f)))),
            ) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "More",
                    tint = HarborColors.TextPrimary,
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .clip(CircleShape)
                        .background(HarborColors.SurfaceHighlight.copy(alpha = 0.8f))
                        .padding(5.dp)
                        .size(20.dp),
                )
            }
        }
    }
}

/** Bottom-centre message. With [progress] it also shows a ring that fills while a button is held. */
@Composable
fun HintPill(text: String, modifier: Modifier = Modifier, progress: (() -> Float)? = null) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(HarborColors.SurfaceElevated.copy(alpha = 0.92f))
            .border(1.dp, HarborColors.Border, RoundedCornerShape(22.dp))
            .padding(horizontal = 20.dp, vertical = 11.dp),
    ) {
        if (progress != null) {
            val accent = HarborColors.Cyan
            val track = HarborColors.Border
            Canvas(Modifier.size(20.dp)) {
                val stroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(track, radius = size.minDimension / 2f - stroke.width / 2f, style = stroke)
                val inset = stroke.width / 2f
                drawArc(
                    color = accent,
                    startAngle = -90f,
                    sweepAngle = 360f * progress(),
                    useCenter = false,
                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke.width, size.height - stroke.width),
                    style = stroke,
                )
            }
        }
        Text(text, style = MaterialTheme.typography.bodyLarge, color = HarborColors.TextPrimary)
    }
}
