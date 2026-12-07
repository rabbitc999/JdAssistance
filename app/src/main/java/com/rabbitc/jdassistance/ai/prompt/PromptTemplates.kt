package com.rabbitc.jdassistance.ai.prompt

/**
 * 模板加载入口：模板放在 `src/main/resources/prompts/` 下，随 APK 打进包，
 * 运行时从 classpath 读，单元测试用同一套 classpath，不需要 Android Context。
 *
 * 改打包模板只改 `.tmpl` 文件，不用重新编译 Kotlin。用户在「设置 → 模板与规则」里
 * 改过的版本由 [applyOverrides] 注入，优先级高于打包模板；不注入时行为与原来一致。
 */
object PromptTemplates {

    private val cache = HashMap<String, String>()
    private var engine = TemplateEngine(::load)
    private var overrides: Map<String, String> = emptyMap()

    /** 按模板名渲染并去掉首尾空白；缺变量输出空串，不抛错。 */
    fun render(name: String, model: Map<String, Any?> = emptyMap()): String =
        engine.render(name, model).trim()

    /** 当前生效的原始模板文本（用户改过则读用户版），供设置页展示。 */
    fun raw(name: String): String = load(name)

    /** 打包在 APK 里的原文，供设置页「恢复默认」用，不受覆盖影响。 */
    fun defaultRaw(name: String): String = readClasspath(name)

    /**
     * 注入用户覆盖。传空 map 即恢复全部默认；替换时清缓存并换引擎，
     * 避免 TemplateEngine 的解析缓存继续吐旧模板。
     */
    fun applyOverrides(map: Map<String, String>) {
        overrides = map
        cache.clear()
        engine = TemplateEngine(::load)
    }

    fun overrideOf(name: String): String? = overrides[name]

    private fun load(name: String): String = cache.getOrPut(name) {
        overrides[name]?.takeIf { it.isNotBlank() } ?: readClasspath(name)
    }

    private fun readClasspath(name: String): String {
        val path = "prompts/$name.tmpl"
        val stream = PromptTemplates::class.java.classLoader?.getResourceAsStream(path)
            ?: error("缺少提示词模板：$path")
        return stream.use { it.readBytes().toString(Charsets.UTF_8) }
    }
}
