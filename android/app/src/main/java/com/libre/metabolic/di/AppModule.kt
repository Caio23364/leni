package com.libre.metabolic.di

import android.content.Context
import androidx.room.Room
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.data.local.db.GlucoseDao
import com.libre.metabolic.data.local.db.MetabolicDatabase
import com.libre.metabolic.data.remote.MetabolicApiService
import com.libre.metabolic.data.repository.MetabolicRepositoryImpl
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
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
    fun provideOkHttpClient(preferencesManager: PreferencesManager): OkHttpClient {
        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }
        return OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val dynamicBase = runBlocking { preferencesManager.getServerUrl() }.toHttpUrlOrNull()
                val newUrl = if (dynamicBase != null) {
                    original.url.newBuilder()
                        .scheme(dynamicBase.scheme)
                        .host(dynamicBase.host)
                        .port(dynamicBase.port)
                        .build()
                } else {
                    original.url
                }
                chain.proceed(original.newBuilder().url(newUrl).build())
            }
            .addInterceptor(logging)
            .build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(okHttpClient: OkHttpClient, json: Json): Retrofit {
        return Retrofit.Builder()
            .baseUrl(PreferencesManager.DEFAULT_SERVER_URL)
            .client(okHttpClient)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
    }

    @Provides
    @Singleton
    fun provideMetabolicApiService(retrofit: Retrofit): MetabolicApiService {
        return retrofit.create(MetabolicApiService::class.java)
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
}

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {
    @Binds
    @Singleton
    abstract fun bindMetabolicRepository(impl: MetabolicRepositoryImpl): MetabolicRepository
}
