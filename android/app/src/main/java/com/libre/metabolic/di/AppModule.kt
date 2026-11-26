package com.libre.metabolic.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.libre.metabolic.BuildConfig
import com.libre.metabolic.data.local.db.ChatDao
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.InsightDao
import com.libre.metabolic.data.local.db.InsulinDao
import com.libre.metabolic.data.local.db.MealDao
import com.libre.metabolic.data.local.db.MetabolicDatabase
import com.libre.metabolic.data.local.db.ProfileDao
import com.libre.metabolic.data.local.db.TacoDao
import com.libre.metabolic.data.repository.MetabolicRepositoryImpl
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object NetworkAndDbModule {

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
        if (BuildConfig.DEBUG) {
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
                redactHeader("x-goog-api-key")
                redactHeader("api-secret")
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean {
        query("PRAGMA table_info(`$table`)").use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx) == column) return true
            }
        }
        return false
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_meal_events_timestampEpochMs` ON `meal_events` (`timestampEpochMs`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_insulin_events_timestampEpochMs` ON `insulin_events` (`timestampEpochMs`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_context_events_timestampEpochMs` ON `context_events` (`timestampEpochMs`)")
            db.execSQL("CREATE TABLE IF NOT EXISTS `taco_chunks` (`rowid` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `content` TEXT NOT NULL)")
            db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS `taco_chunks_fts` USING FTS4(`content` TEXT NOT NULL, content=`taco_chunks`)")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!db.hasColumn("glucose_readings", "isCalibration")) {
                db.execSQL("ALTER TABLE `glucose_readings` ADD COLUMN `isCalibration` INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            if (!db.hasColumn("metabolic_profiles", "heightCm")) {
                db.execSQL("ALTER TABLE `metabolic_profiles` ADD COLUMN `heightCm` REAL")
            }
            if (!db.hasColumn("context_events", "alertPrompt")) {
                db.execSQL("ALTER TABLE `context_events` ADD COLUMN `alertPrompt` TEXT")
            }
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chat_sessions` (
                    `id` TEXT NOT NULL,
                    `title` TEXT NOT NULL,
                    `createdAtMs` INTEGER NOT NULL,
                    `updatedAtMs` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `chat_messages` (
                    `id` TEXT NOT NULL,
                    `sessionId` TEXT NOT NULL,
                    `role` TEXT NOT NULL,
                    `content` TEXT NOT NULL,
                    `timestampMs` INTEGER NOT NULL,
                    `imageUri` TEXT,
                    `executedToolsJson` TEXT NOT NULL,
                    `isLiveTranscript` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`sessionId`) REFERENCES `chat_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_chat_messages_sessionId` ON `chat_messages` (`sessionId`)"
            )
        }
    }

    private val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `glucose_readings_new` (
                    `timestampEpochMs` INTEGER NOT NULL,
                    `remoteId` INTEGER NOT NULL,
                    `value` REAL NOT NULL,
                    `trendArrow` TEXT NOT NULL,
                    `isError` INTEGER NOT NULL,
                    `isCalibration` INTEGER NOT NULL,
                    PRIMARY KEY(`timestampEpochMs`, `isCalibration`)
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT OR IGNORE INTO `glucose_readings_new` (`timestampEpochMs`, `remoteId`, `value`, `trendArrow`, `isError`, `isCalibration`)
                SELECT `timestampEpochMs`, `remoteId`, `value`, `trendArrow`, `isError`, `isCalibration` FROM `glucose_readings`
                """.trimIndent()
            )
            db.execSQL("DROP TABLE `glucose_readings`")
            db.execSQL("ALTER TABLE `glucose_readings_new` RENAME TO `glucose_readings`")
        }
    }

    private val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `insights` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `title` TEXT,
                    `text` TEXT NOT NULL,
                    `type` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `ruleKey` TEXT NOT NULL,
                    `patternInsightId` INTEGER,
                    `optionsJson` TEXT NOT NULL,
                    `status` TEXT NOT NULL,
                    `chosenAction` TEXT,
                    `feedbackNote` TEXT,
                    `createdAtMs` INTEGER NOT NULL,
                    `updatedAtMs` INTEGER NOT NULL,
                    `expiresAtMs` INTEGER
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_insights_status_createdAtMs` ON `insights` (`status`, `createdAtMs`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_insights_ruleKey` ON `insights` (`ruleKey`)"
            )
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MetabolicDatabase {
        return Room.databaseBuilder(
            context,
            MetabolicDatabase::class.java,
            "metabolic_intelligence.db"
        )
            .addMigrations(
                MIGRATION_2_3,
                MIGRATION_3_4,
                MIGRATION_4_5,
                MIGRATION_5_6,
                MIGRATION_6_7,
                MIGRATION_7_8
            )
            .build()
    }

    @Provides
    fun provideGlucoseDao(db: MetabolicDatabase): GlucoseDao = db.glucoseDao()

    @Provides
    fun provideMealDao(db: MetabolicDatabase): MealDao = db.mealDao()

    @Provides
    fun provideInsulinDao(db: MetabolicDatabase): InsulinDao = db.insulinDao()

    @Provides
    fun provideContextEventDao(db: MetabolicDatabase): ContextEventDao = db.contextEventDao()

    @Provides
    fun provideProfileDao(db: MetabolicDatabase): ProfileDao = db.profileDao()

    @Provides
    fun provideTacoDao(db: MetabolicDatabase): TacoDao = db.tacoDao()

    @Provides
    fun provideChatDao(db: MetabolicDatabase): ChatDao = db.chatDao()

    @Provides
    fun provideInsightDao(db: MetabolicDatabase): InsightDao = db.insightDao()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindMetabolicRepository(impl: MetabolicRepositoryImpl): MetabolicRepository
}
