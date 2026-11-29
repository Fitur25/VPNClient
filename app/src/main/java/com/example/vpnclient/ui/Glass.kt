package com.example.vpnclient.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
fun GlassBackground(content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "bg")
    val a by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(14000, easing = LinearEasing),
            RepeatMode.Reverse
        ),
        label = "a"
    )
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val w = size.width
                val h = size.height
                drawRect(Brush.verticalGradient(listOf(Color(0xFF0B0B1A), Color(0xFF05060C))))
                fun blob(c: Color, cx: Float, cy: Float, r: Float) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(c, Color.Transparent),
                            center = Offset(cx, cy),
                            radius = r
                        ),
                        radius = r,
                        center = Offset(cx, cy)
                    )
                }
                blob(Color(0x887C4DFF), w * (0.15f + 0.5f * a), h * 0.18f, w * 0.75f)
                blob(Color(0x7700C2FF), w * (0.9f - 0.5f * a), h * 0.55f, w * 0.8f)
                blob(Color(0x66FF4D9D), w * (0.3f + 0.3f * a), h * (0.95f - 0.2f * a), w * 0.75f)
            },
        content = content
    )
}

@Composable
fun Glass(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(28.dp),
    selected: Boolean = false,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val fill = if (selected)
        Brush.linearGradient(listOf(Color(0x449C7CFF), Color(0x1A5EC8FF)))
    else
        Brush.linearGradient(listOf(Color(0x2AFFFFFF), Color(0x0DFFFFFF)))
    val edge = Brush.linearGradient(
        listOf(
            Color.White.copy(if (selected) 0.9f else 0.55f),
            Color.White.copy(0.06f),
            Color.White.copy(0.28f)
        )
    )
    var m = modifier.clip(shape).background(fill).border(1.dp, edge, shape)
    if (onClick != null) m = m.clickable(onClick = onClick)
    Box(m, content = content)
}

@Composable
fun Orb(onClick: () -> Unit) {
    val t = rememberInfiniteTransition(label = "orb")
    val p by t.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3000, easing = LinearEasing)),
        label = "p"
    )
    Box(Modifier.size(230.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            for (i in 0..1) {
                val q = (p + i * 0.5f) % 1f
                drawCircle(
                    color = Color(0xFF9C8CFF).copy(alpha = (1f - q) * 0.4f),
                    radius = r * (0.6f + 0.4f * q),
                    style = Stroke(2.dp.toPx())
                )
            }
        }
        Glass(Modifier.size(150.dp), shape = CircleShape, onClick = onClick) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(56.dp)) {
                    val s = 4.dp.toPx()
                    drawArc(
                        color = Color.White,
                        startAngle = -55f,
                        sweepAngle = 290f,
                        useCenter = false,
                        topLeft = Offset(s, s),
                        size = Size(size.width - 2 * s, size.height - 2 * s),
                        style = Stroke(s, cap = StrokeCap.Round)
                    )
                    drawLine(
                        color = Color.White,
                        start = Offset(size.width / 2, s),
                        end = Offset(size.width / 2, size.height * 0.45f),
                        strokeWidth = s,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
