package com.example.core

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.example.R

object QuickActions {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeToast: Toast? = null

    fun showBriefToast(context: Context, message: String, durationMs: Long = 1000L) {
        val appCtx = context.applicationContext
        mainHandler.post {
            activeToast?.cancel()
            val toast = Toast.makeText(appCtx, message, Toast.LENGTH_SHORT)
            activeToast = toast
            toast.show()
            mainHandler.postDelayed({
                if (activeToast === toast) {
                    toast.cancel()
                    activeToast = null
                }
            }, durationMs)
        }
    }

    fun copyToClipboard(context: Context, text: String, silentIfEmpty: Boolean = false): Boolean {
        if (text.isBlank()) {
            if (!silentIfEmpty) showBriefToast(context, context.getString(R.string.toast_no_text))
            return false
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("SnipText", text))
        showBriefToast(context, context.getString(R.string.toast_copied))
        return true
    }

    fun shareText(context: Context, text: String) {
        if (text.isBlank()) {
            showBriefToast(context, context.getString(R.string.toast_no_text))
            return
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.btn_share)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun searchGoogle(context: Context, text: String) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            showBriefToast(context, context.getString(R.string.toast_no_text))
            return
        }
        val url = "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            showBriefToast(context, "No browser found")
        }
    }
}
