package com.rabbitc.jdassistance.data.repo

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 通勤助手的补充设置：住处最近站、步行距离、高德坐标、手填兜底分钟数。
 *
 * 这些字段不进 Room（避免为设置项加 migration），落在 filesDir/settings/commute.json。
 * 城市 / 住处地址 / 通勤上限仍在 user_profile，避免两处事实源。
 */
@Serializable
data class CommuteSettings(
    val homeStation: String = "",
    val homeWalkMeters: Int = 0,
    val lon: Double = 0.0,
    val lat: Double = 0.0,
    val manualMinutes: Int = 0,
)

object CommuteSettingsStore {
    private const val NAME = "settings/commute.json"
    private val json = Json { ignoreUnknownKeys = true }

    fun load(context: Context): CommuteSettings = runCatching {
        val file = File(context.filesDir, NAME)
        if (!file.exists()) CommuteSettings()
        else json.decodeFromString<CommuteSettings>(file.readText(Charsets.UTF_8))
    }.getOrDefault(CommuteSettings())

    fun save(context: Context, settings: CommuteSettings) {
        val file = File(context.filesDir, NAME)
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(settings), Charsets.UTF_8)
    }
}
