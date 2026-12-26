package com.libre.metabolic.domain.repository

import com.libre.metabolic.data.health.HealthConnectSyncSummary
import com.libre.metabolic.data.remote.ToolExecutionResult
import kotlinx.serialization.json.JsonObject
import com.libre.metabolic.domain.model.ActiveInsulin
import com.libre.metabolic.domain.model.ChartData
import com.libre.metabolic.domain.model.ChatMessage
import com.libre.metabolic.domain.model.ChatReply
import com.libre.metabolic.domain.model.ChatSession
import com.libre.metabolic.domain.model.DashboardState
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.InsightActionReceipt
import com.libre.metabolic.domain.model.InsightDecision
import com.libre.metabolic.domain.model.InsightItem
import com.libre.metabolic.domain.model.InsulinConsumptionReport
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.domain.model.TimelineEvent
import com.libre.metabolic.domain.model.VetoedInsightInfo
import kotlinx.coroutines.flow.Flow
import java.io.File

interface MetabolicRepository {
    fun observeLatestReadings(): Flow<List<GlucoseReading>>
    fun observeActiveInsightsSignal(): Flow<Int>
    fun observeVetoedInsights(): Flow<List<VetoedInsightInfo>>
    suspend fun getDashboard(): Result<DashboardState>
    suspend fun getActiveInsulin(): Result<ActiveInsulin>
    suspend fun getInsulinConsumption(): Result<InsulinConsumptionReport>
    suspend fun getChartData(): Result<ChartData>
    suspend fun getInsights(): Result<List<InsightItem>>
    suspend fun respondToInsight(
        insight: InsightItem,
        decision: InsightDecision,
        chosenOption: String? = null,
        note: String? = null
    ): Result<InsightActionReceipt>
    suspend fun undoInsightResponse(receipt: InsightActionReceipt): Result<Unit>
    suspend fun restoreVetoedInsight(insightEntityId: Long): Result<Unit>
    suspend fun createAiInsight(
        title: String?,
        text: String,
        type: String = "info",
        topicKey: String? = null,
        options: List<String> = emptyList(),
        source: String = "ai"
    ): Result<InsightItem>
    suspend fun getInsightGuidanceForAiPrompt(): String
    suspend fun getTimeline(): Result<List<TimelineEvent>>
    suspend fun getLatestGlucoseReading(): Result<GlucoseReading?>
    suspend fun syncLibre(): Result<Unit>
    suspend fun runPeriodicAiInsightIfDue(): Result<Boolean>
    suspend fun syncHealthConnectToBackend(): Result<Int>
    suspend fun syncHealthConnectDetailed(): Result<HealthConnectSyncSummary>
    suspend fun calibrateGlucose(value: Double): Result<Unit>
    suspend fun recordMeal(carbs: Double?, description: String?): Result<Unit>
    suspend fun recordInsulin(units: Double?, type: String): Result<Unit>
    suspend fun recordContextEvent(
        insightId: Long,
        answer: String,
        description: String?,
        alertPrompt: String? = null
    ): Result<Unit>
    suspend fun deleteEvent(category: String, id: Long): Result<Unit>
    suspend fun sendChatMessage(history: List<ChatMessage>, attachment: File?): Result<ChatReply>
    suspend fun executeAiTool(name: String, args: JsonObject?): ToolExecutionResult
    fun observeChatSessions(): Flow<List<ChatSession>>
    fun observeChatMessages(sessionId: String): Flow<List<ChatMessage>>
    suspend fun createChatSession(title: String = ""): Result<ChatSession>
    suspend fun appendChatMessage(sessionId: String, message: ChatMessage): Result<Unit>
    suspend fun deleteChatSession(sessionId: String): Result<Unit>
    suspend fun clearAllChatSessions(): Result<Unit>
    suspend fun migrateLegacyChatSessions(): Result<Unit>
    suspend fun extractMemoriesFromChat(messages: List<ChatMessage>): Result<Unit>
    suspend fun getProfile(): Result<MetabolicProfile>
    suspend fun updateProfile(
        age: Int?,
        weight: Double?,
        heightCm: Double? = null,
        targetMin: Double = 70.0,
        targetMax: Double = 180.0
    ): Result<Unit>
}
