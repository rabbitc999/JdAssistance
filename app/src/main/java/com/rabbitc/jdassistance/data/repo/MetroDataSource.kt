package com.rabbitc.jdassistance.data.repo

import android.content.Context
import com.rabbitc.jdassistance.domain.commute.MetroNetwork
import java.util.LinkedHashMap

/** 从 assets 按城市加载精简线网；同名城市优先，其次命中 other_cities（如东莞落在深圳图里）。 */
class MetroDataSource(private val context: Context) {
    private val cache = object : LinkedHashMap<String, MetroNetwork>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, MetroNetwork>?): Boolean = size > 3
    }
    private var files: List<String>? = null

    @Synchronized
    fun find(city: String): MetroNetwork? {
        val key = normalize(city)
        if (key.isBlank()) return null
        cache[key]?.let { return it }
        val names = names()
        // 先按文件名命中，避免每次把 12 个 JSON 都读进来。
        val ordered = names.filter { it.startsWith(key) } + names.filterNot { it.startsWith(key) }
        for (name in ordered) {
            val network = load(name) ?: continue
            if (network.city == key || key in network.otherCities || network.city.startsWith(key)) {
                cache[key] = network
                return network
            }
        }
        return null
    }

    @Synchronized
    fun version(city: String): String = find(city)?.version.orEmpty()

    @Synchronized
    fun allCities(): List<String> = names().mapNotNull { load(it)?.city }.distinct().sorted()

    private fun names(): List<String> {
        files?.let { return it }
        files = context.assets.list("metro")?.filter { it.endsWith(".json") }.orEmpty().sorted()
        return files!!
    }

    private fun load(name: String): MetroNetwork? = runCatching {
        context.assets.open("metro/$name").use { MetroNetwork.from(it) }
    }.getOrNull()

    companion object {
        fun normalize(raw: String): String {
            var s = raw.trim()
            while (s.endsWith("地铁")) s = s.removeSuffix("地铁")
            while (s.endsWith("市")) s = s.removeSuffix("市")
            return s
        }
    }
}
