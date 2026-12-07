package com.rabbitc.jdassistance.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserProfileEntity::class, MasterResumeEntity::class, JobPostingEntity::class,
        JobScoreEntity::class, CommuteEstimateEntity::class, ApplicationEntity::class,
        ApplicationEventEntity::class, InterviewSessionEntity::class, AiMessageEntity::class,
        AiProviderEntity::class, AiUsageEntity::class, SessionSummaryEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profileDao(): ProfileDao
    abstract fun resumeDao(): ResumeDao
    abstract fun jobDao(): JobDao
    abstract fun scoreDao(): ScoreDao
    abstract fun commuteDao(): CommuteDao
    abstract fun applicationDao(): ApplicationDao
    abstract fun interviewDao(): InterviewDao
    abstract fun messageDao(): MessageDao
    abstract fun providerDao(): ProviderDao
    abstract fun usageDao(): UsageDao
    abstract fun summaryDao(): SessionSummaryDao

    companion object {
        /** 1 → 2：滚动摘要表 + 画像里的住处站与评分权重。显式迁移，禁止破坏性重建。 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MigrationSql.FROM_1_TO_2.forEach { db.execSQL(it) }
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, AppDatabase::class.java, "jd.db",
            )
                .addMigrations(MIGRATION_1_2)
                // 禁止 destructive migration：后续版本必须写显式 Migration。
                .build().also { instance = it }
        }
    }
}
