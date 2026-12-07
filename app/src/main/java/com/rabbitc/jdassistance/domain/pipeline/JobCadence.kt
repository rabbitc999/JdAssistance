package com.rabbitc.jdassistance.domain.pipeline

/** 本地求职节奏周报：只吃最简单的记录，不依赖 Room 实体、不读聊天、不联网。 */
data class CadenceJob(val createdAt: Long)
data class CadenceEvent(val toStage: String, val createdAt: Long)

data class WeeklyReport(
    val imported: Int,
    val prepared: Int,
    val applied: Int,
    val interviews: Int,
    val offers: Int,
    val active: Int,
    val total: Int,
)

object JobCadence {
    private const val WEEK = 7L * 24 * 3600 * 1000

    fun weekly(
        jobs: List<CadenceJob>,
        events: List<CadenceEvent>,
        now: Long = System.currentTimeMillis(),
    ): WeeklyReport {
        val from = now - WEEK
        val recent = events.filter { it.createdAt >= from }
        return WeeklyReport(
            imported = jobs.count { it.createdAt >= from },
            prepared = recent.count { it.toStage == Stage.READY.name },
            applied = recent.count { it.toStage == Stage.APPLIED.name },
            interviews = recent.count { it.toStage == Stage.INTERVIEW.name },
            offers = recent.count { it.toStage == Stage.OFFER.name },
            active = jobs.size,
            total = jobs.size,
        )
    }
}
