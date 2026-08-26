package com.aalter.liveagent.data

import android.content.Context

/** إعدادات التطبيق المحفوظة على الجوال: عنوان الخادم + توكن الجلسة */
class Prefs(context: Context) {

    private val sp = context.applicationContext.getSharedPreferences("live-agent", Context.MODE_PRIVATE)

    var serverUrl: String
        get() = sp.getString("server_url", "") ?: ""
        set(value) = sp.edit().putString("server_url", value.trim()).apply()

    var token: String
        get() = sp.getString("token", "") ?: ""
        set(value) = sp.edit().putString("token", value).apply()

    var lastUser: String
        get() = sp.getString("last_user", "") ?: ""
        set(value) = sp.edit().putString("last_user", value).apply()

    var keepAlive: Boolean
        get() = sp.getBoolean("keep_alive", false)
        set(value) = sp.edit().putBoolean("keep_alive", value).apply()

    fun clear() = sp.edit().clear().apply()
}
