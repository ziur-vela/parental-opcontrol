// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

import kotlin.math.max
import kotlin.math.min

data class LunaFraction(val numerator: Int, val denominator: Int)

enum class LunaPictureKind { BAR, BARS, PIE, LINE }

data class LunaPicture(
    val kind: LunaPictureKind,
    val terms: List<LunaFraction>,
    val answer: LunaFraction?,
    val captionLatex: String,
    val answerLatex: String?
)

sealed interface LunaChatPart {
    data class Text(val text: String) : LunaChatPart
    data class Picture(val picture: LunaPicture) : LunaChatPart
}

data class LunaPictureShape(
    val kind: String,
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val colorRole: String,
    val filled: Boolean,
    val startAngle: Double = 0.0,
    val endAngle: Double = 0.0
)

data class LunaPictureLayout(
    val width: Double,
    val height: Double,
    val shapes: List<LunaPictureShape>,
    val captionLatex: String,
    val answerLatex: String?
)

/** Port of Windows LunaPictures.cs: fraction pictures embedded in Luna replies. */
object LunaPictures {
    const val MAX_DENOMINATOR = 12
    const val BAR_WIDTH = 300.0
    const val BAR_HEIGHT = 54.0
    const val BAR_GAP = 10.0
    const val PIE_SIZE = 120.0
    const val LINE_WIDTH = 300.0
    const val LINE_HEIGHT = 54.0

    private val tagPattern = Regex("""\[\[([^\[\]\r\n]{1,80})\]\]""")
    private val barPattern = Regex("""^bar\s+(\d+)\s*/\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val barsPattern = Regex("""^bars\s+(\d+)\s*/\s*(\d+)\s*\+\s*(\d+)\s*/\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val piePattern = Regex("""^pie\s+(\d+)\s*/\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val linePattern = Regex("""^line\s+(\d+)\s*/\s*(\d+)$""", RegexOption.IGNORE_CASE)
    private val numberPairPattern = Regex("""(\d+)\s*/\s*(\d+)""")

    fun split(markdown: String?): List<LunaChatPart> {
        val parts = mutableListOf<LunaChatPart>()
        val text = markdown ?: ""
        var position = 0
        for (match in tagPattern.findAll(text)) {
            if (match.range.first > position) addText(parts, text.substring(position, match.range.first))
            val inner = match.groupValues[1]
            val picture = parse(inner)
            if (picture != null) parts.add(LunaChatPart.Picture(picture))
            else addText(parts, fallbackText(inner))
            position = match.range.last + 1
        }
        if (position < text.length) addText(parts, text.substring(position))
        if (parts.isEmpty()) parts.add(LunaChatPart.Text(""))
        return parts
    }

    fun hasPictures(text: String?): Boolean = split(text).any { it is LunaChatPart.Picture }

    fun parse(inner: String): LunaPicture? {
        val value = inner.trim()
        barPattern.matchEntire(value)?.let { match ->
            val n = match.groupValues[1].toIntOrNull() ?: return null
            val d = match.groupValues[2].toIntOrNull() ?: return null
            if (!validDenominator(d) || n < 0 || n > d * 2) return null
            return LunaPicture(LunaPictureKind.BAR, listOf(LunaFraction(n, d)), null, fractionLatex(n, d), null)
        }
        barsPattern.matchEntire(value)?.let { match ->
            val a = match.groupValues[1].toIntOrNull() ?: return null
            val b = match.groupValues[2].toIntOrNull() ?: return null
            val c = match.groupValues[3].toIntOrNull() ?: return null
            val d = match.groupValues[4].toIntOrNull() ?: return null
            if (!validDenominator(b) || !validDenominator(d) || b != d) return null
            if (a < 0 || c < 0 || a > b || c > b || a + c > b) return null
            val answer = LunaFraction(a + c, b)
            return LunaPicture(
                LunaPictureKind.BARS,
                listOf(LunaFraction(a, b), LunaFraction(c, b)),
                answer,
                "${fractionLatex(a, b)} + ${fractionLatex(c, b)}",
                fractionLatex(answer.numerator, answer.denominator)
            )
        }
        piePattern.matchEntire(value)?.let { match ->
            val n = match.groupValues[1].toIntOrNull() ?: return null
            val d = match.groupValues[2].toIntOrNull() ?: return null
            if (!validDenominator(d) || n < 0 || n > d) return null
            return LunaPicture(LunaPictureKind.PIE, listOf(LunaFraction(n, d)), null, fractionLatex(n, d), null)
        }
        linePattern.matchEntire(value)?.let { match ->
            val n = match.groupValues[1].toIntOrNull() ?: return null
            val d = match.groupValues[2].toIntOrNull() ?: return null
            if (!validDenominator(d) || n < 0 || n > d) return null
            return LunaPicture(LunaPictureKind.LINE, listOf(LunaFraction(n, d)), null, fractionLatex(n, d), null)
        }
        return null
    }

    fun fallbackText(inner: String): String {
        val pairs = numberPairPattern.findAll(inner).toList()
        if (pairs.isNotEmpty()) {
            val latex = mutableListOf<String>()
            for (pair in pairs) {
                val n = pair.groupValues[1].toIntOrNull() ?: break
                val d = pair.groupValues[2].toIntOrNull() ?: break
                latex.add(fractionLatex(n, d))
            }
            if (latex.isNotEmpty()) return "$" + latex.joinToString(" + ") + "$"
        }
        return "[[$inner]]"
    }

    fun fractionLatex(numerator: Int, denominator: Int): String = "\\frac{$numerator}{$denominator}"

    fun layout(picture: LunaPicture): LunaPictureLayout = when (picture.kind) {
        LunaPictureKind.BAR -> layoutBar(picture)
        LunaPictureKind.BARS -> layoutBars(picture)
        LunaPictureKind.PIE -> layoutPie(picture)
        LunaPictureKind.LINE -> layoutLine(picture)
    }

    private fun layoutBar(picture: LunaPicture): LunaPictureLayout {
        val term = picture.terms[0]
        val shapes = mutableListOf<LunaPictureShape>()
        val bars = if (term.numerator > term.denominator) 2 else 1
        for (i in 0 until bars) {
            val filled = if (i == 0) min(term.numerator, term.denominator)
            else max(0, term.numerator - term.denominator)
            val y = i * (BAR_HEIGHT + BAR_GAP)
            shapes.add(LunaPictureShape("bar", 0.0, y, BAR_WIDTH, BAR_HEIGHT, "empty", false))
            if (filled > 0) {
                shapes.add(
                    LunaPictureShape(
                        "bar", 0.0, y, BAR_WIDTH * filled / term.denominator,
                        BAR_HEIGHT, "term1", true
                    )
                )
            }
            addBarDividers(shapes, 0.0, y, BAR_WIDTH, BAR_HEIGHT, term.denominator)
        }
        return LunaPictureLayout(
            BAR_WIDTH,
            bars * BAR_HEIGHT + (bars - 1) * BAR_GAP,
            shapes,
            picture.captionLatex,
            picture.answerLatex
        )
    }

    private fun layoutBars(picture: LunaPicture): LunaPictureLayout {
        val term1 = picture.terms[0]
        val term2 = picture.terms[1]
        val shapes = mutableListOf<LunaPictureShape>()
        for (i in 0..1) {
            val term = picture.terms[i]
            val y = i * (BAR_HEIGHT + BAR_GAP)
            shapes.add(LunaPictureShape("bar", 0.0, y, BAR_WIDTH, BAR_HEIGHT, "empty", false))
            if (term.numerator > 0) {
                shapes.add(
                    LunaPictureShape(
                        "bar", 0.0, y, BAR_WIDTH * term.numerator / term.denominator,
                        BAR_HEIGHT, if (i == 0) "term1" else "term2", true
                    )
                )
            }
            addBarDividers(shapes, 0.0, y, BAR_WIDTH, BAR_HEIGHT, term.denominator)
        }
        val answerY = 2 * (BAR_HEIGHT + BAR_GAP)
        shapes.add(LunaPictureShape("bar", 0.0, answerY, BAR_WIDTH, BAR_HEIGHT, "answer-outline", false))
        var x = 0.0
        val width1 = BAR_WIDTH * term1.numerator / term1.denominator
        val width2 = BAR_WIDTH * term2.numerator / term2.denominator
        if (width1 > 0) shapes.add(LunaPictureShape("bar", x, answerY, width1, BAR_HEIGHT, "term1", true))
        x += width1
        if (width2 > 0) shapes.add(LunaPictureShape("bar", x, answerY, width2, BAR_HEIGHT, "term2", true))
        addBarDividers(shapes, 0.0, answerY, BAR_WIDTH, BAR_HEIGHT, term1.denominator)
        return LunaPictureLayout(
            BAR_WIDTH,
            answerY + BAR_HEIGHT,
            shapes,
            picture.captionLatex,
            picture.answerLatex
        )
    }

    private fun layoutPie(picture: LunaPicture): LunaPictureLayout {
        val term = picture.terms[0]
        val shapes = mutableListOf(
            LunaPictureShape("pie", 0.0, 0.0, PIE_SIZE, PIE_SIZE, "empty", false)
        )
        val sweep = 360.0 / term.denominator
        for (i in 0 until term.denominator) {
            val filled = i < term.numerator
            shapes.add(
                LunaPictureShape(
                    "pie-slice", PIE_SIZE / 2, PIE_SIZE / 2, PIE_SIZE, PIE_SIZE,
                    if (filled) "term1" else "empty", filled,
                    -90 + i * sweep, -90 + (i + 1) * sweep
                )
            )
        }
        for (i in 0 until min(term.numerator, 3)) {
            shapes.add(LunaPictureShape("topping", 38.0 + i * 22, 44.0 + (i % 2) * 18, 6.0, 6.0, "topping", true))
        }
        return LunaPictureLayout(PIE_SIZE, PIE_SIZE, shapes, picture.captionLatex, picture.answerLatex)
    }

    private fun layoutLine(picture: LunaPicture): LunaPictureLayout {
        val term = picture.terms[0]
        val shapes = listOf(
            LunaPictureShape("line", 0.0, LINE_HEIGHT / 2, LINE_WIDTH, 3.0, "answer-outline", true),
            LunaPictureShape(
                "line-mark", LINE_WIDTH * term.numerator / term.denominator, 10.0, 4.0,
                LINE_HEIGHT - 20, "term1", true
            )
        )
        return LunaPictureLayout(LINE_WIDTH, LINE_HEIGHT, shapes, picture.captionLatex, picture.answerLatex)
    }

    private fun addBarDividers(
        shapes: MutableList<LunaPictureShape>,
        x: Double,
        y: Double,
        width: Double,
        height: Double,
        denominator: Int
    ) {
        for (piece in 1 until denominator) {
            shapes.add(
                LunaPictureShape("bar-divider", x + width * piece / denominator, y, 1.5, height, "divider", true)
            )
        }
    }

    private fun validDenominator(d: Int): Boolean = d in 1..MAX_DENOMINATOR

    private fun addText(parts: MutableList<LunaChatPart>, text: String) {
        if (text.isEmpty()) return
        val last = parts.lastOrNull()
        if (last is LunaChatPart.Text) {
            parts[parts.lastIndex] = LunaChatPart.Text(last.text + text)
        } else {
            parts.add(LunaChatPart.Text(text))
        }
    }
}
