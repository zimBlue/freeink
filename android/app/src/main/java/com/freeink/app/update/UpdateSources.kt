package com.freeink.app.update

import android.content.Context

enum class UpdateSource(val title: String, val defaultUrl: String, internal val key: String) {
    FIRMWARE(
        "固件更新地址",
        "https://api.github.com/repos/zxcirr/freeink/contents/firmware/releases/latest.json",
        "update.firmware.url",
    ),
    APP(
        "应用更新地址",
        "https://api.github.com/repos/zxcirr/freeink/releases/latest",
        "update.app.url",
    ),
}

internal class UpdateSources(context: Context) {
    private val preferences = context.getSharedPreferences("freeink", Context.MODE_PRIVATE)

    fun url(source: UpdateSource): String =
        preferences.getString(source.key, null) ?: source.defaultUrl

    fun save(source: UpdateSource, url: String): String {
        val validated = UpdateDownloads.httpsUrl(url).toExternalForm()
        preferences.edit().putString(source.key, validated).apply()
        return validated
    }

    fun reset(source: UpdateSource) {
        preferences.edit().remove(source.key).apply()
    }
}
