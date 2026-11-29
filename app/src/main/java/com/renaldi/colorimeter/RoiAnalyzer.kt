package com.renaldi.colorimeter

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * Averages the RGB values over a centred square region of every camera frame.
 * Averaging thousands of pixels is what makes the reading steady enough to use.
 */
class RoiAnalyzer(
    private val roiFraction: Double = 0.25,
    private val onFrame: (Rgb) -> Unit
) : ImageAnalysis.Analyzer {

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val width = image.width
            val height = image.height

            // A true square, so the on-screen guide box matches what is measured.
            val side = (minOf(width, height) * roiFraction).toInt().coerceAtLeast(8)
            val startX = (width - side) / 2
            val startY = (height - side) / 2
            val endX = (startX + side).coerceAtMost(width)
            val endY = (startY + side).coerceAtMost(height)

            var sumR = 0L
            var sumG = 0L
            var sumB = 0L
            var count = 0L
            val row = ByteArray(rowStride)

            for (y in startY until endY) {
                val offset = y * rowStride
                if (offset + rowStride > buffer.capacity()) break
                buffer.position(offset)
                buffer.get(row, 0, rowStride)
                for (x in startX until endX) {
                    val i = x * pixelStride
                    if (i + 2 >= rowStride) break
                    sumR += (row[i].toInt() and 0xFF)
                    sumG += (row[i + 1].toInt() and 0xFF)
                    sumB += (row[i + 2].toInt() and 0xFF)
                    count++
                }
            }

            if (count > 0) {
                onFrame(
                    Rgb(
                        sumR.toDouble() / count,
                        sumG.toDouble() / count,
                        sumB.toDouble() / count
                    )
                )
            }
        } catch (_: Throwable) {
            // A dropped frame is harmless; the next one arrives in milliseconds.
        } finally {
            image.close()
        }
    }
}
