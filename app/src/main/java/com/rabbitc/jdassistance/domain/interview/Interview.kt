package com.rabbitc.jdassistance.domain.interview

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class InterviewTurn(
    val question: String,
    val answer: String = "",
    val hint: String = "",
)

object InterviewStore {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(turns: List<InterviewTurn>): String = json.encodeToString(turns)
    fun decode(value: String): List<InterviewTurn> =
        runCatching { json.decodeFromString<List<InterviewTurn>>(value) }.getOrDefault(emptyList())
}
