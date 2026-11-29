package com.renaldi.colorimeter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class Reading(
    val absorbance: Double,
    val concentration: Double?,
    val rgb: Rgb,
    val channel: Channel,
    val timeMs: Long
)

/**
 * Holds everything the screen shows, and saves the calibration so it survives
 * closing the app. That matters: you calibrate once and measure all day.
 */
class AppState(context: Context) {

    private val prefs = context.getSharedPreferences("colorimeter", Context.MODE_PRIVATE)

    var live by mutableStateOf(Rgb.ZERO)
    var blank by mutableStateOf<Rgb?>(null)
    var autoChannel by mutableStateOf(true)
    var manualChannel by mutableStateOf(Channel.GREEN)
    var unit by mutableStateOf("ppm")
    var torch by mutableStateOf(false)
    var exposureLocked by mutableStateOf(false)

    val standards = mutableStateListOf<Standard>()
    val log = mutableStateListOf<Reading>()

    init {
        load()
    }

    /** The channel in use: chosen automatically from the calibration, or forced by the user. */
    val channel: Channel
        get() = if (autoChannel) {
            val b = blank
            (if (b != null) bestChannel(standards, b) else null) ?: manualChannel
        } else {
            manualChannel
        }

    val fit: Fit?
        get() = blank?.let { fitFor(standards, it, channel) }

    /** Absorbance of whatever the camera is looking at right now. */
    val liveAbsorbance: Double?
        get() = blank?.let { absorbance(live.channel(channel), it.channel(channel)) }

    val liveConcentration: Double?
        get() {
            val a = liveAbsorbance ?: return null
            val f = fit ?: return null
            return f.concentrationOf(a)
        }

    fun setBlank() {
        blank = live
        save()
    }

    fun addStandard(concentration: Double) {
        standards.add(Standard(concentration, live))
        standards.sortBy { it.concentration }
        save()
    }

    fun removeStandard(index: Int) {
        if (index in standards.indices) {
            standards.removeAt(index)
            save()
        }
    }

    fun clearCalibration() {
        standards.clear()
        blank = null
        save()
    }

    fun record() {
        val a = liveAbsorbance ?: return
        log.add(0, Reading(a, liveConcentration, live, channel, System.currentTimeMillis()))
        while (log.size > 50) log.removeAt(log.size - 1)
    }

    fun csv(): String = buildString {
        appendLine("Colorimeter export")
        appendLine("channel,${channel.label}")
        appendLine("unit,$unit")
        blank?.let { appendLine("blank_rgb,${fmt(it.r)},${fmt(it.g)},${fmt(it.b)}") }
        fit?.let { appendLine("slope,${fmt(it.slope)},intercept,${fmt(it.intercept)},r2,${fmt(it.r2)},n,${it.n}") }
        appendLine()
        appendLine("standards")
        appendLine("concentration,R,G,B,absorbance")
        val b = blank
        for (s in standards) {
            val a = if (b != null) fmt(absorbance(s.rgb.channel(channel), b.channel(channel))) else ""
            appendLine("${fmt(s.concentration)},${fmt(s.rgb.r)},${fmt(s.rgb.g)},${fmt(s.rgb.b)},$a")
        }
        appendLine()
        appendLine("readings")
        appendLine("time_ms,R,G,B,absorbance,concentration")
        for (r in log) {
            appendLine(
                "${r.timeMs},${fmt(r.rgb.r)},${fmt(r.rgb.g)},${fmt(r.rgb.b)}," +
                    "${fmt(r.absorbance)},${r.concentration?.let { fmt(it) } ?: ""}"
            )
        }
    }

    private fun save() {
        val b = blank
        prefs.edit()
            .putString("blank", if (b == null) "" else "${b.r},${b.g},${b.b}")
            .putString("standards", standards.joinToString(";") {
                "${it.concentration},${it.rgb.r},${it.rgb.g},${it.rgb.b}"
            })
            .putString("unit", unit)
            .apply()
    }

    private fun load() {
        prefs.getString("blank", "")?.takeIf { it.isNotBlank() }?.let { raw ->
            val p = raw.split(",").mapNotNull { it.toDoubleOrNull() }
            if (p.size == 3) blank = Rgb(p[0], p[1], p[2])
        }
        prefs.getString("standards", "")?.takeIf { it.isNotBlank() }?.split(";")?.forEach { row ->
            val p = row.split(",").mapNotNull { it.toDoubleOrNull() }
            if (p.size == 4) standards.add(Standard(p[0], Rgb(p[1], p[2], p[3])))
        }
        standards.sortBy { it.concentration }
        prefs.getString("unit", "ppm")?.let { unit = it }
    }
}

fun fmt(v: Double, dp: Int = 3): String = String.format("%.${dp}f", v)
