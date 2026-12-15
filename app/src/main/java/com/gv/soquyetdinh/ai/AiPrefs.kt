package com.gv.soquyetdinh.ai

import android.content.Context

/**
 * Cờ bật/tắt "Chế độ AI/ADB". Mặc định TẮT. Khi bật sẽ tự hết hạn sau [TTL_MS]
 * để tránh để ngỏ cửa điều khiển từ bên ngoài.
 */
object AiPrefs {
    private const val FILE = "ai_prefs"
    private const val KEY_ENABLED_AT = "ai_enabled_at"
    const val TTL_MS = 4L * 60 * 60 * 1000

    private fun prefs(context: Context) =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean {
        val at = prefs(context).getLong(KEY_ENABLED_AT, 0L)
        if (at <= 0L) return false
        val age = System.currentTimeMillis() - at
        return age in 0..TTL_MS
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit()
            .putLong(KEY_ENABLED_AT, if (enabled) System.currentTimeMillis() else 0L)
            .apply()
    }
}
