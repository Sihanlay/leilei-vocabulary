package com.leilei.vocabulary.shortcut

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenWordsTest {
    @Test fun keepsFirstSpellingAndReadingOrder() {
        assertEquals(listOf("Read", "a", "book"), screenWords("Read a book.\nREAD Book!"))
    }

    @Test fun keepsInternalApostrophesAndHyphens() {
        assertEquals(listOf("don't", "well-known"), screenWords("“don’t” 'DON'T' well-known—"))
    }

    @Test fun ignoresNonEnglishScreenContent() {
        assertEquals(emptyList<String>(), screenWords("截图 12:34 • 50%"))
    }
}
