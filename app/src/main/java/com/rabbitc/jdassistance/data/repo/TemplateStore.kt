package com.rabbitc.jdassistance.data.repo

import android.content.Context
import com.rabbitc.jdassistance.ai.prompt.PromptTemplates
import com.rabbitc.jdassistance.domain.jd.JdParser
import com.rabbitc.jdassistance.domain.jd.JdRules
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File

/**
 * 模板与规则的本地存储：两份 JSON 落在 `filesDir/settings/` 下，不进 Room、不改 schema。
 *
 * 进程内由 [apply] 把配置推给 JdParser / PromptTemplates；启动时的 [load] 和保存时的
 * [save] 都会调用它。测试路径不调用这两个入口，因此默认行为与原来完全一致。
 */
object TemplateStore {
    private const val RULES_FILE = "settings/jd_rules.json"
    private const val OVERRIDES_FILE = "settings/template_overrides.json"
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    data class Snapshot(val rules: JdRules, val overrides: Map<String, String>)

    /** 启动时调用：读盘并应用到全局解析/提示词入口。文件损坏时静默退默认值。 */
    fun load(context: Context): Snapshot {
        val rules = JdRules.fromJson(read(context, RULES_FILE))
        val overrides = readOverrides(context)
        apply(rules, overrides)
        return Snapshot(rules, overrides)
    }

    fun apply(rules: JdRules, overrides: Map<String, String>) {
        JdParser.use(rules)
        PromptTemplates.applyOverrides(overrides)
    }

    fun save(context: Context, rules: JdRules, overrides: Map<String, String>) {
        write(context, RULES_FILE, JdRules.toJson(rules))
        write(context, OVERRIDES_FILE, json.encodeToString(overrides))
        apply(rules, overrides)
    }

    /** 导出备份：规则 + 用户改过的提示词，不含简历、Key、聊天等隐私内容。 */
    fun exportFile(context: Context, rules: JdRules, overrides: Map<String, String>): File {
        val payload: JsonObject = buildJsonObject {
            put("format", "jdassistance-templates")
            put("version", 1)
            put("rules", Json.parseToJsonElement(JdRules.toJson(rules)))
            put("overrides", Json.parseToJsonElement(json.encodeToString(overrides)))
        }
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val out = File(dir, "templates-${System.currentTimeMillis()}.json")
        out.writeText(json.encodeToString(JsonObject.serializer(), payload), Charsets.UTF_8)
        return out
    }

    private fun readOverrides(context: Context): Map<String, String> {
        val text = read(context, OVERRIDES_FILE) ?: return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(text) }.getOrDefault(emptyMap())
    }

    private fun read(context: Context, name: String): String? = runCatching {
        File(context.filesDir, name).takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }.getOrNull()

    private fun write(context: Context, name: String, text: String) {
        val file = File(context.filesDir, name)
        file.parentFile?.mkdirs()
        file.writeText(text, Charsets.UTF_8)
    }
}
