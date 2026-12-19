package com.sailxx.kalendar

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RenderNode
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import java.time.LocalDate

class ChristmasWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = SnowEngine()

    private inner class SnowEngine : Engine() {
        private val handler = Handler(Looper.getMainLooper())
        private val frame = Runnable { drawFrame() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val bounds = Rect()
        private val preferences by lazy { getSharedPreferences("kalendar", MODE_PRIVATE) }
        private val settings by lazy { Settings.of(this@ChristmasWallpaperService) }
        private val snow by lazy { Snowfall(settings.christmasPalette.snow) }
        private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "christmasPalette" -> {
                    snow.color = settings.christmasPalette.snow
                    invalidateCalendar()
                }
                "design", "size", "place", "lang" -> invalidateCalendar()
            }
        }
        private var calendar: Bitmap? = null
        private var displayList: RenderNode? = null
        private var date: LocalDate = LocalDate.now()
        private var nextDateCheck = 0L
        private var visible = false
        private var ready = false

        override fun onCreate(holder: SurfaceHolder) {
            super.onCreate(holder)
            setOffsetNotificationsEnabled(false)
            preferences.registerOnSharedPreferenceChangeListener(listener)
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            bounds.set(0, 0, width, height)
            invalidateCalendar()
            ready = width > 0 && height > 0
            drawFrame()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            handler.removeCallbacks(frame)
            if (visible) drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            ready = false
            handler.removeCallbacks(frame)
            invalidateCalendar()
            super.onSurfaceDestroyed(holder)
        }

        override fun onDestroy() {
            ready = false
            handler.removeCallbacks(frame)
            preferences.unregisterOnSharedPreferenceChangeListener(listener)
            invalidateCalendar()
            super.onDestroy()
        }

        private fun invalidateCalendar() {
            calendar = null
            displayList = null
        }

        private fun drawFrame() {
            handler.removeCallbacks(frame)
            if (!ready || !surfaceHolder.surface.isValid) return
            val now = SystemClock.uptimeMillis()
            if (now >= nextDateCheck) {
                val current = LocalDate.now()
                if (current != date) invalidateCalendar()
                date = current
                nextDateCheck = now + 15_000
            }
            val canvas = try {
                surfaceHolder.lockHardwareCanvas()
            } catch (_: IllegalStateException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
            if (canvas != null) {
                try {
                    val w = bounds.width()
                    val h = bounds.height()
                    if (Build.VERSION.SDK_INT >= 29) {
                        val layer = displayList ?: RenderNode("Christmas calendar").apply {
                            setPosition(0, 0, w, h)
                            val recording = beginRecording()
                            try {
                                Wallpaper.drawChristmas(this@ChristmasWallpaperService, recording, w, h, date)
                            } finally {
                                endRecording()
                            }
                        }.also { displayList = it }
                        canvas.drawRenderNode(layer)
                    } else {
                        val image = calendar ?: Wallpaper.render(
                            this@ChristmasWallpaperService, w, h, date, christmas = true,
                        ).also { calendar = it }
                        canvas.drawBitmap(image, null, bounds, paint)
                    }
                    if (ValueAnimator.areAnimatorsEnabled()) snow.draw(canvas, w, h, now)
                } finally {
                    surfaceHolder.unlockCanvasAndPost(canvas)
                }
            }
            if (visible) {
                val interval = if (ValueAnimator.areAnimatorsEnabled()) 34L else 1_000L
                handler.postAtTime(frame, maxOf(now + interval, SystemClock.uptimeMillis()))
            }
        }
    }
}
