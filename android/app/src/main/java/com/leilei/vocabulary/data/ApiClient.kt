package com.leilei.vocabulary.data

import com.leilei.vocabulary.model.AddPassageResult
import com.leilei.vocabulary.model.AddWordResult
import com.leilei.vocabulary.model.AdminAiCallLog
import com.leilei.vocabulary.model.AdminDailyPoint
import com.leilei.vocabulary.model.AdminDashboard
import com.leilei.vocabulary.model.AdminOverview
import com.leilei.vocabulary.model.AdminRouteStat
import com.leilei.vocabulary.model.AdminUserStat
import com.leilei.vocabulary.model.AppVersionInfo
import com.leilei.vocabulary.model.AuthResponse
import com.leilei.vocabulary.model.AuthUser
import com.leilei.vocabulary.model.Familiarity
import com.leilei.vocabulary.model.Passage
import com.leilei.vocabulary.model.PassageAnalysis
import com.leilei.vocabulary.model.PassageGrammarItem
import com.leilei.vocabulary.model.PassageListPayload
import com.leilei.vocabulary.model.PassagePhraseItem
import com.leilei.vocabulary.model.Word
import com.leilei.vocabulary.model.WordCategory
import com.leilei.vocabulary.model.WordExample
import com.leilei.vocabulary.model.WordExplanation
import com.leilei.vocabulary.model.WordListPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val statusCode: Int, message: String, val code: String = "") : IOException(message)

class ApiClient(private val prefs: AppPreferences) {

    suspend fun register(email: String, password: String): AuthResponse = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email)
            .put("password", password)
        val json = request("POST", "/api/auth/register", body = body, requireAuth = false)
        parseAuth(json)
    }

    suspend fun login(email: String, password: String): AuthResponse = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("email", email)
            .put("password", password)
        val json = request("POST", "/api/auth/login", body = body, requireAuth = false)
        parseAuth(json)
    }

    suspend fun fetchWordbook(): WordListPayload = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/words")
        val wordsArr = json.optJSONArray("words") ?: JSONArray()
        val catsArr = json.optJSONArray("categories") ?: JSONArray()
        val words = List(wordsArr.length()) { parseWord(wordsArr.getJSONObject(it)) }
        val categories = List(catsArr.length()) { parseCategory(catsArr.getJSONObject(it)) }
        WordListPayload(words = words, categories = categories)
    }

    suspend fun addWord(text: String, categoryId: String? = null): AddWordResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("text", text)
        if (!categoryId.isNullOrBlank()) {
            body.put("categoryId", categoryId)
        }
        val json = request("POST", "/api/words", body = body)
        AddWordResult(
            status = json.optString("status", "added"),
            word = parseWord(json.getJSONObject("word"))
        )
    }

    suspend fun updateFamiliarity(wordId: String, familiarity: Familiarity): Word = withContext(Dispatchers.IO) {
        val body = JSONObject().put("familiarity", familiarity.apiValue)
        val json = request("PATCH", "/api/words/$wordId", body = body)
        parseWord(json)
    }

    suspend fun updateCategory(wordId: String, categoryId: String?): Word = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (categoryId == null) {
            body.put("clearCategory", true)
        } else {
            body.put("categoryId", categoryId)
        }
        val json = request("PATCH", "/api/words/$wordId", body = body)
        parseWord(json)
    }

    suspend fun deleteWord(wordId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/words/$wordId")
        Unit
    }

    suspend fun explainWord(wordId: String): Word = withContext(Dispatchers.IO) {
        val json = request("POST", "/api/words/$wordId/explain", body = JSONObject())
        parseWord(json)
    }

    suspend fun addCategory(name: String): WordCategory = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name)
        val json = request("POST", "/api/categories", body = body)
        parseCategory(json)
    }

    suspend fun deleteCategory(categoryId: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/categories/$categoryId")
        Unit
    }

    suspend fun fetchLatestAppVersion(): AppVersionInfo = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/app/version", requireAuth = false)
        AppVersionInfo(
            versionCode = json.optInt("versionCode", 1),
            versionName = json.optString("versionName", "1.0.0"),
            downloadUrl = json.optString("downloadUrl", ""),
            releaseNotes = json.optString("releaseNotes", "")
        )
    }

    suspend fun fetchMe(): AuthUser = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/auth/me")
        parseUser(json)
    }

    suspend fun redeemVipCode(code: String): AuthUser = withContext(Dispatchers.IO) {
        val body = JSONObject().put("code", code.trim())
        val json = request("POST", "/api/vip/redeem", body = body)
        parseUser(json.getJSONObject("user"))
    }

    suspend fun fetchPassages(): PassageListPayload = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/passages")
        val arr = json.optJSONArray("passages") ?: JSONArray()
        PassageListPayload(
            passages = List(arr.length()) { parsePassage(arr.getJSONObject(it)) },
            isVip = json.optBoolean("isVip", false),
            vipExpiresAt = json.optLong("vipExpiresAt", 0L)
        )
    }

    suspend fun addPassage(
        content: String,
        title: String = "",
        source: String = "",
        note: String = ""
    ): AddPassageResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("content", content)
        if (title.isNotBlank()) body.put("title", title)
        if (source.isNotBlank()) body.put("source", source)
        if (note.isNotBlank()) body.put("note", note)
        val json = request("POST", "/api/passages", body = body)
        AddPassageResult(
            status = json.optString("status", "added"),
            passage = parsePassage(json.getJSONObject("passage"))
        )
    }

    suspend fun updatePassage(
        id: String,
        title: String? = null,
        content: String? = null,
        note: String? = null
    ): Passage = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (title != null) body.put("title", title)
        if (content != null) body.put("content", content)
        if (note != null) body.put("note", note)
        val json = request("PATCH", "/api/passages/$id", body = body)
        parsePassage(json)
    }

    suspend fun deletePassage(id: String) = withContext(Dispatchers.IO) {
        request("DELETE", "/api/passages/$id")
        Unit
    }

    suspend fun analyzePassage(id: String, force: Boolean = false): Passage = withContext(Dispatchers.IO) {
        val suffix = if (force) "?force=1" else ""
        val json = request("POST", "/api/passages/$id/analyze$suffix", body = JSONObject(), timeoutMs = 95_000)
        parsePassage(json)
    }

    suspend fun adminSetUserVip(userId: String, isVip: Boolean) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("isVip", isVip).put("days", 0)
        request("PATCH", "/api/admin/users/$userId/vip", body = body)
        Unit
    }

    suspend fun adminCreateVipCode(days: Int = 0): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put("days", days).put("count", 1)
        val json = request("POST", "/api/admin/vip-codes", body = body)
        val codes = json.optJSONArray("codes") ?: JSONArray()
        if (codes.length() > 0) codes.getJSONObject(0).optString("code", "") else ""
    }

    suspend fun fetchAdminDashboard(): AdminDashboard = withContext(Dispatchers.IO) {
        val json = request("GET", "/api/admin/dashboard")
        val ov = json.optJSONObject("overview") ?: JSONObject()
        val overview = AdminOverview(
            totalUsers = ov.optInt("totalUsers"),
            vipUsers = ov.optInt("vipUsers"),
            activeUsersToday = ov.optInt("activeUsersToday"),
            activeUsers7d = ov.optInt("activeUsers7d"),
            newUsers7d = ov.optInt("newUsers7d"),
            totalWords = ov.optInt("totalWords"),
            explainedWords = ov.optInt("explainedWords"),
            familiarWords = ov.optInt("familiarWords"),
            totalPassages = ov.optInt("totalPassages"),
            totalVisits = ov.optLong("totalVisits"),
            todayVisits = ov.optLong("todayVisits"),
            visits7d = ov.optLong("visits7d"),
            todayUniqueIps = ov.optInt("todayUniqueIps"),
            totalErrors = ov.optLong("totalErrors"),
            totalAiCalls = ov.optLong("totalAiCalls"),
            todayAiCalls = ov.optLong("todayAiCalls"),
            aiCalls7d = ov.optLong("aiCalls7d"),
            totalAiErrors = ov.optLong("totalAiErrors"),
            totalAiTokens = ov.optLong("totalAiTokens"),
            todayAiTokens = ov.optLong("todayAiTokens"),
            avgAiDurationMs = ov.optLong("avgAiDurationMs"),
            generatedAt = ov.optLong("generatedAt")
        )
        val trendArr = json.optJSONArray("dailyTrend") ?: JSONArray()
        val trend = List(trendArr.length()) { idx ->
            val d = trendArr.getJSONObject(idx)
            AdminDailyPoint(
                day = d.optString("day"),
                pv = d.optLong("pv"),
                uv = d.optInt("uv"),
                activeUsers = d.optInt("activeUsers"),
                aiCalls = d.optLong("aiCalls"),
                aiTokens = d.optLong("aiTokens")
            )
        }
        val usersArr = json.optJSONArray("users") ?: JSONArray()
        val users = List(usersArr.length()) { idx ->
            val u = usersArr.getJSONObject(idx)
            AdminUserStat(
                id = u.optString("id"),
                email = u.optString("email"),
                isAdmin = u.optBoolean("isAdmin"),
                isVip = u.optBoolean("isVip"),
                createdAt = u.optLong("createdAt"),
                lastActiveAt = u.optLong("lastActiveAt"),
                lastIp = u.optString("lastIp"),
                wordCount = u.optInt("wordCount"),
                explainedCount = u.optInt("explainedCount"),
                familiarCount = u.optInt("familiarCount"),
                passageCount = u.optInt("passageCount"),
                visitCount = u.optLong("visitCount"),
                aiCallCount = u.optLong("aiCallCount"),
                aiTokenCount = u.optLong("aiTokenCount")
            )
        }
        val routesArr = json.optJSONArray("routes") ?: JSONArray()
        val routes = List(routesArr.length()) { idx ->
            val r = routesArr.getJSONObject(idx)
            AdminRouteStat(
                routeGroup = r.optString("routeGroup"),
                requests = r.optLong("requests"),
                errors = r.optLong("errors"),
                avgMs = r.optLong("avgMs")
            )
        }
        val aiArr = json.optJSONArray("recentAi") ?: JSONArray()
        val recentAi = List(aiArr.length()) { idx ->
            val a = aiArr.getJSONObject(idx)
            AdminAiCallLog(
                id = a.optLong("id"),
                userEmail = a.optString("userEmail"),
                wordText = a.optString("wordText"),
                model = a.optString("model"),
                status = a.optString("status"),
                promptTokens = a.optInt("promptTokens"),
                completionTokens = a.optInt("completionTokens"),
                totalTokens = a.optInt("totalTokens"),
                durationMs = a.optLong("durationMs"),
                errorMessage = a.optString("errorMessage"),
                createdAt = a.optLong("createdAt")
            )
        }
        AdminDashboard(
            overview = overview,
            aiModel = json.optString("aiModel"),
            aiConfigured = json.optBoolean("aiConfigured"),
            dailyTrend = trend,
            users = users,
            routes = routes,
            recentAi = recentAi
        )
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        requireAuth: Boolean = true,
        timeoutMs: Int = 35_000
    ): JSONObject {
        val baseUrl = prefs.serverUrl.trim().trimEnd('/')
        if (baseUrl.isEmpty()) throw ApiException(0, "请先配置服务器地址")

        val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = timeoutMs
            setRequestProperty("Accept", "application/json")
            if (requireAuth) {
                val token = prefs.authToken ?: throw ApiException(401, "请先登录")
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }

        try {
            if (body != null) {
                conn.outputStream.use { os ->
                    os.write(body.toString().toByteArray(Charsets.UTF_8))
                }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()

            if (code !in 200..299) {
                val errJson = runCatching { JSONObject(text) }.getOrNull()
                val message = errJson?.optString("error")
                    ?.takeIf { it.isNotBlank() }
                    ?: "请求失败 (HTTP $code)"
                val errCode = errJson?.optString("code").orEmpty()
                if (code == 401 && requireAuth) {
                    prefs.clearSession()
                }
                throw ApiException(code, message, errCode)
            }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            throw ApiException(0, "无法连接服务器：${e.localizedMessage ?: "网络错误"}")
        } finally {
            conn.disconnect()
        }
    }

    private fun parseUser(userObj: JSONObject): AuthUser = AuthUser(
        id = userObj.getString("id"),
        email = userObj.getString("email"),
        isAdmin = userObj.optBoolean("isAdmin", false),
        isVip = userObj.optBoolean("isVip", false),
        vipExpiresAt = userObj.optLong("vipExpiresAt", 0L)
    )

    private fun parseAuth(json: JSONObject): AuthResponse {
        val userObj = json.getJSONObject("user")
        return AuthResponse(
            token = json.getString("token"),
            user = parseUser(userObj)
        )
    }

    private fun parsePassage(json: JSONObject): Passage {
        val analysisObj = json.optJSONObject("analysis")
        val analysis = analysisObj?.let { obj ->
            val phrasesArr = obj.optJSONArray("keyPhrases") ?: JSONArray()
            val grammarArr = obj.optJSONArray("grammarPoints") ?: JSONArray()
            PassageAnalysis(
                summary = obj.optString("summary", ""),
                translation = obj.optString("translation", ""),
                keyPhrases = List(phrasesArr.length()) { idx ->
                    val p = phrasesArr.getJSONObject(idx)
                    PassagePhraseItem(
                        phrase = p.optString("phrase", ""),
                        meaning = p.optString("meaning", ""),
                        note = p.optString("note", "")
                    )
                }.filter { it.phrase.isNotBlank() },
                grammarPoints = List(grammarArr.length()) { idx ->
                    val g = grammarArr.getJSONObject(idx)
                    PassageGrammarItem(
                        sentence = g.optString("sentence", ""),
                        explanation = g.optString("explanation", "")
                    )
                }.filter { it.sentence.isNotBlank() || it.explanation.isNotBlank() }
            )
        }
        return Passage(
            id = json.getString("id"),
            title = json.optString("title", "未命名短文"),
            content = json.optString("content", ""),
            source = json.optString("source", ""),
            note = json.optString("note", ""),
            analysis = analysis,
            createdAt = json.optLong("createdAt", 0L),
            updatedAt = json.optLong("updatedAt", 0L)
        )
    }

    private fun parseCategory(json: JSONObject): WordCategory = WordCategory(
        id = json.getString("id"),
        name = json.getString("name"),
        createdAt = json.optLong("createdAt", 0L)
    )

    private fun parseWord(json: JSONObject): Word {
        val expObj = json.optJSONObject("explanation")
        val explanation = expObj?.let { obj ->
            val meaningsArr = obj.optJSONArray("meanings") ?: JSONArray()
            val examplesArr = obj.optJSONArray("examples") ?: JSONArray()
            WordExplanation(
                pronunciation = obj.optString("pronunciation", ""),
                meanings = List(meaningsArr.length()) { meaningsArr.optString(it) }.filter { it.isNotBlank() },
                usage = obj.optString("usage", ""),
                examples = List(examplesArr.length()) { idx ->
                    val ex = examplesArr.getJSONObject(idx)
                    WordExample(
                        sentence = ex.optString("sentence", ""),
                        translation = ex.optString("translation", "")
                    )
                }
            )
        }
        val catId = if (json.isNull("categoryId")) null else json.optString("categoryId").takeIf { it.isNotBlank() }
        return Word(
            id = json.getString("id"),
            text = json.getString("text"),
            familiarity = Familiarity.fromApi(json.optString("familiarity")),
            categoryId = catId,
            explanation = explanation,
            createdAt = json.optLong("createdAt", 0L),
            updatedAt = json.optLong("updatedAt", 0L)
        )
    }
}
