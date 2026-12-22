package com.leilei.vocabulary.shortcut

import android.graphics.Bitmap
import android.graphics.Rect

data class ScreenToken(
    val id: Int,
    val text: String,
    val box: Rect
)

data class ScreenCaptureResult(
    val bitmap: Bitmap,
    val tokens: List<ScreenToken>,
    val fullText: String
)

private val englishWord = Regex("[A-Za-z]+(?:['-][A-Za-z]+)*")

internal fun screenWords(text: String): List<String> =
    englishWord.findAll(text.replace('’', '\''))
        .map { it.value }
        .distinctBy { it.lowercase() }
        .toList()

internal fun cleanTokenText(raw: String): String =
    raw.replace('’', '\'')
        .trim { !it.isLetterOrDigit() && it != '\'' && it != '-' }
