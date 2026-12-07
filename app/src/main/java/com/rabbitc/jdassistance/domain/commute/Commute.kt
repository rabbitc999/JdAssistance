package com.rabbitc.jdassistance.domain.commute

import kotlin.math.roundToInt

/**
 * 通勤口径：地铁 / 步行 / 手填。耗时只能是确定性计算或用户手填，模型不得生成。
 */
enum class CommuteMode(val label: String) {
    METRO("地铁"), WALK("步行"), MANUAL("手填");

    companion object {
        fun from(value: String): CommuteMode = entries.firstOrNull { it.name == value } ?: MANUAL
    }
}

data class CommuteResult(
    val mode: CommuteMode,
    val minutes: Int,
    val transfers: Int = 0,
    val walkKm: Double = 0.0,
    val routeSummary: String = "",
    val fare: String = "",
    val degraded: Boolean = false,
    val note: String = "",
)

/** 同一起终点 + 口径 + 线网版本变化才失效。 */
fun commuteCacheKey(origin: String, destination: String, mode: CommuteMode, networkVersion: String): String =
    listOf(origin.trim(), destination.trim(), mode.name, networkVersion).joinToString("|")

/**
 * 无地铁数据时的降级：有坐标可按直线距离估步行；这里先给出显式占位，绝不编造分钟数。
 */
fun degrade(origin: String, destination: String, hasCoordinates: Boolean): CommuteResult = when {
    hasCoordinates -> CommuteResult(
        mode = CommuteMode.WALK, minutes = 0, degraded = true,
        note = "当前城市无地铁线网数据，请手填步行分钟数",
    )
    else -> CommuteResult(
        mode = CommuteMode.MANUAL, minutes = 0, degraded = true,
        note = "缺少起终点定位，请手填单程通勤分钟数",
    )
}

/**
 * 用精简线网算出的完整通勤结论：地铁 + 两端步行。
 * 所有数值来自 [MetroRouter]，不可达时显式标记 degraded，绝不返回猜测分钟数。
 */
fun estimateMetro(
    network: MetroNetwork,
    originHit: StationHit,
    destinationHit: StationHit,
): CommuteResult {
    val leg = MetroRouter.leg(network, originHit.station, destinationHit.station)
    if (!leg.found) return degrade(originHit.station, destinationHit.station, false)
    val walkMeters = originHit.distanceMeters + destinationHit.distanceMeters
    val walk = MetroRouter.walkMinutes(walkMeters)
    val summary = buildString {
        append(leg.routeSummary)
        if (walkMeters > 0) append(" · 两端步行约 ${(walkMeters / 1000.0 * 10).roundToInt() / 10.0}km")
    }
    return CommuteResult(
        mode = CommuteMode.METRO,
        minutes = leg.minutes + walk,
        transfers = leg.transfers,
        walkKm = (walkMeters / 1000.0 * 100).roundToInt() / 100.0,
        routeSummary = summary,
        fare = if (leg.fare > 0) "约 ¥${leg.fare}" else "",
        degraded = false,
        note = "线网版本 ${network.version} · ${network.city}",
    )
}
