// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.opcontrol.parental.R
import net.opcontrol.parental.core.LunaChatPart
import net.opcontrol.parental.core.LunaInlineStyle
import net.opcontrol.parental.core.LunaMarkdown
import net.opcontrol.parental.core.LunaMdBlock
import net.opcontrol.parental.core.LunaMdBlockKind
import net.opcontrol.parental.core.LunaPalette
import net.opcontrol.parental.core.LunaPicture
import net.opcontrol.parental.core.LunaPictureLayout
import net.opcontrol.parental.core.LunaPictures
import net.opcontrol.parental.core.LunaSubjectStyle
import net.opcontrol.parental.net.LunaSourceDto
import net.opcontrol.parental.ui.theme.LunaBodyFont
import net.opcontrol.parental.ui.theme.LunaDisplayFont
import net.opcontrol.parental.ui.theme.lunaColor
import kotlin.math.min
import kotlin.math.sin

@Composable
fun LunaMoonFace(size: Dp, palette: LunaPalette, sleepy: Boolean = false) {
    Canvas(modifier = Modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(color = Color(0xFFF6DC7E), radius = radius, center = center)
        if (palette.key == "gray") {
            drawCircle(color = Color(0xFFE2BD52), radius = radius, center = center, style = Stroke(width = radius * 0.08f))
        }
        drawCircle(Color(0xFFECC964), radius * 0.13f, Offset(center.x - radius * 0.5f, center.y - radius * 0.55f))
        drawCircle(Color(0xFFECC964), radius * 0.08f, Offset(center.x + radius * 0.42f, center.y - radius * 0.38f))
        drawCircle(Color(0xFFE8C35C), radius * 0.15f, Offset(center.x + radius * 0.28f, center.y + radius * 0.36f))
        drawCircle(Color(0xFFECC964), radius * 0.07f, Offset(center.x - radius * 0.55f, center.y + radius * 0.32f))
        val ink = Color(0xFF2B2F3A)
        if (sleepy) {
            val stroke = radius * 0.08f
            drawArc(
                color = ink,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(center.x - radius * 0.42f, center.y - radius * 0.32f),
                size = Size(radius * 0.5f, radius * 0.42f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = ink,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(center.x + radius * 0.02f, center.y - radius * 0.32f),
                size = Size(radius * 0.5f, radius * 0.42f),
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        } else {
            val eyeRectSize = Size(radius * 0.24f, radius * 0.34f)
            drawOval(ink, Offset(center.x - radius * 0.36f, center.y - radius * 0.22f), eyeRectSize)
            drawOval(ink, Offset(center.x + radius * 0.12f, center.y - radius * 0.22f), eyeRectSize)
            drawCircle(Color.White, radius * 0.045f, Offset(center.x - radius * 0.29f, center.y - radius * 0.15f))
            drawCircle(Color.White, radius * 0.045f, Offset(center.x + radius * 0.19f, center.y - radius * 0.15f))
            drawOval(Color(0xB3F0A9A0), Offset(center.x - radius * 0.56f, center.y + radius * 0.12f), Size(radius * 0.24f, radius * 0.14f))
            drawOval(Color(0xB3F0A9A0), Offset(center.x + radius * 0.32f, center.y + radius * 0.12f), Size(radius * 0.24f, radius * 0.14f))
            val mouth = Path().apply {
                moveTo(center.x - radius * 0.34f, center.y + radius * 0.26f)
                quadraticBezierTo(
                    center.x,
                    center.y + radius * 0.56f,
                    center.x + radius * 0.34f,
                    center.y + radius * 0.26f
                )
            }
            drawPath(mouth, color = ink, style = Stroke(width = radius * 0.11f, cap = StrokeCap.Round))
        }
    }
}

@Composable
fun LunaSubjectIcon(subject: String, color: Color, size: Dp = 26.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = w * 0.09f, cap = StrokeCap.Round)
        when (subject) {
            "math" -> {
                drawLine(color, Offset(w * 0.2f, h * 0.3f), Offset(w * 0.8f, h * 0.3f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.5f, h * 0.06f), Offset(w * 0.5f, h * 0.54f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.24f, h * 0.66f), Offset(w * 0.44f, h * 0.94f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.44f, h * 0.66f), Offset(w * 0.24f, h * 0.94f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.62f, h * 0.8f), Offset(w * 0.86f, h * 0.8f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
            }
            "science" -> {
                drawLine(color, Offset(w * 0.34f, h * 0.1f), Offset(w * 0.66f, h * 0.1f), strokeWidth = w * 0.085f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.42f, h * 0.1f), Offset(w * 0.42f, h * 0.4f), strokeWidth = w * 0.075f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.58f, h * 0.1f), Offset(w * 0.58f, h * 0.4f), strokeWidth = w * 0.075f, cap = StrokeCap.Round)
                val flask = Path().apply {
                    moveTo(w * 0.42f, h * 0.4f)
                    lineTo(w * 0.14f, h * 0.86f)
                    lineTo(w * 0.86f, h * 0.86f)
                    lineTo(w * 0.58f, h * 0.4f)
                }
                drawPath(flask, color = color, style = stroke)
                drawLine(color, Offset(w * 0.3f, h * 0.66f), Offset(w * 0.7f, h * 0.66f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
            }
            "history" -> {
                val roof = Path().apply {
                    moveTo(w * 0.12f, h * 0.34f)
                    lineTo(w * 0.5f, h * 0.1f)
                    lineTo(w * 0.88f, h * 0.34f)
                }
                drawPath(roof, color = color, style = stroke)
                drawLine(color, Offset(w * 0.2f, h * 0.88f), Offset(w * 0.8f, h * 0.88f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                for (x in listOf(0.3f, 0.5f, 0.7f)) {
                    drawLine(color, Offset(w * x, h * 0.42f), Offset(w * x, h * 0.8f), strokeWidth = w * 0.07f, cap = StrokeCap.Round)
                }
            }
            "dictionary" -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.14f, h * 0.16f),
                    size = Size(w * 0.48f, h * 0.64f),
                    cornerRadius = CornerRadius(w * 0.06f),
                    style = stroke
                )
                drawLine(color, Offset(w * 0.24f, h * 0.34f), Offset(w * 0.52f, h * 0.34f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
                drawLine(color, Offset(w * 0.24f, h * 0.48f), Offset(w * 0.48f, h * 0.48f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
                drawCircle(color, radius = w * 0.16f, center = Offset(w * 0.68f, h * 0.64f), style = Stroke(width = w * 0.075f))
                drawLine(color, Offset(w * 0.79f, h * 0.75f), Offset(w * 0.9f, h * 0.88f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
            }
            "languages" -> {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(w * 0.1f, h * 0.16f),
                    size = Size(w * 0.8f, h * 0.5f),
                    cornerRadius = CornerRadius(w * 0.1f),
                    style = stroke
                )
                val tail = Path().apply {
                    moveTo(w * 0.3f, h * 0.66f)
                    lineTo(w * 0.24f, h * 0.88f)
                    lineTo(w * 0.48f, h * 0.66f)
                }
                drawPath(tail, color = color, style = stroke)
                drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.32f, h * 0.41f))
                drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.5f, h * 0.41f))
                drawCircle(color, radius = w * 0.045f, center = Offset(w * 0.68f, h * 0.41f))
            }
            else -> {
                drawCircle(color, radius = w * 0.4f, center = Offset(w * 0.5f, h * 0.5f), style = stroke)
                drawArc(
                    color = color,
                    startAngle = 190f,
                    sweepAngle = 150f,
                    useCenter = false,
                    topLeft = Offset(w * 0.34f, h * 0.24f),
                    size = Size(w * 0.32f, h * 0.3f),
                    style = Stroke(width = w * 0.08f, cap = StrokeCap.Round)
                )
                drawLine(color, Offset(w * 0.5f, h * 0.54f), Offset(w * 0.5f, h * 0.64f), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
                drawCircle(color, radius = w * 0.05f, center = Offset(w * 0.5f, h * 0.77f))
            }
        }
    }
}

fun lunaSubjectLabel(subject: String): Int = when (subjectKey(subject)) {
    "Math" -> R.string.luna_subject_math
    "Science" -> R.string.luna_subject_science
    "History" -> R.string.luna_subject_history
    "Dictionary" -> R.string.luna_subject_dictionary
    "Languages" -> R.string.luna_subject_languages
    else -> R.string.luna_subject_curious
}

private fun subjectKey(subject: String): String = when (subject.trim().lowercase()) {
    "math" -> "Math"
    "science" -> "Science"
    "history" -> "History"
    "dictionary" -> "Dictionary"
    "languages" -> "Languages"
    else -> "Curious"
}

@Composable
fun LunaMarkdownText(text: String, palette: LunaPalette, baseColor: Color = palette.text.lunaColor()) {
    val blocks = remember(text) { LunaMarkdown.parse(text) }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        blocks.forEachIndexed { index, block -> LunaMdBlockView(block, index, palette, baseColor) }
    }
}

@Composable
private fun LunaMdBlockView(block: LunaMdBlock, index: Int, palette: LunaPalette, baseColor: Color) {
    when (block.kind) {
        LunaMdBlockKind.HEADING -> {
            val size = when (block.level) {
                1 -> 20.sp
                2 -> 18.sp
                3 -> 16.sp
                else -> 15.sp
            }
            Text(
                text = buildLunaInline(block.text, palette, baseColor),
                fontFamily = LunaDisplayFont,
                fontWeight = FontWeight.Bold,
                fontSize = size,
                color = baseColor,
                lineHeight = size * 1.25f
            )
        }
        LunaMdBlockKind.PARAGRAPH -> Text(
            text = buildLunaInline(block.text, palette, baseColor),
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.5.sp,
            color = baseColor,
            lineHeight = 20.sp
        )
        LunaMdBlockKind.BULLET -> Row(verticalAlignment = Alignment.Top) {
            Text("•", color = palette.accent.lunaColor(), fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(7.dp))
            Text(
                text = buildLunaInline(block.text, palette, baseColor),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.5.sp,
                color = baseColor,
                lineHeight = 20.sp
            )
        }
        LunaMdBlockKind.NUMBERED -> Row(verticalAlignment = Alignment.Top) {
            Text(
                text = "${index + 1}.",
                color = palette.accent.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Bold,
                fontSize = 14.5.sp
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = buildLunaInline(block.text, palette, baseColor),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.5.sp,
                color = baseColor,
                lineHeight = 20.sp
            )
        }
        LunaMdBlockKind.QUOTE -> Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(20.dp)
                    .background(palette.accent.lunaColor(), RoundedCornerShape(2.dp))
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = buildLunaInline(block.text, palette, baseColor),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.Medium,
                fontStyle = FontStyle.Italic,
                fontSize = 14.sp,
                color = palette.muted.lunaColor(),
                lineHeight = 19.sp
            )
        }
        LunaMdBlockKind.CODE -> Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.sunken.lunaColor())
                .padding(10.dp)
        ) {
            Text(
                text = buildLunaInline(block.text, palette, baseColor),
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                color = baseColor,
                lineHeight = 18.sp
            )
        }
        LunaMdBlockKind.TABLE -> LunaTable(block, palette, baseColor)
        LunaMdBlockKind.RULE -> Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.surface2.lunaColor())
        )
    }
}

@Composable
private fun LunaTable(block: LunaMdBlock, palette: LunaPalette, baseColor: Color) {
    val columns = block.rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, palette.surface2.lunaColor(), RoundedCornerShape(8.dp))
    ) {
        block.rows.forEachIndexed { rowIndex, row ->
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until columns) {
                    val cell = row.getOrElse(col) { "" }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .background(if (rowIndex == 0) palette.surface2.lunaColor() else Color.Transparent)
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = buildLunaInline(cell, palette, baseColor),
                            fontFamily = LunaBodyFont,
                            fontWeight = if (rowIndex == 0) FontWeight.Bold else FontWeight.SemiBold,
                            fontSize = 12.sp,
                            color = baseColor,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

fun buildLunaInline(
    text: String,
    palette: LunaPalette,
    baseColor: Color = palette.text.lunaColor()
): AnnotatedString = buildAnnotatedString {
    val tokens = LunaMarkdown.inlineTokens(text)
    for (token in tokens) {
        when (token.style) {
            LunaInlineStyle.PLAIN -> withStyle(SpanStyle(color = baseColor)) { append(token.text) }
            LunaInlineStyle.BOLD -> withStyle(SpanStyle(color = baseColor, fontWeight = FontWeight.Bold)) { append(token.text) }
            LunaInlineStyle.ITALIC -> withStyle(SpanStyle(color = baseColor, fontStyle = FontStyle.Italic)) { append(token.text) }
            LunaInlineStyle.BOLD_ITALIC -> withStyle(
                SpanStyle(color = baseColor, fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)
            ) { append(token.text) }
            LunaInlineStyle.CODE -> withStyle(
                SpanStyle(
                    color = baseColor,
                    fontFamily = FontFamily.Monospace,
                    background = palette.surface2.lunaColor(),
                    fontSize = 13.sp
                )
            ) { append(token.text) }
            LunaInlineStyle.MATH -> withStyle(
                SpanStyle(color = palette.accent.lunaColor(), fontWeight = FontWeight.SemiBold)
            ) { append(token.text) }
        }
    }
}

@Composable
fun LunaRichContent(text: String, palette: LunaPalette, subject: String) {
    val parts = remember(text) { LunaPictures.split(text) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEach { part ->
            when (part) {
                is LunaChatPart.Picture -> LunaPictureView(part.picture, palette, palette.subject(subject))
                is LunaChatPart.Text -> if (part.text.isNotBlank()) LunaMarkdownText(part.text, palette)
            }
        }
    }
}

@Composable
fun LunaPictureView(picture: LunaPicture, palette: LunaPalette, style: LunaSubjectStyle) {
    val layout = remember(picture) { LunaPictures.layout(picture) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Canvas(
            modifier = Modifier
                .widthIn(max = 300.dp)
                .fillMaxWidth()
                .aspectRatio((layout.width / layout.height).toFloat().coerceAtLeast(0.1f))
        ) {
            drawLunaPicture(layout, palette, style)
        }
        val terms = fractionPairs(layout.captionLatex)
        val answer = layout.answerLatex?.let { fractionPairs(it).firstOrNull() }
        if (terms.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                terms.forEachIndexed { index, fraction ->
                    if (index > 0) {
                        Text(
                            text = "+",
                            color = palette.text.lunaColor(),
                            fontFamily = LunaBodyFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    LunaFractionView(fraction.first, fraction.second, palette.text.lunaColor())
                }
                if (answer != null) {
                    Text(
                        text = "=",
                        color = palette.text.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                    Spacer(Modifier.width(6.dp))
                    LunaFractionView(answer.first, answer.second, palette.success.lunaColor())
                }
            }
        }
    }
}

@Composable
private fun LunaFractionView(numerator: Int, denominator: Int, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = numerator.toString(),
            color = color,
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp
        )
        Box(
            Modifier
                .width(22.dp)
                .height(2.dp)
                .background(color, RoundedCornerShape(1.dp))
        )
        Text(
            text = denominator.toString(),
            color = color,
            fontFamily = LunaBodyFont,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp
        )
    }
}

private fun fractionPairs(latex: String?): List<Pair<Int, Int>> {
    if (latex.isNullOrBlank()) return emptyList()
    return Regex("""\\frac\{(\d+)\}\{(\d+)\}""").findAll(latex).mapNotNull { match ->
        val n = match.groupValues[1].toIntOrNull()
        val d = match.groupValues[2].toIntOrNull()
        if (n != null && d != null) n to d else null
    }.toList()
}

private fun DrawScope.drawLunaPicture(layout: LunaPictureLayout, palette: LunaPalette, style: LunaSubjectStyle) {
    if (layout.width <= 0 || layout.height <= 0) return
    val sx = size.width / layout.width.toFloat()
    val sy = size.height / layout.height.toFloat()
    val scale = min(sx, sy)
    val offsetX = (size.width - layout.width.toFloat() * scale) / 2f
    val offsetY = (size.height - layout.height.toFloat() * scale) / 2f
    fun x(value: Double) = offsetX + value.toFloat() * scale
    fun y(value: Double) = offsetY + value.toFloat() * scale
    fun w(value: Double) = value.toFloat() * scale
    fun h(value: Double) = value.toFloat() * scale

    for (shape in layout.shapes) {
        when (shape.kind) {
            "bar" -> {
                val fill = when (shape.colorRole) {
                    "term1" -> style.dot
                    "term2" -> palette.accent
                    else -> palette.sunken
                }
                val strokeColor = if (shape.colorRole == "answer-outline") palette.success else style.shadow
                val rectSize = Size(w(shape.width), h(shape.height))
                val topLeft = Offset(x(shape.x), y(shape.y))
                val corner = CornerRadius((12f * scale).coerceAtLeast(2f))
                drawRoundRect(
                    color = Color(fill),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = corner
                )
                drawRoundRect(
                    color = Color(strokeColor),
                    topLeft = topLeft,
                    size = rectSize,
                    cornerRadius = corner,
                    style = Stroke(width = (if (shape.colorRole == "answer-outline") 3f else 2.5f) * scale)
                )
            }
            "bar-divider" -> drawRect(
                color = Color(style.shadow),
                topLeft = Offset(x(shape.x) - w(shape.width) / 2f, y(shape.y)),
                size = Size(w(shape.width).coerceAtLeast(1f), h(shape.height))
            )
            "pie" -> {
                val center = Offset(x(shape.x + shape.width / 2), y(shape.y + shape.height / 2))
                val radius = w(shape.width) / 2f
                drawCircle(color = Color(palette.sunken), radius = radius, center = center)
                drawCircle(
                    color = Color(style.shadow),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 2.5f * scale)
                )
            }
            "pie-slice" -> {
                val center = Offset(x(shape.x), y(shape.y))
                val radius = w(shape.width) / 2f - 2f * scale
                val rect = Rect(center.x - radius, center.y - radius, center.x + radius, center.y + radius)
                val path = Path().apply {
                    moveTo(center.x, center.y)
                    arcTo(rect, shape.startAngle.toFloat(), (shape.endAngle - shape.startAngle).toFloat(), false)
                    close()
                }
                drawPath(path, color = Color(if (shape.colorRole == "term1") style.dot else palette.sunken))
                drawPath(path, color = Color(style.shadow), style = Stroke(width = 1.5f * scale))
            }
            "topping" -> drawCircle(
                color = Color(0xD2FFF6C8),
                radius = w(shape.width) / 2f,
                center = Offset(x(shape.x + shape.width / 2), y(shape.y + shape.height / 2))
            )
            "line" -> drawRoundRect(
                color = Color(palette.success),
                topLeft = Offset(x(shape.x), y(shape.y)),
                size = Size(w(shape.width), h(shape.height).coerceAtLeast(2f)),
                cornerRadius = CornerRadius(2f * scale)
            )
            "line-mark" -> drawRoundRect(
                color = Color(style.dot),
                topLeft = Offset(x(shape.x) - 2f * scale, y(shape.y)),
                size = Size(w(shape.width).coerceAtLeast(2f), h(shape.height)),
                cornerRadius = CornerRadius(2f * scale)
            )
        }
    }
}

@Composable
fun LunaWaitingBubble(palette: LunaPalette, searching: Boolean, animate: Boolean) {
    val label = stringResourceCompat(
        if (searching) R.string.luna_chat_investigating else R.string.luna_chat_thinking
    )
    if (animate) {
        val transition = rememberInfiniteTransition(label = "luna-wait")
        val time by transition.animateFloat(
            initialValue = 0f,
            targetValue = 2.4f,
            animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
            label = "luna-wait-time"
        )
        LunaWaitingRow(palette, label, searching, time)
    } else {
        LunaWaitingRow(palette, label, searching, 0f)
    }
}

@Composable
private fun LunaWaitingRow(palette: LunaPalette, label: String, searching: Boolean, time: Float) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(palette.lunaBubble.lunaColor())
            .border(1.dp, palette.lunaBubbleBorder.lunaColor(), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color(0xFFF6DC7E))
        ) {
            Canvas(modifier = Modifier.size(28.dp)) {
                val phase = (time / 2.4f) % 1f
                val offset = if (phase < 0.5f) -28f + 56f * (phase / 0.5f) else 28f - 56f * ((phase - 0.5f) / 0.5f)
                drawCircle(
                    color = if (palette.key == "gray") Color(0xFFD0D4DD) else Color(0xFF3A2F7A),
                    radius = size.minDimension / 2f,
                    center = Offset(size.width / 2f + offset * density, size.height / 2f)
                )
                if (searching) {
                    drawCircle(
                        color = Color(0xFF3D8BFF),
                        radius = 4f * density,
                        center = Offset(size.width * 0.72f, size.height * 0.7f),
                        style = Stroke(width = 1.6f * density)
                    )
                    drawLine(
                        color = Color(0xFF1F6FD1),
                        start = Offset(size.width * 0.82f, size.height * 0.82f),
                        end = Offset(size.width * 0.94f, size.height * 0.94f),
                        strokeWidth = 2f * density,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            label.forEachIndexed { index, letter ->
                val wave = if (time > 0f) {
                    val value = 0.5f + 0.5f * sin((time * 2f * Math.PI / 1.6f) - index * 0.13f).toFloat()
                    value
                } else 1f
                Text(
                    text = letter.toString(),
                    color = palette.text.lunaColor().copy(alpha = (0.45f + 0.55f * wave).coerceIn(0f, 1f)),
                    fontFamily = LunaBodyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = (2f * wave).dp)
                )
            }
        }
    }
}

@Composable
fun LunaSourcesRow(sources: List<LunaSourceDto>, palette: LunaPalette) {
    val context = LocalContext.current
    val visible = remember(sources) {
        sources.take(3).filter { it.url.startsWith("http://") || it.url.startsWith("https://") }
    }
    if (visible.isEmpty()) return
    val header = stringResourceCompat(R.string.luna_chat_sources_title_count, visible.size)
    run {
        var expanded by remember(visible) { mutableStateOf(false) }
        Column(modifier = Modifier.padding(start = 40.dp, top = 2.dp)) {
            Text(
                text = "$header ${if (expanded) "▾" else "▸"}",
                color = palette.muted.lunaColor(),
                fontFamily = LunaBodyFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp,
                modifier = Modifier
                    .clickable { expanded = !expanded }
                    .padding(vertical = 3.dp)
            )
            if (expanded) {
                visible.forEach { source ->
                    val label = source.title.ifBlank { source.site }.ifBlank { source.url }
                    Text(
                        text = label,
                        color = if (palette.key == "gray") palette.text.lunaColor() else palette.accent.lunaColor(),
                        fontFamily = LunaBodyFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        modifier = Modifier
                            .clickable {
                                try {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(source.url)
                                        )
                                    )
                                } catch (_: Exception) {
                                }
                            }
                            .padding(vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun LunaMicIcon(color: Color, size: Dp = 22.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.35f, h * 0.08f),
            size = Size(w * 0.3f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.15f)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.2f, h * 0.28f),
            size = Size(w * 0.6f, h * 0.5f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(color, Offset(w * 0.5f, h * 0.78f), Offset(w * 0.5f, h * 0.92f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.34f, h * 0.92f), Offset(w * 0.66f, h * 0.92f), strokeWidth = stroke, cap = StrokeCap.Round)
    }
}

@Composable
fun LunaThemeToggle(palette: LunaPalette, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface.lunaColor())
            .border(2.dp, palette.surface2.lunaColor(), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = "theme" },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "◐",
            color = palette.text.lunaColor(),
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun LunaIconBox(palette: LunaPalette, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.surface.lunaColor())
            .border(2.dp, palette.surface2.lunaColor(), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun LunaCloseGlyph(color: Color, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val s = w * 0.09f
        drawLine(color, Offset(w * 0.2f, w * 0.2f), Offset(w * 0.8f, w * 0.8f), strokeWidth = s, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.8f, w * 0.2f), Offset(w * 0.2f, w * 0.8f), strokeWidth = s, cap = StrokeCap.Round)
    }
}

@Composable
fun LunaBackGlyph(color: Color, size: Dp = 20.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val s = w * 0.1f
        drawLine(color, Offset(w * 0.62f, w * 0.16f), Offset(w * 0.32f, w * 0.5f), strokeWidth = s, cap = StrokeCap.Round)
        drawLine(color, Offset(w * 0.32f, w * 0.5f), Offset(w * 0.62f, w * 0.84f), strokeWidth = s, cap = StrokeCap.Round)
    }
}

@Composable
fun LunaBackdrop(palette: LunaPalette) {
    Canvas(modifier = Modifier.fillMaxWidth().height(300.dp)) {
        if (palette.key == "night") {
            val stars = listOf(
                0.08f to 0.12f, 0.24f to 0.08f, 0.41f to 0.2f, 0.63f to 0.1f, 0.82f to 0.22f,
                0.14f to 0.42f, 0.36f to 0.36f, 0.55f to 0.48f, 0.76f to 0.4f, 0.92f to 0.52f,
                0.05f to 0.68f, 0.28f to 0.62f, 0.7f to 0.66f, 0.9f to 0.74f
            )
            stars.forEachIndexed { index, (x, y) ->
                drawCircle(
                    color = if (index % 4 == 0) Color(0xFFFFF6C8) else Color(0xFFD9D2FF),
                    radius = if (index % 5 == 0) 2.2f * density else 1.4f * density,
                    center = Offset(size.width * x, size.height * y),
                    alpha = if (index % 3 == 0) 0.75f else 0.4f
                )
            }
        } else {
            drawCircle(Color(0xFFE2E5EB), radius = 34f * density, center = Offset(size.width * 0.86f, size.height * 0.16f), alpha = 0.7f)
            drawCircle(Color(0xFFE2E5EB), radius = 14f * density, center = Offset(size.width * 0.74f, size.height * 0.3f), alpha = 0.6f)
        }
    }
}
