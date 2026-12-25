package com.leilei.vocabulary.shortcut

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions

data class ScreenToken(
    val id: Int,
    val text: String,
    val trailingPunct: String = "",
    val box: Rect,
    val lineIndex: Int = 0
)

data class ScreenCaptureResult(
    val bitmap: Bitmap,
    val tokens: List<ScreenToken>,
    val fullText: String
)

object ScreenCaptureHolder {
    private val lock = Any()
    private var pending: ScreenCaptureResult? = null

    fun store(result: ScreenCaptureResult) {
        synchronized(lock) {
            val old = pending
            pending = result
            if (old != null && old.bitmap !== result.bitmap && !old.bitmap.isRecycled) {
                old.bitmap.recycle()
            }
        }
    }

    fun consume(): ScreenCaptureResult? {
        synchronized(lock) {
            val current = pending
            pending = null
            return current
        }
    }
}

private val wordSpanRegex = Regex("[A-Za-z0-9]+(?:['’\\-][A-Za-z0-9]+)*")
private val englishWord = Regex("[A-Za-z]+(?:['-][A-Za-z]+)*")
private const val sentencePunctChars = ",.!?;:"

internal fun screenWords(text: String): List<String> =
    englishWord.findAll(text.replace('’', '\''))
        .map { it.value }
        .distinctBy { it.lowercase() }
        .toList()

internal fun cleanTokenText(raw: String): String =
    raw.replace('’', '\'')
        .trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }

internal fun joinSelectedTokens(tokens: List<ScreenToken>, selectedIds: Set<Int>): String {
    if (selectedIds.isEmpty()) return ""
    val ordered = tokens
        .filter { it.id in selectedIds }
        .sortedWith(compareBy<ScreenToken> { it.lineIndex }.thenBy { it.box.left })
    if (ordered.isEmpty()) return ""
    if (ordered.size == 1) return ordered[0].text

    val sb = StringBuilder()
    for ((idx, token) in ordered.withIndex()) {
        if (idx > 0) sb.append(' ')
        sb.append(token.text)
        val isLast = idx == ordered.lastIndex
        if (token.trailingPunct.isNotEmpty()) {
            val next = ordered.getOrNull(idx + 1)
            val adjacentInLine = next != null &&
                next.lineIndex == token.lineIndex &&
                next.id == token.id + 1
            if (adjacentInLine || (isLast && (token.trailingPunct == "?" || token.trailingPunct == "!"))) {
                sb.append(token.trailingPunct)
            }
        }
    }
    return sb.toString().trim()
}

object OcrProcessor {
    fun recognize(bitmap: Bitmap, onResult: (ScreenCaptureResult?, String?) -> Unit) {
        val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
        recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
            recognizer.close()
            if (!task.isSuccessful) {
                bitmap.recycle()
                onResult(null, "文字识别失败，请重试")
                return@addOnCompleteListener
            }
            val visionText = task.result
            val tokens = extractTokens(visionText)
            val fullText = visionText.text.trim()
            if (tokens.isEmpty() && fullText.isEmpty()) {
                bitmap.recycle()
                onResult(null, "未识别到页面文字，部分应用可能开启了防截屏保护")
            } else {
                onResult(
                    ScreenCaptureResult(
                        bitmap = bitmap,
                        tokens = tokens,
                        fullText = fullText
                    ),
                    null
                )
            }
        }
    }

    private fun extractTokens(visionText: Text): List<ScreenToken> {
        val rawLines = visionText.textBlocks
            .flatMap { it.lines }
            .filter { it.boundingBox != null }

        if (rawLines.isEmpty()) return emptyList()

        // Group and sort lines top-to-bottom, left-to-right so reading order is stable
        val sortedByTop = rawLines.sortedBy { it.boundingBox!!.centerY() }
        val visualRows = mutableListOf<MutableList<Text.Line>>()
        for (line in sortedByTop) {
            val box = line.boundingBox!!
            val row = visualRows.lastOrNull { existingRow ->
                val ref = existingRow.first().boundingBox!!
                val tolerance = (minOf(ref.height(), box.height()) * 0.55f).coerceAtLeast(10f)
                kotlin.math.abs(ref.centerY() - box.centerY()) <= tolerance
            }
            if (row != null) {
                row.add(line)
            } else {
                visualRows.add(mutableListOf(line))
            }
        }

        val tokens = mutableListOf<ScreenToken>()
        var nextId = 0

        visualRows.forEachIndexed { rowIndex, rowLines ->
            rowLines.sortBy { it.boundingBox!!.left }
            val rowHasLatin = rowLines.any { line -> line.text.any { ch -> ch in 'A'..'Z' || ch in 'a'..'z' } }

            for (line in rowLines) {
                val elements = line.elements
                    .filter { it.boundingBox != null }
                    .sortedBy { it.boundingBox!!.left }

                for (element in elements) {
                    val eBox = element.boundingBox ?: continue
                    val charBoxes = buildCharBoxes(element, eBox)
                    if (charBoxes.isEmpty()) continue

                    val rawStr = buildString(charBoxes.size) {
                        charBoxes.forEach { append(it.first) }
                    }

                    for (match in wordSpanRegex.findAll(rawStr)) {
                        val rawWord = match.value.replace('’', '\'')
                        val hasAsciiLetter = rawWord.any { it in 'A'..'Z' || it in 'a'..'z' }
                        if (!hasAsciiLetter && !rowHasLatin) continue

                        val unionBox = Rect(charBoxes[match.range.first].second)
                        for (i in (match.range.first + 1)..match.range.last) {
                            unionBox.union(charBoxes[i].second)
                        }
                        if (unionBox.width() <= 2 || unionBox.height() <= 4) continue

                        val nextChar = charBoxes.getOrNull(match.range.last + 1)?.first
                        val punct = if (nextChar != null && nextChar in sentencePunctChars) {
                            nextChar.toString()
                        } else {
                            ""
                        }

                        tokens.add(
                            ScreenToken(
                                id = nextId++,
                                text = rawWord,
                                trailingPunct = punct,
                                box = unionBox,
                                lineIndex = rowIndex
                            )
                        )
                    }
                }
            }
        }

        return tokens
    }

    private fun buildCharBoxes(element: Text.Element, fallbackBox: Rect): List<Pair<Char, Rect>> {
        val symbols = element.symbols
        if (symbols.isNotEmpty()) {
            val list = ArrayList<Pair<Char, Rect>>(symbols.size)
            for (sym in symbols) {
                val sBox = sym.boundingBox ?: fallbackBox
                val sText = sym.text
                if (sText.length == 1) {
                    list.add(sText[0] to Rect(sBox))
                } else if (sText.isNotEmpty()) {
                    val len = sText.length
                    for (i in 0 until len) {
                        val l = sBox.left + (sBox.width() * i) / len
                        val r = sBox.left + (sBox.width() * (i + 1)) / len
                        list.add(sText[i] to Rect(l, sBox.top, maxOf(l + 1, r), sBox.bottom))
                    }
                }
            }
            if (list.isNotEmpty()) return list
        }

        val text = element.text
        if (text.isEmpty()) return emptyList()
        val len = text.length
        return List(len) { i ->
            val l = fallbackBox.left + (fallbackBox.width() * i) / len
            val r = fallbackBox.left + (fallbackBox.width() * (i + 1)) / len
            text[i] to Rect(l, fallbackBox.top, maxOf(l + 1, r), fallbackBox.bottom)
        }
    }
}
