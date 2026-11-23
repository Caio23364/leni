package com.libre.metabolic.data.remote

import com.libre.metabolic.data.remote.dto.CalibrateRequestDto
import com.libre.metabolic.data.remote.dto.ChartDataResponseDto
import com.libre.metabolic.data.remote.dto.ChatResponseDto
import com.libre.metabolic.data.remote.dto.ContextEventRequestDto
import com.libre.metabolic.data.remote.dto.DashboardResponseDto
import com.libre.metabolic.data.remote.dto.GenericStatusDto
import com.libre.metabolic.data.remote.dto.HealthConnectSyncRequestDto
import com.libre.metabolic.data.remote.dto.HealthConnectSyncResponseDto
import com.libre.metabolic.data.remote.dto.InsightsResponseDto
import com.libre.metabolic.data.remote.dto.InsulinRequestDto
import com.libre.metabolic.data.remote.dto.MealRequestDto
import com.libre.metabolic.data.remote.dto.ProfileDto
import com.libre.metabolic.data.remote.dto.ProfileUpdateRequestDto
import com.libre.metabolic.data.remote.dto.TimelineResponseDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface MetabolicApiService {
    @GET("api/dashboard")
    suspend fun getDashboard(): DashboardResponseDto

    @GET("api/chart-data")
    suspend fun getChartData(): ChartDataResponseDto

    @GET("api/insights")
    suspend fun getInsights(): InsightsResponseDto

    @GET("api/timeline")
    suspend fun getTimeline(): TimelineResponseDto

    @POST("api/sync")
    suspend fun syncLibre(): GenericStatusDto

    @POST("api/sync/health-connect")
    suspend fun syncHealthConnect(@Body body: HealthConnectSyncRequestDto): HealthConnectSyncResponseDto

    @POST("api/calibrate")
    suspend fun calibrate(@Body body: CalibrateRequestDto): GenericStatusDto

    @POST("api/manual/meal")
    suspend fun recordMeal(@Body body: MealRequestDto): GenericStatusDto

    @POST("api/manual/insulin")
    suspend fun recordInsulin(@Body body: InsulinRequestDto): GenericStatusDto

    @POST("api/events")
    suspend fun recordContextEvent(@Body body: ContextEventRequestDto): GenericStatusDto

    @DELETE("api/events/{category}/{id}")
    suspend fun deleteEvent(
        @Path("category") category: String,
        @Path("id") id: Long
    ): GenericStatusDto

    @Multipart
    @POST("api/chat")
    suspend fun sendChat(
        @Part("history") historyJson: RequestBody,
        @Part file: MultipartBody.Part? = null
    ): ChatResponseDto

    @GET("api/profile")
    suspend fun getProfile(): ProfileDto

    @POST("api/profile")
    suspend fun updateProfile(@Body body: ProfileUpdateRequestDto): GenericStatusDto
}
