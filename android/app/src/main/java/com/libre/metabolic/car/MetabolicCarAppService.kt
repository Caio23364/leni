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
import com.libre.metabolic.domain.model.GlucoseReading
import com.libre.metabolic.domain.repository.MetabolicRepository
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant
import kotlin.math.roundToInt

@EntryPoint
@InstallIn(SingletonComponent::class)
interface CarRepositoryEntryPoint {
    fun repository(): MetabolicRepository
}

class MetabolicCarAppService : CarAppService() {
    override fun createHostValidator(): HostValidator {
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR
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

    private val repository: MetabolicRepository by lazy {
        EntryPointAccessors.fromApplication(
            carContext.applicationContext,
            CarRepositoryEntryPoint::class.java
        ).repository()
    }

    private var latestReading: GlucoseReading? = null
    private var previousReading: GlucoseReading? = null
    private var activeInsulinUnits: Double = 0.0
    private var isLoading: Boolean = true

    init {
        refreshData(syncRemote = false)
    }

    private fun refreshData(syncRemote: Boolean) {
        isLoading = true
        invalidate()
        lifecycleScope.launch {
            if (syncRemote) {
                repository.syncLibre()
            }
            val chart = repository.getChartData().getOrNull()
            val dash = repository.getDashboard().getOrNull()
            val history = chart?.history.orEmpty()
            latestReading = history.lastOrNull()
            previousReading = if (history.size >= 2) history[history.size - 2] else null
            activeInsulinUnits = dash?.activeInsulin?.activeUnits ?: 0.0
            isLoading = false
            invalidate()
        }
    }

    private fun quickLogHypoCarb() {
        lifecycleScope.launch {
            repository.recordMeal(15.0, "Carbo Rápido 15g (Android Auto)")
            CarToast.makeText(carContext, "15g de carboidrato registrado!", CarToast.LENGTH_SHORT).show()
            refreshData(syncRemote = false)
        }
    }

    override fun onGetTemplate(): Template {
        val paneBuilder = Pane.Builder()

        if (isLoading && latestReading == null) {
            paneBuilder.setLoading(true)
        } else {
            val latest = latestReading
            val line1Title = if (latest != null) {
                "${latest.value.toInt()} mg/dL ${latest.trend.arrow} (${latest.trend.label})"
            } else {
                "-- mg/dL • Sem leitura recente"
            }

            val minsAgo = latest?.let {
                Duration.between(it.timestamp, Instant.now()).toMinutes().coerceAtLeast(0)
            }
            val delta = if (latest != null && previousReading != null) {
                val d = (latest.value - previousReading!!.value).roundToInt()
                if (d >= 0) "+$d mg/dL" else "$d mg/dL"
            } else "--"

            val line2Subtitle = if (minsAgo != null) {
                "Há $minsAgo min • Δ $delta • IOB ${activeInsulinUnits}U"
            } else {
                "Toque em Atualizar Agora para buscar dados"
            }

            val statusNote = when {
                latest == null -> "Sincronize seu sensor Libre, Health Connect ou Nightscout."
                latest.value < 70.0 -> "⚠️ HIPOGLICEMIA: Pare o veículo com segurança e ingira 15g de carboidrato rápido."
                latest.value > 250.0 -> "⚠️ HIPERGLICEMIA SEVERA: Hidrate-se e monitore cetonas."
                latest.value > 180.0 -> "Acima do alvo (70–180 mg/dL)."
                else -> "Dentro da faixa-alvo ideal (70–180 mg/dL)."
            }

            paneBuilder.addRow(
                Row.Builder()
                    .setTitle(line1Title)
                    .addText(line2Subtitle)
                    .build()
            )

            paneBuilder.addRow(
                Row.Builder()
                    .setTitle("Status de Condução")
                    .addText(statusNote)
                    .build()
            )

            paneBuilder.addAction(
                Action.Builder()
                    .setTitle("Atualizar Agora")
                    .setOnClickListener { refreshData(syncRemote = true) }
                    .build()
            )

            paneBuilder.addAction(
                Action.Builder()
                    .setTitle("+15g Carbo")
                    .setOnClickListener { quickLogHypoCarb() }
                    .build()
            )
        }

        val actionStrip = ActionStrip.Builder()
            .addAction(
                Action.Builder()
                    .setTitle("Sync")
                    .setOnClickListener { refreshData(syncRemote = true) }
                    .build()
            )
            .build()

        return PaneTemplate.Builder(paneBuilder.build())
            .setTitle("Metabolic Intelligence")
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actionStrip)
            .build()
    }
}
