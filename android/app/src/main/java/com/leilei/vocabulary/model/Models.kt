package com.leilei.vocabulary.model

enum class Familiarity(val apiValue: String, val title: String) {
    UNMARKED("unmarked", "未标记"),
    UNFAMILIAR("unfamiliar", "不熟悉"),
    FAMILIAR("familiar", "熟悉");

    companion object {
        fun fromApi(value: String?): Familiarity =
            entries.firstOrNull { it.apiValue == value } ?: UNMARKED
    }
}

data class AuthUser(
    val id: String,
    val email: String
)

data class AuthResponse(
    val token: String,
    val user: AuthUser
)

data class WordExample(
    val sentence: String,
    val translation: String
)

data class WordExplanation(
    val pronunciation: String,
    val meanings: List<String>,
    val usage: String,
    val examples: List<WordExample>
)

data class WordCategory(
    val id: String,
    val name: String,
    val createdAt: Long = 0L
)

data class Word(
    val id: String,
    val text: String,
    val familiarity: Familiarity = Familiarity.UNMARKED,
    val categoryId: String? = null,
    val explanation: WordExplanation? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class WordListPayload(
    val words: List<Word>,
    val categories: List<WordCategory>
)

data class AddWordResult(
    val status: String,
    val word: Word
)

data class AppVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val downloadUrl: String,
    val releaseNotes: String
)
