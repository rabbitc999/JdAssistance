package com.rabbitc.jdassistance.domain.commute

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.InputStream
import java.util.PriorityQueue
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 精简线网：由 tools/build_metro_assets.py 从 MetroAndroid 原始数据生成。
 * 只保留寻路、时间与票价必需字段；APK 内 12 城合计约 0.5MB。
 */
@Serializable
data class MetroEdge(
    val from: String,
    val to: String,
    val km: Double,
    val line: String,
)

@Serializable
data class FareSegment(val start: Double, val end: Double, val fare: Double)

@Serializable
data class FareTable(
    val segments: List<FareSegment> = emptyList(),
    val cap: Double = 0.0,
    val default: Double = 2.0,
)

@Serializable
data class MetroNetwork(
    val city: String = "",
    val version: String = "",
    val otherCities: List<String> = emptyList(),
    val stations: Map<String, List<Double>> = emptyMap(),
    val edges: List<MetroEdge> = emptyList(),
    val transferSeconds: Int = 180,
    val entrySeconds: Int = 120,
    val dwellSeconds: Int = 45,
    val fares: FareTable = FareTable(),
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun from(input: InputStream): MetroNetwork =
            input.bufferedReader(Charsets.UTF_8).use { json.decodeFromString<MetroNetwork>(it.readText()) }

        fun versionOf(input: InputStream): String {
            val reader = input.bufferedReader(Charsets.UTF_8)
            val buffer = CharArray(4096)
            val n = reader.read(buffer)
            val head = if (n > 0) String(buffer, 0, n) else ""
            // 只取版本串用于缓存失效，不做完整解析。
            return Regex("\"version\"\\s*:\\s*\"([^\"]*)\"").find(head)?.groupValues?.get(1) ?: ""
        }
    }
}

/** 站名/坐标落点。station 为空表示没命中任何站，不能编造路线。 */
data class StationHit(val station: String, val distanceMeters: Double = 0.0)

object MetroPlaces {
    /**
     * 站名落点：只接受整个文本就是站名（可带「站」/方位/ parentheses 后缀），
     * 或文本以站名结尾且前面是明确分隔符。绝不在「深圳市南山区」里把「南山」
     * 当站名——那会把目的地错配成另一条线的站，算出「9 分钟 1 站」这种假结果。
     */
    fun matchStation(network: MetroNetwork, text: String): StationHit? {
        if (text.isBlank()) return null
        val clean = text.trim()
            .replace(Regex("[（(].*?[)）]"), "")
            .trim()
            .removeSuffix("站")
            .trim()
        if (clean.isBlank()) return null
        if (network.stations.containsKey(clean)) return StationHit(clean)

        val hit = network.stations.keys.asSequence()
            .filter { it.length >= 2 && isStationMention(clean, it) }
            .maxByOrNull { it.length } ?: return null
        return StationHit(hit)
    }

    /**
     * 站名须作为独立地名出现，允许两种形式：
     *  - 文本以站名结尾：「南山区后海」「后海站」
     *  - 站名后跟楼栋/方位后缀：「科技园北栋」（老地址写法）
     * 拒绝的是「南山区」里的「南山」——站名后紧跟的是行政区通名，不是地名后缀。
     */
    private fun isStationMention(text: String, station: String): Boolean {
        if (text == station) return true
        val at = text.indexOf(station)
        if (at < 0) return false
        val before = if (at == 0) "" else text[at - 1].toString()
        val after = if (at + station.length >= text.length) "" else text[at + station.length].toString()
        // 前一个字是行政区/方位连写（「科技园北」中的园），允许；纯「深圳市南山区」整体另判。
        // 只拦行政区/道路通名；「栋/楼/室」是合法楼栋后缀，交给下面的后缀分支放行。
        val administrativeTail = after.isNotBlank() && after in "区市省镇街道县路街巷村号"
        if (administrativeTail) return false
        // 站名前若是另一个地名的中间字（「南山」在「南山区」内）已被上面拦掉。
        if (after.isNotBlank()) return after in "站栋幢楼室层东南西北中口地铁"
        // 站名在末尾：前缀应是行政区/方位/分隔符收尾，或本身是空。
        return before.isBlank() || before in "区街道镇路号园厦·,/，、/-— 东西南北中新老小地铁口"
    }

    /** 有坐标时按最近的站落点；没有坐标时返回 null，交给上层降级。 */
    fun nearestStation(network: MetroNetwork, lon: Double, lat: Double): StationHit? {
        var best: StationHit? = null
        network.stations.forEach { (name, c) ->
            if (c.size < 2) return@forEach
            val d = haversineMeters(lon, lat, c[0], c[1])
            if (best == null || d < best!!.distanceMeters) best = StationHit(name, d)
        }
        return best
    }

    fun haversineMeters(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dLat / 2) * kotlin.math.sin(dLat / 2) +
            kotlin.math.cos(Math.toRadians(lat1)) * kotlin.math.cos(Math.toRadians(lat2)) *
            kotlin.math.sin(dLon / 2) * kotlin.math.sin(dLon / 2)
        return 2 * r * kotlin.math.asin(kotlin.math.sqrt(a))
    }
}

/** 站到站的确定性行程：时间、换乘、票价都由线网数据计算，模型不得生成。 */
data class MetroLeg(
    val from: String,
    val to: String,
    val minutes: Int,
    val transfers: Int,
    val km: Double,
    val stationCount: Int,
    val fare: Double,
    val routeSummary: String,
    val found: Boolean,
)

/**
 * 状态图寻路：(站, 当前线路) 作为节点，换乘记固定penalty。
 * 速度按 35km/h（含停站的保守均值），每站加 dwell，进站加 entry，换乘加 transfer。
 * 纯函数，单测可用内存线网直接跑。
 */
object MetroRouter {

    private data class Edge(val to: String, val km: Double, val line: String)
    private data class Node(val station: String, val line: String)
    private data class Step(val node: Node, val cost: Double, val km: Double, val stops: Int, val via: Node?)

    /** 步行速度 80m/min；直线距离乘 1.3 的绕行系数。 */
    const val WALK_METERS_PER_MINUTE = 80.0
    const val WALK_DETOUR = 1.3
    private const val SPEED_KM_PER_MIN = 35.0 / 60.0

    fun leg(network: MetroNetwork, from: String, to: String): MetroLeg {
        if (from.isBlank() || to.isBlank()) return failed(from, to)
        if (from == to) return MetroLeg(from, to, 0, 0, 0.0, 0, 0.0, "同站，无需乘坐", true)

        val graph = HashMap<String, MutableList<Edge>>()
        network.edges.forEach { e ->
            graph.getOrPut(e.from) { ArrayList() } += Edge(e.to, e.km, e.line)
            graph.getOrPut(e.to) { ArrayList() } += Edge(e.from, e.km, e.line)
        }
        val start = Node(from, "")
        val dist = HashMap<Node, Double>()
        val bestKm = HashMap<Node, Double>()
        val bestStops = HashMap<Node, Int>()
        val previous = HashMap<Node, Node>()
        val queue = PriorityQueue<Step>(compareBy { it.cost })
        dist[start] = 0.0
        bestKm[start] = 0.0
        bestStops[start] = 0
        queue += Step(start, 0.0, 0.0, 0, null)
        val settled = HashSet<Node>()
        var end: Node? = null

        while (queue.isNotEmpty()) {
            val cur = queue.poll() ?: break
            if (!settled.add(cur.node)) continue
            if (cur.node.station == to) { end = cur.node; break }
            for (e in graph[cur.node.station].orEmpty()) {
                val next = Node(e.to, e.line)
                val change = cur.node.line.isNotBlank() && cur.node.line != e.line
                val transferCost = if (change) network.transferSeconds / 60.0 else 0.0
                val ride = e.km / SPEED_KM_PER_MIN + network.dwellSeconds / 60.0
                val cost = cur.cost + transferCost + ride
                if (cost < (dist[next] ?: Double.MAX_VALUE)) {
                    dist[next] = cost
                    bestKm[next] = (bestKm[cur.node] ?: 0.0) + e.km
                    bestStops[next] = (bestStops[cur.node] ?: 0) + 1
                    previous[next] = cur.node
                    queue += Step(next, cost, bestKm[next]!!, bestStops[next]!!, cur.node)
                }
            }
        }
        val target = end ?: return failed(from, to)

        val path = ArrayList<Node>()
        var cursor: Node? = target
        while (cursor != null) { path += cursor; cursor = previous[cursor] }
        path.reverse()
        val lines = path.drop(1).map { it.line }.distinct()
        val transfers = max(0, lines.size - 1)
        val rideMinutes = dist[target] ?: 0.0
        val minutes = ceil(rideMinutes + network.entrySeconds / 60.0).toInt().coerceAtLeast(1)
        val km = bestKm[target] ?: 0.0
        val summary = buildString {
            append(lines.joinToString(" → "))
            append(" · ${(bestStops[target] ?: 0)} 站")
        }
        return MetroLeg(from, to, minutes, transfers, km,
            bestStops[target] ?: 0, fare(network.fares, km), summary, true)
    }

    /** 票价按里程阶梯取区间上限，和 MetroAndroid 的口径一致（估算）。 */
    fun fare(fares: FareTable, km: Double): Double {
        if (km <= 0) return 0.0
        val hit = fares.segments.firstOrNull { km > it.start && km <= it.end }
        val value = hit?.fare ?: fares.default
        return if (fares.cap > 0) minOf(value, fares.cap) else value
    }

    /** 起终点步行：直线距离 × 绕行系数 ÷ 步速，结果向上取整。 */
    fun walkMinutes(meters: Double): Int =
        if (meters <= 0) 0 else ceil(meters * WALK_DETOUR / WALK_METERS_PER_MINUTE).toInt()

    private fun failed(from: String, to: String) = MetroLeg(
        from, to, 0, 0, 0.0, 0, 0.0, "未找到可用地铁路线", false,
    )
}
