package com.rabbitc.jdassistance.data.db

/** 迁移 SQL 单独放在无 Android 依赖的文件里，JVM 单测可以直接校验，不靠 instrumented 测试兜底。 */
object MigrationSql {
    const val CREATE_SESSION_SUMMARY =
        "CREATE TABLE IF NOT EXISTS `ai_session_summary` (" +
            "`sessionKey` TEXT NOT NULL, `summary` TEXT NOT NULL, " +
            "`upToMessageId` INTEGER NOT NULL, `sourceTurns` INTEGER NOT NULL, " +
            "`updatedAt` INTEGER NOT NULL, PRIMARY KEY(`sessionKey`))"
    const val ADD_HOME_STATION = "ALTER TABLE `user_profile` ADD COLUMN `homeStation` TEXT NOT NULL DEFAULT ''"
    const val ADD_SCORE_WEIGHTS = "ALTER TABLE `user_profile` ADD COLUMN `scoreWeightsJson` TEXT NOT NULL DEFAULT ''"

    val FROM_1_TO_2 = listOf(CREATE_SESSION_SUMMARY, ADD_HOME_STATION, ADD_SCORE_WEIGHTS)
}
