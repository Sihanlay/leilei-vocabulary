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
    val email: String,
    val isAdmin: Boolean = false,
    val isVip: Boolean = false,
    val vipExpiresAt: Long = 0L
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

data class PassagePhraseItem(
    val phrase: String,
    val meaning: String,
    val note: String
)

data class PassageGrammarItem(
    val sentence: String,
    val explanation: String
)

data class PassageAnalysis(
    val summary: String,
    val translation: String,
    val keyPhrases: List<PassagePhraseItem>,
    val grammarPoints: List<PassageGrammarItem>
)

data class Passage(
    val id: String,
    val title: String,
    val content: String,
    val source: String = "",
    val note: String = "",
    val analysis: PassageAnalysis? = null,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class PassageListPayload(
    val passages: List<Passage>,
    val isVip: Boolean,
    val vipExpiresAt: Long
)

data class AddPassageResult(
    val status: String,
    val passage: Passage
)

data class AdminOverview(
    val totalUsers: Int,
    val vipUsers: Int = 0,
    val activeUsersToday: Int,
    val activeUsers7d: Int,
    val newUsers7d: Int,
    val totalWords: Int,
    val explainedWords: Int,
    val familiarWords: Int,
    val totalPassages: Int = 0,
    val totalVisits: Long,
    val todayVisits: Long,
    val visits7d: Long,
    val todayUniqueIps: Int,
    val totalErrors: Long,
    val totalAiCalls: Long,
    val todayAiCalls: Long,
    val aiCalls7d: Long,
    val totalAiErrors: Long,
    val totalAiTokens: Long,
    val todayAiTokens: Long,
    val avgAiDurationMs: Long,
    val generatedAt: Long
)

data class AdminDailyPoint(
    val day: String,
    val pv: Long,
    val uv: Int,
    val activeUsers: Int,
    val aiCalls: Long,
    val aiTokens: Long
)

data class AdminUserStat(
    val id: String,
    val email: String,
    val isAdmin: Boolean,
    val isVip: Boolean = false,
    val createdAt: Long,
    val lastActiveAt: Long,
    val lastIp: String,
    val wordCount: Int,
    val explainedCount: Int,
    val familiarCount: Int,
    val passageCount: Int = 0,
    val visitCount: Long,
    val aiCallCount: Long,
    val aiTokenCount: Long
)

data class AdminRouteStat(
    val routeGroup: String,
    val requests: Long,
    val errors: Long,
    val avgMs: Long
)

data class AdminAiCallLog(
    val id: Long,
    val userEmail: String,
    val wordText: String,
    val model: String,
    val status: String,
    val promptTokens: Int,
    val completionTokens: Int,
    val totalTokens: Int,
    val durationMs: Long,
    val errorMessage: String,
    val createdAt: Long
)

data class AdminDashboard(
    val overview: AdminOverview,
    val aiModel: String,
    val aiConfigured: Boolean,
    val dailyTrend: List<AdminDailyPoint>,
    val users: List<AdminUserStat>,
    val routes: List<AdminRouteStat>,
    val recentAi: List<AdminAiCallLog>
)
