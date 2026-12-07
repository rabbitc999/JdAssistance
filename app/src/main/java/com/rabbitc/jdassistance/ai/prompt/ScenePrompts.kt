package com.rabbitc.jdassistance.ai.prompt

/** 四种模式：独立 system prompt，不共享恋爱 / 角色扮演设定。 */
enum class Scene { COACH, BUDDY, INTERVIEWER, BACKGROUND }

/**
 * 稳定区：只放不随轮次变化的规则，保证缓存前缀稳定。
 *
 * 文案在 `resources/prompts/system_*.tmpl` 里，改提示词不用改这个文件；
 * 这里只负责「场景 → 模板名」的映射和上下文包裹标签。
 */
object ScenePrompts {

    fun stable(scene: Scene): String = PromptTemplates.render("system_${scene.name.lowercase()}")

    /** 客户端注入上下文的开头，与 [CONTEXT_FOOTER] 成对使用。 */
    val CONTEXT_HEADER: String get() = PromptTemplates.render("context_header")

    val CONTEXT_FOOTER: String get() = PromptTemplates.render("context_footer")
}
