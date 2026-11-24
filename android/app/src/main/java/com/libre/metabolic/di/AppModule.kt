package com.libre.metabolic.di

import android.content.Context
import androidx.room.Room
import com.libre.metabolic.BuildConfig
import com.libre.metabolic.data.local.db.ContextEventDao
import com.libre.metabolic.data.local.db.GlucoseDao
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
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): MetabolicDatabase {
        return Room.databaseBuilder(
            context,
            MetabolicDatabase::class.java,
            "metabolic_intelligence.db"
        ).fallbackToDestructiveMigration().build()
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
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindMetabolicRepository(impl: MetabolicRepositoryImpl): MetabolicRepository
}
