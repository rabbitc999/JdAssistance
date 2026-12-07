package com.rabbitc.jdassistance.data.repo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** 高德坐标（GCJ-02）：与线网 stations 的坐标口径一致，可直接算最近站。 */
data class GeoPoint(val lon: Double, val lat: Double)

/**
 * 高德 Web 服务：POI 搜索 → geocode 兜底。
 *
 * POI 优先是因为地址里的楼栋名 geocode 常错配到别的区。任何失败（无 Key、无网络、
 * 非 1 状态、字段缺失、坐标非法）都返回 null，由上层降级到手填最近站，绝不编造。
 * 调用方必须在 IO 线程执行。
 */
class AmapGeoClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    fun resolve(address: String, city: String, key: String): GeoPoint? {
        if (address.isBlank() || key.isBlank()) return null
        return poi(address, city, key) ?: geocode(address, city, key)
    }

    private fun poi(address: String, city: String, key: String): GeoPoint? {
        val url = buildString {
            append("https://restapi.amap.com/v3/place/text?key=").append(encode(key))
            append("&keywords=").append(encode(address))
            append("&output=JSON&offset=5")
            append(cityParam(city))
        }
        val root = request(url) ?: return null
        val item = root["pois"]?.jsonArray?.firstOrNull() as? JsonObject ?: return null
        return pointOf(item["location"]?.jsonPrimitive?.content)
    }

    private fun geocode(address: String, city: String, key: String): GeoPoint? {
        val url = buildString {
            append("https://restapi.amap.com/v3/geocode/geo?key=").append(encode(key))
            append("&address=").append(encode(address))
            append("&output=JSON")
            append(cityParam(city))
        }
        val root = request(url) ?: return null
        val item = root["geocodes"]?.jsonArray?.firstOrNull() as? JsonObject ?: return null
        return pointOf(item["location"]?.jsonPrimitive?.content)
    }

    private fun request(url: String): JsonObject? = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) return@use null
            val body = response.body?.string() ?: return@use null
            val root = json.parseToJsonElement(body) as? JsonObject ?: return@use null
            if (root["status"]?.jsonPrimitive?.content != "1") null else root
        }
    }.getOrNull()

    private fun pointOf(location: String?): GeoPoint? {
        if (location.isNullOrBlank()) return null
        val parts = location.split(',')
        if (parts.size < 2) return null
        val lon = parts[0].toDoubleOrNull() ?: return null
        val lat = parts[1].toDoubleOrNull() ?: return null
        return if (lon in -180.0..180.0 && lat in -90.0..90.0) GeoPoint(lon, lat) else null
    }

    private fun cityParam(city: String): String =
        if (city.isBlank()) "" else "&city=" + encode(city.trim().removeSuffix("市"))

    private fun encode(value: String): String =
        runCatching { URLEncoder.encode(value, "UTF-8") }.getOrDefault(value)
}
