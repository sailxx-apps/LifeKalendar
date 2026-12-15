package com.sailxx.kalendar

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import kotlin.math.sin
import kotlin.random.Random

internal class Snowfall(var color: Int, private val opacity: Float = 1f) {
    private data class Flake(
        val x: Float,
        val y: Float,
        val radius: Float,
        val speed: Float,
        val phase: Float,
        val opacity: Int,
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val started = SystemClock.uptimeMillis()
    private val flakes = Random(23).run {
        List(60) {
            val depth = nextFloat()
            Flake(
                nextFloat(), nextFloat(), 0.00085f + depth * 0.00225f,
                0.016f + depth * 0.028f, nextFloat() * 6.28f, (56 + depth * 91).toInt(),
            )
        }
    }

    fun draw(canvas: Canvas, width: Int, height: Int, now: Long = SystemClock.uptimeMillis()) {
        paint.color = color
        val seconds = (now - started).coerceAtLeast(0) / 1000f
        for (flake in flakes) {
            val y = (flake.y + flake.speed * seconds) % 1f
            val x = flake.x + sin(seconds * 0.55f + flake.phase) * 0.018f
            val fade = minOf(y * 20f, (1f - y) * 20f, 1f)
            paint.alpha = (flake.opacity * fade * opacity).toInt()
            canvas.drawCircle(x * width, y * height, flake.radius * width, paint)
        }
    }
}
