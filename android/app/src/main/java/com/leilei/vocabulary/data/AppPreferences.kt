package com.leilei.vocabulary.data

import android.content.Context

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("leilei_vocab_prefs", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
        set(value) {
            prefs.edit().putString(KEY_SERVER_URL, value.trim().trimEnd('/')).apply()
        }

    var authToken: String?
        get() = prefs.getString(KEY_AUTH_TOKEN, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_AUTH_TOKEN).apply()
            } else {
                prefs.edit().putString(KEY_AUTH_TOKEN, value).apply()
            }
        }

    var userEmail: String?
        get() = prefs.getString(KEY_USER_EMAIL, null)
        set(value) {
            if (value.isNullOrBlank()) {
                prefs.edit().remove(KEY_USER_EMAIL).apply()
            } else {
                prefs.edit().putString(KEY_USER_EMAIL, value).apply()
            }
        }

    var floatingButtonEnabled: Boolean
        get() = prefs.getBoolean(KEY_FLOATING_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_FLOATING_ENABLED, value).apply()
        }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_AUTH_TOKEN)
            .remove(KEY_USER_EMAIL)
            .apply()
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://public-leilei-go.ryuryu.fun:8081"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_AUTH_TOKEN = "auth_token"
        private const val KEY_USER_EMAIL = "user_email"
        private const val KEY_FLOATING_ENABLED = "floating_button_enabled"
    }
}
