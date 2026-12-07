package com.rabbitc.jdassistance.domain.pipeline

/** 投递阶段：确定性状态机，只允许合法流转。 */
enum class Stage(val label: String) {
    SAVED("待判断"), READY("准备投递"), APPLIED("已投递"), HR("HR 沟通"),
    INTERVIEW("面试中"), OFFER("已offer"), REJECTED("已结束"), ARCHIVED("已归档");

    companion object {
        fun from(value: String): Stage = entries.firstOrNull { it.name == value } ?: SAVED
    }
}

enum class PipelineEvent { EVALUATE, PREPARE, APPLY, HR_CONTACT, INTERVIEW, OFFER, REJECT, ARCHIVE }

/** 合法流转表；非法流转返回 null，调用方不要强行写库。 */
object ApplicationStateMachine {
    private val transitions: Map<Stage, Set<PipelineEvent>> = mapOf(
        Stage.SAVED to setOf(PipelineEvent.EVALUATE, PipelineEvent.ARCHIVE),
        Stage.READY to setOf(PipelineEvent.APPLY, PipelineEvent.ARCHIVE),
        Stage.APPLIED to setOf(PipelineEvent.HR_CONTACT, PipelineEvent.REJECT, PipelineEvent.ARCHIVE),
        Stage.HR to setOf(PipelineEvent.INTERVIEW, PipelineEvent.REJECT, PipelineEvent.ARCHIVE),
        Stage.INTERVIEW to setOf(PipelineEvent.INTERVIEW, PipelineEvent.OFFER, PipelineEvent.REJECT),
        Stage.OFFER to setOf(PipelineEvent.ARCHIVE),
        Stage.REJECTED to setOf(PipelineEvent.ARCHIVE),
        Stage.ARCHIVED to emptySet(),
    )

    val Stage.allowed: Set<PipelineEvent> get() = transitions[this] ?: emptySet()

    fun next(stage: Stage, event: PipelineEvent): Stage? = when (event) {
        PipelineEvent.EVALUATE -> Stage.READY.takeIf { stage == Stage.SAVED }
        PipelineEvent.PREPARE -> Stage.READY.takeIf { stage == Stage.SAVED }
        PipelineEvent.APPLY -> Stage.APPLIED.takeIf { stage == Stage.READY }
        PipelineEvent.HR_CONTACT -> Stage.HR.takeIf { stage == Stage.APPLIED }
        PipelineEvent.INTERVIEW -> Stage.INTERVIEW.takeIf { stage == Stage.HR || stage == Stage.INTERVIEW }
        PipelineEvent.OFFER -> Stage.OFFER.takeIf { stage == Stage.INTERVIEW }
        PipelineEvent.REJECT -> Stage.REJECTED.takeIf {
            stage == Stage.APPLIED || stage == Stage.HR || stage == Stage.INTERVIEW
        }
        PipelineEvent.ARCHIVE -> Stage.ARCHIVED.takeIf { stage != Stage.ARCHIVED }
    }

    /** 下一步动作：首页「今日动作」的数据来源。 */
    fun nextAction(stage: Stage): String = when (stage) {
        Stage.SAVED -> "看评分和通勤，决定要不要投"
        Stage.READY -> "按这个岗位改一版简历，然后投递"
        Stage.APPLIED -> "记录投递时间，设置 5 个工作日后的跟进提醒"
        Stage.HR -> "准备自我介绍和薪资口径"
        Stage.INTERVIEW -> "打开面试速览，做一轮模拟面试"
        Stage.OFFER -> "核对薪资、试用期和入职时间"
        Stage.REJECTED -> "写一条复盘，更新下一轮策略"
        Stage.ARCHIVED -> "已归档，无需动作"
    }
}
