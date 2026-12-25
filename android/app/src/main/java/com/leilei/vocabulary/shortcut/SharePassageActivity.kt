package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.content.Intent
import android.os.Bundle

class SharePassageActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sharedText = intent?.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        QuickAddHelper.savePassage(
            context = this,
            rawContent = sharedText,
            title = subject,
            source = "系统分享"
        ) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
