package com.leilei.vocabulary.data

import com.leilei.vocabulary.model.AddWordResult
import com.leilei.vocabulary.model.AppVersionInfo
import com.leilei.vocabulary.model.AuthResponse
import com.leilei.vocabulary.model.AuthUser
import com.leilei.vocabulary.model.Familiarity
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

class ApiException(val statusCode: Int, message: String) : IOException(message)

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

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        requireAuth: Boolean = true
    ): JSONObject {
        val baseUrl = prefs.serverUrl.trim().trimEnd('/')
        if (baseUrl.isEmpty()) throw ApiException(0, "请先配置服务器地址")

        val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 30_000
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
                val message = runCatching { JSONObject(text).optString("error") }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?: "请求失败 (HTTP $code)"
                if (code == 401 && requireAuth) {
                    prefs.clearSession()
                }
                throw ApiException(code, message)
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

    private fun parseAuth(json: JSONObject): AuthResponse {
        val userObj = json.getJSONObject("user")
        return AuthResponse(
            token = json.getString("token"),
            user = AuthUser(
                id = userObj.getString("id"),
                email = userObj.getString("email")
            )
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
