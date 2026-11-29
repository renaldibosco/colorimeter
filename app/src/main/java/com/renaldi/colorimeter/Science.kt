package com.renaldi.colorimeter

import kotlin.math.abs
import kotlin.math.log10

/**
 * The measurement science for the colorimeter.
 *
 * A coloured solution absorbs light. The more concentrated it is, the less light
 * reaches the detector. Beer-Lambert law:  A = -log10(I / I0) = e * c * l
 * so absorbance A rises in a straight line with concentration c.
 *
 * Here the detector is the phone camera and I is the mean pixel value of one
 * colour channel inside a small region of the frame.
 */

enum class Channel(val label: String) {
    RED("Red"),
    GREEN("Green"),
    BLUE("Blue")
}

data class Rgb(val r: Double, val g: Double, val b: Double) {
    fun channel(c: Channel): Double = when (c) {
        Channel.RED -> r
        Channel.GREEN -> g
        Channel.BLUE -> b
    }

    companion object {
        val ZERO = Rgb(0.0, 0.0, 0.0)
    }
}

/** Absorbance of a sample against a blank, for one channel. */
fun absorbance(sample: Double, blank: Double): Double {
    val i = sample.coerceAtLeast(1.0)
    val i0 = blank.coerceAtLeast(1.0)
    return -log10(i / i0)
}

/** A standard of known concentration. Raw RGB is stored so re-blanking recomputes everything. */
data class Standard(val concentration: Double, val rgb: Rgb)

data class Fit(val slope: Double, val intercept: Double, val r2: Double, val n: Int) {
    /** Invert the calibration line to read concentration from absorbance. */
    fun concentrationOf(a: Double): Double? =
        if (slope == 0.0) null else (a - intercept) / slope
}

/** Ordinary least squares through (x, y) points. */
fun fitLine(points: List<Pair<Double, Double>>): Fit? {
    if (points.size < 2) return null
    val n = points.size
    val meanX = points.sumOf { it.first } / n
    val meanY = points.sumOf { it.second } / n
    var sxx = 0.0
    var sxy = 0.0
    var syy = 0.0
    for ((x, y) in points) {
        val dx = x - meanX
        val dy = y - meanY
        sxx += dx * dx
        sxy += dx * dy
        syy += dy * dy
    }
    if (sxx <= 0.0) return null
    val slope = sxy / sxx
    val intercept = meanY - slope * meanX
    val r2 = if (syy <= 0.0) 1.0 else (sxy * sxy) / (sxx * syy)
    return Fit(slope, intercept, r2, n)
}

fun fitFor(standards: List<Standard>, blank: Rgb, c: Channel): Fit? =
    fitLine(standards.map { it.concentration to absorbance(it.rgb.channel(c), blank.channel(c)) })

/**
 * Pick the channel the dye actually absorbs: the one whose calibration line is
 * steepest and straightest. A yellow solution absorbs blue, so Blue wins.
 */
fun bestChannel(standards: List<Standard>, blank: Rgb): Channel? {
    var best: Channel? = null
    var bestScore = 0.0
    for (c in Channel.entries) {
        val f = fitFor(standards, blank, c) ?: continue
        val score = abs(f.slope) * f.r2
        if (score > bestScore) {
            bestScore = score
            best = c
        }
    }
    return best
}
