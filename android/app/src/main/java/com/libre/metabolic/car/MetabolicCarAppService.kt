package com.libre.metabolic.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.Pane
import androidx.car.app.model.PaneTemplate
import androidx.car.app.model.Row
import androidx.car.app.model.Template
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.lifecycleScope
import com.libre.metabolic.BuildConfig
import com.libre.metabolic.R
import com.libre.metabolic.data.local.CarConfig
import com.libre.metabolic.data.local.PreferencesManager
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.model.MetabolicProfile
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CarRepositoryEntryPoint {
    fun repository(): MetabolicRepository
    fun preferencesManager(): PreferencesManager
}

class MetabolicCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        return if (BuildConfig.DEBUG) {
            HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
        } else {
            HostValidator.Builder(applicationContext)
                .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample)
                .build()
        }
    }

    override fun onCreateSession(): Session {
        return object : Session() {
            override fun onCreateScreen(intent: Intent): Screen {
                return MetabolicCarScreen(carContext)
            }
        }
    }
}

class MetabolicCarScreen(carContext: CarContext) : Screen(carContext) {

    private val entryPoint: CarRepositoryEntryPoint by lazy {
        EntryPointAccessors.fromApplication(
            carContext.applicationContext,
            CarRepositoryEntryPoint::class.java
        )
    }

    private val repository: MetabolicRepository get() = entryPoint.repository()
    private val preferencesManager: PreferencesManager get() = entryPoint.preferencesManager()

    private var latestReading: GlucoseReading? = null
    private var previousReading: GlucoseReading? = null
    private var activeInsulinUnits: Double = 0.0
    private var profile: MetabolicProfile = MetabolicProfile()
    private var carConfig: CarConfig = CarConfig()
    private var hyperAlertThreshold: Double = 250.0
    private var isLoading: Boolean = true
    private var refreshJob: Job? = null

    init {
        refreshData(syncRemote = false)
    }

    private fun refreshData(syncRemote: Boolean) {
        refreshJob?.cancel()
        isLoading = true
        invalidate()
        refreshJob = lifecycleScope.launch {
            try {
                if (syncRemote) {
                    repository.syncLibre()
                }
                carConfig = preferencesManager.getCarConfig()
                hyperAlertThreshold = preferencesManager.getAlertAndCalcConfig().hyperAlertThreshold
                val chart = repository.getChartData().getOrNull()
                val iob = repository.getActiveInsulin().getOrNull()
                val userProfile = repository.getProfile().getOrNull()
                val history = chart?.history.orEmpty()
                latestReading = history.lastOrNull()
                previousReading = if (history.size >= 2) history[history.size - 2] else null
                activeInsulinUnits = iob?.activeUnits ?: 0.0
                profile = userProfile ?: MetabolicProfile()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep last known snapshot on transient refresh errors
            } finally {
                isLoading = false
                invalidate()
            }
        }
    }

    private fun quickLogHypoCarb() {
        lifecycleScope.launch {
            val grams = carConfig.quickCarbGrams
            val desc = carContext.getString(R.string.car_quick_carb_desc, grams.toInt())
            repository.recordMeal(grams, desc)
            val msg = carContext.getString(R.string.car_toast_carb_logged, grams.toInt())
            CarToast.makeText(carContext, msg, CarToast.LENGTH_SHORT).show()
            refreshData(syncRemote = false)
        }
    }

    override fun onGetTemplate(): Template {
        val paneBuilder = Pane.Builder()

        if (isLoading && latestReading == null) {
            paneBuilder.setLoading(true)
        } else if (!carConfig.moduleEnabled) {
            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.car_module_disabled_title))
                    .addText(carContext.getString(R.string.car_module_disabled_sub))
                    .build()
            )
        } else {
            val latest = latestReading
            val line1Title = if (latest != null) {
                "${latest.value.toInt()} mg/dL ${latest.trend.arrow} (${latest.trend.label})"
            } else {
                carContext.getString(R.string.car_no_reading)
            }

            val minsAgo = latest?.let {
                Duration.between(it.timestamp, Instant.now()).toMinutes().coerceAtLeast(0)
            }
            val delta = if (latest != null && previousReading != null) {
                val d = (latest.value - previousReading!!.value).roundToInt()
                if (d >= 0) "+$d mg/dL" else "$d mg/dL"
            } else "--"

            val iobPart = if (carConfig.showIob) " • IOB ${activeInsulinUnits}U" else ""
            val line2Subtitle = if (minsAgo != null) {
                carContext.getString(R.string.car_subtitle_format, minsAgo, delta, iobPart)
            } else {
                carContext.getString(R.string.car_tap_refresh)
            }

            val statusNote = when {
                latest == null -> carContext.getString(R.string.car_status_no_data)
                latest.value < profile.targetMin -> carContext.getString(R.string.car_status_hypo)
                latest.value > hyperAlertThreshold -> carContext.getString(R.string.car_status_severe_hyper)
                latest.value > profile.targetMax -> carContext.getString(R.string.car_status_above_target)
                else -> carContext.getString(R.string.car_status_in_range)
            }

            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(line1Title)
                    .addText(line2Subtitle)
                    .build()
            )

            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(carContext.getString(R.string.car_driving_status_title))
                    .addText(statusNote)
                    .build()
            )

            paneBuilder.addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.car_action_refresh))
                    .setOnClickListener { refreshData(syncRemote = true) }
                    .build()
            )

            paneBuilder.addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.car_action_quick_carb, carConfig.quickCarbGrams.toInt()))
                    .setOnClickListener { quickLogHypoCarb() }
                    .build()
            )
        }

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle(carContext.getString(R.string.action_sync))
                    .setOnClickListener { refreshData(syncRemote = true) }
                    .build()
            )
            .build()

        return PaneTemplate.Builder(paneBuilder.build())
            .setTitle(carContext.getString(R.string.app_name))
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actionStrip)
            .build()
    }
}
