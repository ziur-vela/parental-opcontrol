// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.core

enum class LunaMdBlockKind { PARAGRAPH, HEADING, BULLET, NUMBERED, QUOTE, CODE, TABLE, RULE }

data class LunaMdBlock(
    val kind: LunaMdBlockKind,
    val text: String = "",
    val level: Int = 0,
    val rows: List<List<String>> = emptyList()
)

enum class LunaInlineStyle { PLAIN, BOLD, ITALIC, BOLD_ITALIC, CODE, MATH }

data class LunaInlineToken(val text: String, val style: LunaInlineStyle)

/**
 * Kid-friendly markdown: no clickable links, no code chrome, links become
 * plain labels, and simple LaTeX is turned into readable fractions.
 */
object LunaMarkdown {
    private val headingPattern = Regex("""^(#{1,6})\s+(.*)$""")
    private val bulletPattern = Regex("""^\s*[-*+]\s+(.*)$""")
    private val numberedPattern = Regex("""^\s*\d+[.)]\s+(.*)$""")
    private val rulePattern = Regex("""^\s*(-{3,}|\*{3,}|_{3,})\s*$""")
    private val tableSeparatorPattern = Regex("""^\s*\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)+\|?\s*$""")
    private val fracPattern = Regex("""\\[dt]?frac\{([^{}]+)\}\{([^{}]+)\}""")

    fun parse(markdown: String?): List<LunaMdBlock> {
        val lines = (markdown ?: "").replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<LunaMdBlock>()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val line = raw.trim()
            if (line.isEmpty()) {
                i++
                continue
            }
            if (line.startsWith("```")) {
                val code = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code.add(lines[i])
                    i++
                }
                if (i < lines.size) i++
                blocks.add(LunaMdBlock(LunaMdBlockKind.CODE, code.joinToString("\n")))
                continue
            }
            if (line.startsWith("$$")) {
                val inner = mutableListOf<String>()
                val sameLine = line.removePrefix("$$")
                if (sameLine.trimEnd().endsWith("$$") && sameLine.trim().length > 2) {
                    inner.add(sameLine.trim().removeSuffix("$$"))
                    i++
                } else {
                    if (sameLine.isNotBlank()) inner.add(sameLine)
                    i++
                    while (i < lines.size && !lines[i].trim().endsWith("$$")) {
                        inner.add(lines[i])
                        i++
                    }
                    if (i < lines.size) {
                        inner.add(lines[i].trim().removeSuffix("$$"))
                        i++
                    }
                }
                val math = latexToReadable(inner.joinToString(" "))
                if (math.isNotBlank()) blocks.add(LunaMdBlock(LunaMdBlockKind.PARAGRAPH, math))
                continue
            }
            val heading = headingPattern.matchEntire(line)
            if (heading != null) {
                blocks.add(LunaMdBlock(LunaMdBlockKind.HEADING, heading.groupValues[2], heading.groupValues[1].length))
                i++
                continue
            }
            if (rulePattern.matches(line)) {
                blocks.add(LunaMdBlock(LunaMdBlockKind.RULE))
                i++
                continue
            }
            if (line.contains('|') && i + 1 < lines.size && tableSeparatorPattern.matches(lines[i + 1].trim())) {
                val rows = mutableListOf<List<String>>()
                rows.add(splitRow(line))
                i += 2
                while (i < lines.size && lines[i].contains('|') && lines[i].isNotBlank()) {
                    rows.add(splitRow(lines[i]))
                    i++
                }
                blocks.add(LunaMdBlock(LunaMdBlockKind.TABLE, rows = rows))
                continue
            }
            val bullet = bulletPattern.matchEntire(raw)
            if (bullet != null) {
                blocks.add(LunaMdBlock(LunaMdBlockKind.BULLET, bullet.groupValues[1]))
                i++
                continue
            }
            val numbered = numberedPattern.matchEntire(raw)
            if (numbered != null) {
                blocks.add(LunaMdBlock(LunaMdBlockKind.NUMBERED, numbered.groupValues[1]))
                i++
                continue
            }
            if (line.startsWith(">")) {
                blocks.add(LunaMdBlock(LunaMdBlockKind.QUOTE, line.removePrefix(">").trim()))
                i++
                continue
            }
            val paragraph = mutableListOf<String>()
            paragraph.add(line)
            i++
            while (i < lines.size) {
                val next = lines[i].trim()
                if (next.isEmpty() || next.startsWith("```") || next.startsWith("$$") ||
                    next.startsWith("#") || next.startsWith(">") || bulletPattern.matches(lines[i]) ||
                    numberedPattern.matches(lines[i]) || rulePattern.matches(next)
                ) break
                if (next.contains('|') && i + 1 < lines.size && tableSeparatorPattern.matches(lines[i + 1].trim())) break
                paragraph.add(next)
                i++
            }
            blocks.add(LunaMdBlock(LunaMdBlockKind.PARAGRAPH, paragraph.joinToString(" ")))
        }
        return blocks
    }

    private fun splitRow(line: String): List<String> =
        line.trim().trim('|').split('|').map { it.trim() }

    fun inlineTokens(text: String): List<LunaInlineToken> {
        val tokens = mutableListOf<LunaInlineToken>()
        val plain = StringBuilder()
        fun flushPlain() {
            if (plain.isNotEmpty()) {
                tokens.add(LunaInlineToken(plain.toString(), LunaInlineStyle.PLAIN))
                plain.clear()
            }
        }
        fun emit(value: String, style: LunaInlineStyle) {
            flushPlain()
            if (value.isNotEmpty()) tokens.add(LunaInlineToken(value, style))
        }

        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        emit(text.substring(i + 1, end), LunaInlineStyle.CODE)
                        i = end + 1
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '$' && i + 1 < text.length && text[i + 1] == '$' -> {
                    val end = text.indexOf("$$", i + 2)
                    if (end > i + 2) {
                        emit(latexToReadable(text.substring(i + 2, end)), LunaInlineStyle.MATH)
                        i = end + 2
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '$' -> {
                    val end = text.indexOf('$', i + 1)
                    if (end > i + 1) {
                        emit(latexToReadable(text.substring(i + 1, end)), LunaInlineStyle.MATH)
                        i = end + 1
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '!' && i + 1 < text.length && text[i + 1] == '[' -> {
                    val link = parseLink(text, i + 1)
                    if (link != null) {
                        plain.append(link.first)
                        i = link.second
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '[' -> {
                    val link = parseLink(text, i)
                    if (link != null) {
                        plain.append(link.first)
                        i = link.second
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '<' -> {
                    val end = text.indexOf('>', i + 1)
                    if (end > i + 1) {
                        val inner = text.substring(i + 1, end)
                        if (inner.startsWith("http://") || inner.startsWith("https://") || inner.startsWith("mailto:")) {
                            plain.append(inner)
                            i = end + 1
                        } else {
                            plain.append(c)
                            i++
                        }
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                (c == '*' || c == '_') && i + 2 < text.length && text[i + 1] == c && text[i + 2] == c -> {
                    val marker = "$c$c$c"
                    val end = text.indexOf(marker, i + 3)
                    if (end > i + 3) {
                        emit(cleanInline(text.substring(i + 3, end)), LunaInlineStyle.BOLD_ITALIC)
                        i = end + 3
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                (c == '*' || c == '_') && i + 1 < text.length && text[i + 1] == c -> {
                    val marker = "$c$c"
                    val end = text.indexOf(marker, i + 2)
                    if (end > i + 2) {
                        emit(cleanInline(text.substring(i + 2, end)), LunaInlineStyle.BOLD)
                        i = end + 2
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                c == '*' || c == '_' -> {
                    val end = findItalicEnd(text, i, c)
                    if (end > i + 1) {
                        emit(cleanInline(text.substring(i + 1, end)), LunaInlineStyle.ITALIC)
                        i = end + 1
                    } else {
                        plain.append(c)
                        i++
                    }
                }
                else -> {
                    plain.append(c)
                    i++
                }
            }
        }
        flushPlain()
        return tokens
    }

    fun plainText(text: String?): String =
        inlineTokens(text ?: "").joinToString("") { it.text }

    private fun cleanInline(value: String): String = plainText(value)

    private fun findItalicEnd(text: String, start: Int, marker: Char): Int {
        var i = start + 1
        while (i < text.length) {
            if (text[i] == marker && (i == 0 || text[i - 1] != ' ') && i + 1 < text.length && !text[i + 1].isWhitespace()) {
                return i
            }
            if (text[i] == '\n') return -1
            i++
        }
        return -1
    }

    private fun parseLink(text: String, openIndex: Int): Pair<String, Int>? {
        val close = text.indexOf(']', openIndex + 1)
        if (close <= openIndex + 1) return null
        if (close + 1 >= text.length || text[close + 1] != '(') return null
        val end = text.indexOf(')', close + 2)
        if (end < 0) return null
        return plainText(text.substring(openIndex + 1, close)) to (end + 1)
    }

    fun latexToReadable(latex: String): String {
        var value = latex.trim()
        var guard = 0
        while (guard++ < 12) {
            val next = fracPattern.replace(value) { match ->
                val n = match.groupValues[1].trim()
                val d = match.groupValues[2].trim()
                if (n.all { it.isDigit() } && d.all { it.isDigit() }) "$n/$d" else "($n)/($d)"
            }
            if (next == value) break
            value = next
        }
        value = Regex("""\\sqrt\[[^\]]*\]\{([^{}]+)\}""").replace(value) { "√(${it.groupValues[1]})" }
        value = Regex("""\\sqrt\{([^{}]+)\}""").replace(value) { "√(${it.groupValues[1]})" }
        val replacements = listOf(
            "\\cdot" to "·", "\\times" to "×", "\\div" to "÷", "\\pm" to "±",
            "\\pi" to "π", "\\leq" to "≤", "\\le" to "≤", "\\geq" to "≥", "\\ge" to "≥",
            "\\neq" to "≠", "\\ne" to "≠", "\\approx" to "≈", "\\infty" to "∞",
            "\\to" to "→", "\\degree" to "°", "\\%" to "%"
        )
        for ((from, to) in replacements) value = value.replace(from, to)
        value = Regex("""\\(?:text|mathrm|mathbf|mathit|operatorname)\{([^{}]*)\}""").replace(value) { it.groupValues[1] }
        value = value.replace("\\left", "").replace("\\right", "")
        value = value.replace("\\,", " ").replace("\\;", " ").replace("\\!", "").replace("\\ ", " ")
        value = Regex("""\^\{([^{}]+)\}""").replace(value) { "^(${it.groupValues[1]})" }
        value = value.replace("^2", "²").replace("^3", "³")
        value = Regex("""_\{([^{}]+)\}""").replace(value) { "_${it.groupValues[1]}" }
        value = Regex("""\\([a-zA-Z]+)""").replace(value) { it.groupValues[1] }
        value = value.replace("{", "").replace("}", "").replace("\\", "")
        return value.replace(Regex("""\s+"""), " ").trim()
    }
}
