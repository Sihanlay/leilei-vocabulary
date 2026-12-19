package com.leilei.vocabulary.shortcut

private val englishWord = Regex("[A-Za-z]+(?:['-][A-Za-z]+)*")

internal fun screenWords(text: String): List<String> =
    englishWord.findAll(text.replace('’', '\''))
        .map { it.value }
        .distinctBy { it.lowercase() }
        .toList()
