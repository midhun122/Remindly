package com.midhun.remindly.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.midhun.remindly.ui.theme.DarkBackground
import com.midhun.remindly.ui.theme.Yellow
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The splash draws the wordmark this many times larger than the home header, then shrinks to 1x. */
private const val HERO = 2.25f

private const val WORD = "remindly"

/**
 * Launch animation:
 *  1. "r." pops in at the centre of the screen.
 *  2. r slides left and the dot slides right. The letters e-m-i-n-d-l-y fade/rise in exactly as the
 *     gap between them opens, so a letter is never covered by the r or the dot.
 *  3. The finished word glides and shrinks onto the home screen's own "remindly." header
 *     (same font, same size, same pixel position), then the splash background dissolves.
 *
 * Everything is drawn on one Canvas from measured text geometry, and every animated value is read
 * only in the draw phase, so the animation causes no recomposition.
 *
 * @param onReveal called once the word has landed; the dashboard should become visible NOW
 *                 (it sits under the splash, so nothing shows until the background dissolves).
 * @param onFinished called when the splash is completely gone and can be removed.
 */
@Composable
fun SplashLaunch(onReveal: () -> Unit, onFinished: () -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val base = MaterialTheme.typography.titleLarge
    val systemBars = WindowInsets.systemBars

    // Same style as the home header (titleLarge, ExtraBold, -0.8sp tracking) but HERO times larger.
    val style = remember(base) {
        base.copy(
            fontWeight = FontWeight.ExtraBold,
            fontSize = base.fontSize * HERO,
            lineHeight = base.lineHeight * HERO,
            letterSpacing = (-0.8).sp * HERO,
            color = Color.White
        )
    }
    val geo = remember(style, density) { buildGeometry(measurer, style, density) }

    val enter = remember { Animatable(0f) }      // r pops in
    val dotEnter = remember { Animatable(0f) }   // dot pops in (springy)
    val split = remember { Animatable(0f) }      // r and dot travel apart, letters appear
    val settle = remember { Animatable(0f) }     // word travels + shrinks onto the home header
    val reveal = remember { Animatable(0f) }     // splash background + word dissolve

    LaunchedEffect(Unit) {
        launch { enter.animateTo(1f, tween(450, easing = FastOutSlowInEasing)) }
        launch {
            delay(140)
            dotEnter.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium))
        }
        delay(950) // let the centred "r." be seen before it separates
        split.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        delay(300) // brief hold on the finished word
        settle.animateTo(1f, tween(800, easing = FastOutSlowInEasing))
        onReveal()
        reveal.animateTo(1f, tween(380, easing = LinearEasing))
        onFinished()
    }

    Canvas(modifier = Modifier.fillMaxSize()) {
        val fade = 1f - reveal.value
        drawRect(DarkBackground.copy(alpha = fade))

        val p = split.value
        val q = settle.value

        // Home header position: Scaffold inset + LazyColumn contentPadding (start 20dp, top 12dp).
        val homeX = systemBars.getLeft(this, layoutDirection) + 20.dp.roundToPx()
        val homeY = systemBars.getTop(this) + 12.dp.roundToPx()
        val centreX = (size.width - geo.groupW) / 2f
        val centreY = (size.height - geo.groupH) / 2f

        translate(left = lerp(centreX, homeX.toFloat(), q), top = lerp(centreY, homeY.toFloat(), q)) {
            scale(lerp(1f, 1f / HERO, q), Offset.Zero) {
                // r and dot: pop in around the middle of the "r." pair, then travel apart.
                scale(lerp(0.7f, 1f, enter.value), Offset(geo.groupW / 2f, geo.groupH / 2f)) {
                    drawText(
                        geo.letters[0],
                        color = Color.White.copy(alpha = enter.value * fade),
                        topLeft = Offset(lerp(geo.rStart, 0f, p), 0f)
                    )
                    val dotX = lerp(geo.dotStartX, geo.dotFinalX, p)
                    drawCircle(
                        color = Yellow.copy(alpha = min(1f, dotEnter.value) * fade),
                        radius = geo.dotSize / 2f * max(0f, dotEnter.value),
                        center = Offset(dotX + geo.dotSize / 2f, geo.dotTop + geo.dotSize / 2f)
                    )
                }

                // e-m-i-n-d-l-y: each fades and rises in as the opening gap uncovers its slot,
                // so the word unfolds from the middle outwards.
                for (i in 1 until WORD.length) {
                    val end = geo.uncover[i]
                    val start = max(0.05f, end - 0.30f)
                    val span = max(0.12f, end - start)
                    val t = ((p - start) / span).coerceIn(0f, 1f)
                    if (t > 0f) {
                        val a = t * t * (3f - 2f * t) // smoothstep
                        drawText(
                            geo.letters[i],
                            color = Color.White.copy(alpha = a * fade),
                            topLeft = Offset(geo.lefts[i], (1f - a) * geo.groupH * 0.25f)
                        )
                    }
                }
            }
        }
    }
}

/** Measured layout of the finished word, in "hero" pixels, with the group's top-left as origin. */
private class MarkGeometry(
    val letters: List<TextLayoutResult>, // one layout per character: r, e, m, i, n, d, l, y
    val lefts: FloatArray,               // x of each character inside the finished word
    val uncover: FloatArray,             // split progress at which each letter's slot is fully uncovered
    val rStart: Float,                   // r's x while it sits beside the dot at the centre
    val dotStartX: Float,
    val dotFinalX: Float,
    val dotSize: Float,
    val dotTop: Float,
    val groupW: Float,
    val groupH: Float
)

private fun buildGeometry(measurer: TextMeasurer, style: TextStyle, density: Density): MarkGeometry {
    val full = measurer.measure(WORD, style)
    val letters = WORD.map { measurer.measure(it.toString(), style) }
    val lefts = FloatArray(WORD.length) { full.getBoundingBox(it).left }
    val rights = FloatArray(WORD.length) { full.getBoundingBox(it).right }

    // Same 2dp gap and 6dp dot as the home header, scaled up by HERO.
    val gap = with(density) { 2.dp.roundToPx() } * HERO
    val dot = with(density) { 6.dp.roundToPx() } * HERO
    val wordW = full.size.width.toFloat()
    val dotFinalX = wordW + gap
    val rW = rights[0]

    // "r." centred as a pair, in the same coordinate space as the finished word.
    val rStart = (wordW - rW) / 2f
    val dotStartX = rStart + rW + gap
    val travel = dotFinalX - dotStartX

    val uncover = FloatArray(WORD.length) { i ->
        if (i == 0) {
            0f
        } else {
            val fromR = if (rStart > 0f) (lefts[i] - rW) / rStart else 0f
            val fromDot = if (travel > 0f) (dotFinalX - rights[i]) / travel else 0f
            (1f - min(fromR, fromDot)).coerceIn(0f, 1f)
        }
    }

    // The home header sits the dot's bottom edge on the text baseline.
    val baseline = full.firstBaseline.roundToInt().toFloat()

    return MarkGeometry(
        letters = letters,
        lefts = lefts,
        uncover = uncover,
        rStart = rStart,
        dotStartX = dotStartX,
        dotFinalX = dotFinalX,
        dotSize = dot,
        dotTop = baseline - dot,
        groupW = dotFinalX + dot,
        groupH = full.size.height.toFloat()
    )
}
