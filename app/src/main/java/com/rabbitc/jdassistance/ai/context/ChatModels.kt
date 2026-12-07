package com.rabbitc.jdassistance.ai.context

/** 发给模型的消息。images 只在当前轮携带，历史轮一律占位。 */
data class OutMessage(
    val role: String,
    val content: String,
    val images: List<String> = emptyList(),
)

/** 从本地库读出的历史消息；附件已由调用方折叠成占位文本。 */
data class StoredMessage(
    val role: String,
    val content: String,
    val attachmentPlaceholder: String = "",
    /** 库里的主键：压缩裁剪与「当前消息不重复进历史」都靠它，测试可留 0。 */
    val id: Long = 0L,
    val createdAt: Long = 0L,
)

/** 当前岗位注入材料：只给摘要，完整 JD 留在本地工具里。 */
data class JobContext(
    val title: String = "",
    val company: String = "",
    val salary: String = "",
    val city: String = "",
    val skills: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
    val scoreExplanation: String = "",
    val commuteNote: String = "",
)

data class ProfileContext(
    val city: String = "",
    val targetRole: String = "",
    val yearsExperience: Int = 0,
    val expectedSalary: String = "",
)

/** 简历事实片段：只带与当前岗位相关的项，不全量塞。 */
data class ResumeSnippet(val section: String, val text: String)
