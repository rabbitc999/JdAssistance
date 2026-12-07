package com.rabbitc.jdassistance.ai.prompt

/**
 * 所有喂给模型的提示词都在这里取，调用方不再自己拼中文字符串。
 * 文案本体在 resources 的 prompts 目录下的 tmpl 文件里，改文案只动模板。
 */
object Prompts {

    /** 招聘截图 → 结构化字段（BACKGROUND，2000 token 预算）。 */
    fun jdOcr(): String = PromptTemplates.render("task_jd_ocr")

    /** 简历定制：只出 resume_patch 的 diff，交给 ResumeFactLock 过一遍。 */
    fun resumePatch(): String = PromptTemplates.render("task_resume_patch")

    fun interviewStart(): String = PromptTemplates.render("task_interview_start")

    fun interviewNext(answer: String): String =
        PromptTemplates.render("task_interview_next", mapOf("answer" to answer))

    fun interviewReview(transcript: String): String =
        PromptTemplates.render("task_interview_review", mapOf("transcript" to transcript))

    fun summary(body: String): String =
        PromptTemplates.render("task_summary", mapOf("body" to body))

    /** 工具清单由 ToolRegistry 的规格表驱动，加减工具不需要改模板。 */
    fun tools(specs: List<Triple<String, String, String>>): String =
        PromptTemplates.render(
            "tools_instruction",
            mapOf("specs" to specs.map { mapOf("name" to it.first, "args" to it.second, "note" to it.third) }),
        )
}
