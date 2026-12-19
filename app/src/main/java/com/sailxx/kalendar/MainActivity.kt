package com.sailxx.kalendar

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.app.TimePickerDialog
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.TransitionDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.time.LocalDate
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs

class MainActivity : Activity() {
    private enum class SettingsSection {
        LANGUAGE, DESIGN, THEME, SIZE, POSITION, TARGET, LABELS, ACCENT, TEXT, MODE, DAY, NIGHT, FESTIVE_PALETTE, CHRISTMAS,
    }

    private class SettingsState(var expanded: SettingsSection? = null, var advanced: Boolean = false)

    private data class InterfaceColors(
        val background: Int, val card: Int, val tile: Int, val line: Int,
        val ink: Int, val muted: Int, val accent: Int, val selected: Int,
        val accentFill: Int = accent,
    )

    private lateinit var s: Settings
    private lateinit var root: FrameLayout
    private lateinit var snowLayer: View
    private val snow = Snowfall(Color.WHITE, opacity = 0.73f)
    private lateinit var calendar: View
    private lateinit var daysNumber: TextView
    private lateinit var daysCaption: TextView
    private lateinit var percentage: TextView
    private lateinit var progress: ProgressDots
    private lateinit var apply: Button
    private lateinit var settingsButton: Button
    private var displayedDate = LocalDate.now()
    private var ui = darkColors
    private val themeCheck = object : Runnable {
        override fun run() {
            if (refreshInterface()) renderCalendar()
            refreshCalendarDate()
            root.postDelayed(this, 30_000)
        }
    }
    private val resumeWallpaper = Runnable {
        if (s.enabled == 1) worker.execute {
            runCatching {
                Wallpaper.apply(this, force = false)
                Wallpaper.schedule(this)
            }
        }
    }
    private var applying = false
    private var activeSettings: SettingsState? = null
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var pendingSettingsWallpaper: ScheduledFuture<*>? = null
    private val easing = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val themeNames get() = listOf(R.string.theme_dark, R.string.theme_red, R.string.theme_light).map(::getString)
    private val modeNames get() = listOf(R.string.mode_fixed, R.string.mode_system, R.string.mode_schedule).map(::getString)
    private val targets get() = listOf(R.string.target_lock, R.string.target_home, R.string.target_both).map(::getString)

    override fun attachBaseContext(base: Context) {
        val language = if (Settings.of(base).appLanguage == 1) Locale.forLanguageTag("ru") else Locale.ENGLISH
        val localized = Configuration(base.resources.configuration).apply { setLocales(LocaleList(language)) }
        super.attachBaseContext(base.createConfigurationContext(localized))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        s = Settings.of(this)
        ui = interfaceColors()
        configureSystemBars()
        val metrics = resources.displayMetrics
        @Suppress("DEPRECATION")
        val screen = android.util.DisplayMetrics().also { windowManager.defaultDisplay.getRealMetrics(it) }
        val wallpaperWidth = minOf(screen.widthPixels, screen.heightPixels)
        val wallpaperHeight = maxOf(screen.widthPixels, screen.heightPixels)
        if (s.width != wallpaperWidth) s.width = wallpaperWidth
        if (s.height != wallpaperHeight) s.height = wallpaperHeight

        val date = LocalDate.now()
        displayedDate = date
        val daysLeft = date.lengthOfYear() - date.dayOfYear
        val fraction = date.dayOfYear.toFloat() / date.lengthOfYear()
        root = FrameLayout(this).apply {
            setOnApplyWindowInsetsListener { v, insets ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                        insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                }
                insets
            }
        }
        val content = column().apply { setPadding(0, px(10), 0, px(10)) }
        root.addView(content, FrameLayout.LayoutParams(
            minOf(metrics.widthPixels, px(520)), -1, Gravity.CENTER_HORIZONTAL
        ))

        calendar = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                if (width > 1 && height > 1) {
                    Wallpaper.drawDashboard(this@MainActivity, canvas, width, height, LocalDate.now(), s.christmas == 1)
                }
            }
        }.apply {
            contentDescription = getString(R.string.calendar_description, date.year, date.dayOfYear)
        }
        content.addView(calendar, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            setMargins(px(14), 0, px(14), px(14))
        })

        val summary = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val countdown = LinearLayout(this).apply { gravity = Gravity.BOTTOM }
        daysNumber = label(daysLeft.toString(), 22f, ui.ink).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        countdown.addView(daysNumber)
        daysCaption = label(resources.getQuantityString(R.plurals.days_left, daysLeft), 13f, ui.muted)
        countdown.addView(daysCaption,
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(6); bottomMargin = px(2) })
        summary.addView(countdown, LinearLayout.LayoutParams(0, -2, 1f))
        val yearProgress = (fraction * 100).toInt()
        percentage = label(getString(R.string.percent, yearProgress), 13f, ui.accent).apply {
            typeface = Typeface.MONOSPACE
            contentDescription = getString(R.string.year_progress, yearProgress)
        }
        summary.addView(percentage)
        content.addView(summary, LinearLayout.LayoutParams(-1, -2).apply {
            setMargins(px(20), 0, px(20), 0)
        })
        progress = ProgressDots(fraction)
        content.addView(progress, LinearLayout.LayoutParams(-1, px(8)).apply {
            setMargins(px(20), px(10), px(20), 0)
        })

        apply = action(applyLabel(), primary = true) { applyWallpaper() }
        content.addView(apply, LinearLayout.LayoutParams(-1, px(54)).apply {
            setMargins(px(20), px(18), px(20), 0)
        })
        settingsButton = action(getString(R.string.settings)) { openSettings() }
        content.addView(settingsButton, LinearLayout.LayoutParams(-1, px(48)).apply {
            setMargins(px(20), px(4), px(20), 0)
        })
        snowLayer = object : View(this) {
            override fun onDraw(canvas: Canvas) {
                if (!ValueAnimator.areAnimatorsEnabled()) return
                snow.draw(canvas, width, height)
                if (windowVisibility == View.VISIBLE && isShown) postInvalidateDelayed(34)
            }
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        root.addView(snowLayer, FrameLayout.LayoutParams(-1, -1))

        setContentView(root)
        refreshInterface(force = true)
        if (state == null && ValueAnimator.areAnimatorsEnabled()) {
            enter(calendar, 3f, 95)
            progress.reveal()
        }
        if (state?.getBoolean("settingsOpen") == true) {
            val expanded = SettingsSection.entries.firstOrNull { it.name == state.getString("settingsSection") }
            root.post { openSettings(SettingsState(expanded, state.getBoolean("settingsAdvanced")), animate = false) }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        activeSettings?.let {
            outState.putBoolean("settingsOpen", true)
            outState.putString("settingsSection", it.expanded?.name)
            outState.putBoolean("settingsAdvanced", it.advanced)
        }
    }

    @Suppress("DEPRECATION")
    private fun configureSystemBars() {
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION,
        )
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 28) window.navigationBarDividerColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
        } else {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onResume() {
        super.onResume()
        if (refreshInterface()) renderCalendar()
        refreshCalendarDate()
        root.postDelayed(themeCheck, 30_000)
        if (s.enabled == 1) root.postDelayed(resumeWallpaper, 160)
    }

    override fun onPause() {
        root.removeCallbacks(themeCheck)
        root.removeCallbacks(resumeWallpaper)
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun renderCalendar() = calendar.invalidate()

    private fun refreshCalendarDate() {
        val date = LocalDate.now()
        if (date == displayedDate) return
        displayedDate = date
        val remaining = date.lengthOfYear() - date.dayOfYear
        val fraction = date.dayOfYear.toFloat() / date.lengthOfYear()
        val percent = (fraction * 100).toInt()
        daysNumber.text = remaining.toString()
        daysCaption.text = resources.getQuantityString(R.plurals.days_left, remaining)
        percentage.text = getString(R.string.percent, percent)
        percentage.contentDescription = getString(R.string.year_progress, percent)
        calendar.contentDescription = getString(R.string.calendar_description, date.year, date.dayOfYear)
        progress.updateFraction(fraction)
        renderCalendar()
    }

    private fun interfaceColors(): InterfaceColors {
        if (s.christmas == 1) return christmasColors.getValue(s.christmasPalette)
        val base = themeColors[Wallpaper.theme(this)]
        val fill = s.wallpaperAccent.takeIf { it != 0 } ?: base.accentFill
        val selected = mixColor(base.tile, fill, 0.16f)
        val readableInk = accentInk(selected)
        // Keep the wallpaper hue in small labels, adjusting its lightness for contrast.
        var blend = 0f
        var accent = fill
        while (blend < 1f && minOf(contrast(accent, selected), contrast(accent, base.background)) < 4.5f) {
            blend = (blend + 0.1f).coerceAtMost(1f)
            accent = mixColor(fill, readableInk, blend)
        }
        return base.copy(accent = accent, selected = selected, accentFill = fill)
    }

    private fun mixColor(from: Int, to: Int, fraction: Float) = Color.rgb(
        (Color.red(from) + (Color.red(to) - Color.red(from)) * fraction).toInt(),
        (Color.green(from) + (Color.green(to) - Color.green(from)) * fraction).toInt(),
        (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * fraction).toInt(),
    )

    private fun contrast(a: Int, b: Int): Float {
        val first = Color.luminance(a)
        val second = Color.luminance(b)
        return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    }

    private fun accentInk(fill: Int) = if (Color.luminance(fill) >= 0.179f) Color.BLACK else Color.WHITE

    @Suppress("DEPRECATION")
    private fun refreshInterface(force: Boolean = false, animate: Boolean = false): Boolean {
        val colors = interfaceColors()
        if (!force && colors == ui) return false
        val backgroundChanged = colors.background != ui.background
        ui = colors
        val festive = s.christmasPalette.takeIf { s.christmas == 1 }
        if (force || backgroundChanged) {
            changeBackground(root, festive?.background() ?: ColorDrawable(ui.background), animate)
        }
        snowLayer.visibility = if (festive != null) View.VISIBLE else View.GONE
        if (festive != null) {
            snow.color = festive.snow
            snowLayer.invalidate()
        }
        daysNumber.setTextColor(ui.ink)
        daysCaption.setTextColor(ui.muted)
        percentage.setTextColor(ui.accent)
        val standard = festive == null
        settingsButton.setTextColor(if (standard) ui.ink else ui.muted)
        settingsButton.background = ripple(if (standard) ui.card else Color.TRANSPARENT, 15)
        styleAction(apply, primary = true)
        progress.invalidate()
        val light = ui.background == lightColors.background
        if (Build.VERSION.SDK_INT >= 30) {
            val bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) bars else 0, bars)
        } else {
            val bars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            val layoutFlags = window.decorView.systemUiVisibility and bars.inv()
            window.decorView.systemUiVisibility = if (light) layoutFlags or bars else layoutFlags
        }
        return true
    }

    private inner class ProgressDots(private var fraction: Float) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var shown = fraction
        private var revealAnimator: ValueAnimator? = null

        fun updateFraction(value: Float) {
            revealAnimator?.cancel()
            fraction = value
            shown = value
            invalidate()
        }

        fun reveal() {
            shown = 0f
            revealAnimator = ValueAnimator.ofFloat(0f, fraction).apply {
                duration = 110
                interpolator = easing
                addUpdateListener {
                    shown = it.animatedValue as Float
                    invalidate()
                }
                start()
            }
        }

        override fun onDetachedFromWindow() {
            revealAnimator?.cancel()
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val quarterGap = px(5).toFloat().coerceAtMost(width / 12f)
            val step = (width - 3 * quarterGap) / 52f
            val radius = minOf(step * 0.30f, height * 0.29f)
            for (week in 0 until 52) {
                paint.color = if (week + 0.5f <= shown * 52) ui.accent else ui.line
                canvas.drawCircle((week + 0.5f) * step + week / 13 * quarterGap, height / 2f, radius, paint)
            }
        }
    }

    private inner class SettingsPanel(private val dismiss: () -> Unit) : LinearLayout(this@MainActivity) {
        lateinit var scroll: ScrollView
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startOffset = 0f
        private var canDrag = false
        private var dragging = false
        private var closing = false

        init {
            orientation = VERTICAL
        }

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (closing) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    canDrag = event.y < scroll.top || !scroll.canScrollVertically(-1)
                }
                MotionEvent.ACTION_MOVE -> if (startDrag(event)) return true
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> canDrag = false
            }
            return super.onInterceptTouchEvent(event)
        }

        @android.annotation.SuppressLint("ClickableViewAccessibility") // Back and outside taps also dismiss the dialog.
        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (closing) return true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> return canDrag || super.onTouchEvent(event)
                MotionEvent.ACTION_MOVE -> {
                    if (dragging || startDrag(event)) moveWithFinger(event)
                }
                MotionEvent.ACTION_UP -> if (dragging) {
                    moveWithFinger(event)
                    val distance = translationY
                    val fastSwipe = distance >= px(32) && event.eventTime - event.downTime <= 220L
                    settle(fastSwipe || distance >= (height * 0.22f).coerceIn(px(56).toFloat(), px(88).toFloat()))
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> if (dragging) settle(false)
            }
            return true
        }

        private fun startDrag(event: MotionEvent): Boolean {
            if (!canDrag) return false
            val delta = event.rawY - downY
            val sideways = abs(event.rawX - downX)
            if (delta < -slop || sideways > slop && sideways > delta) canDrag = false
            if (!canDrag || delta <= slop) return false
            animate().cancel()
            startOffset = translationY
            dragging = true
            moveWithFinger(event)
            return true
        }

        private fun moveWithFinger(event: MotionEvent) {
            translationY = (startOffset + event.rawY - downY - slop).coerceAtLeast(0f)
        }

        private fun settle(close: Boolean) {
            dragging = false
            canDrag = false
            closing = close
            val destination = if (close) height.toFloat() else 0f
            if (ValueAnimator.areAnimatorsEnabled()) {
                animate().translationY(destination).setInterpolator(easing)
                    .setDuration(if (close) 130 else 120)
                    .withEndAction { if (close) dismiss() }
                    .start()
            } else {
                translationY = destination
                if (close) dismiss()
            }
        }
    }

    private fun openSettings(state: SettingsState = SettingsState(), animate: Boolean = true) {
        val dialog = Dialog(this).apply { setCanceledOnTouchOutside(true) }
        activeSettings = state
        val panel = SettingsPanel {
            dialog.window?.setWindowAnimations(0)
            dialog.dismiss()
        }.apply { setPadding(px(16), px(8), px(16), px(12)) }
        val handle = View(this).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        panel.addView(handle, LinearLayout.LayoutParams(px(28), px(3)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = px(2)
        })
        val title = label(getString(R.string.wallpaper_settings), 19f, ui.ink).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = px(48)
            if (Build.VERSION.SDK_INT >= 28) isAccessibilityHeading = true
        }
        panel.addView(title, LinearLayout.LayoutParams(-1, -2).apply { marginStart = px(14) })

        val rows = column()
        val scroll = object : ScrollView(this) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val hostHeight = this@MainActivity.findViewById<View>(android.R.id.content).height
                val cap = (hostHeight - px(136)).coerceAtLeast(px(96))
                val available = MeasureSpec.getSize(heightMeasureSpec)
                val limit = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) cap else minOf(cap, available)
                super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
            }
        }.apply {
            isSmoothScrollingEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            addView(rows)
        }
        panel.scroll = scroll
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -2))

        fun populate(reveal: Boolean = false, changed: SettingsSection? = null, recolor: Boolean = false) {
            val scrollPosition = scroll.scrollY
            var expandedView: View? = null
            val standard = s.christmas == 0
            dialog.window?.setDimAmount(if (standard) 0.42f else 0.60f)
            if (!dialog.isShowing || recolor) changeBackground(panel, surface(ui.card, 24), recolor)
            handle.background = surface(ui.line, 2)
            title.setTextColor(ui.ink)
            rows.removeAllViews()

            fun update(changed: SettingsSection? = null, animateCalendar: Boolean = false) {
                val previous = ui
                settingsChanged(animateCalendar)
                populate(changed = changed, recolor = previous.card != ui.card)
            }

            fun section(
                group: LinearLayout, key: SettingsSection, name: String, value: String,
                swatch: Int? = null, content: () -> View,
            ) {
                val expanded = state.expanded == key
                val row = settingRow(name, value, swatch = swatch, expanded = expanded) {
                    state.expanded = if (expanded) null else key
                    populate(reveal = !expanded, changed = key.takeIf { expanded })
                }
                group.addView(row)
                if (changed == key) enter(row, 1f, 90)
                if (expanded) {
                    val options = column()
                    group.addView(options)
                    options.addView(content())
                    if (reveal) enter(options, 3f, 90, startAlpha = 0.55f)
                    expandedView = options
                }
            }

            fun choices(
                group: LinearLayout, key: SettingsSection, name: Int, names: List<String>, current: Int,
                colors: List<Int>? = null, change: (Int) -> Unit,
            ) {
                val selected = current.coerceIn(names.indices)
                section(group, key, getString(name), names[selected], colors?.get(selected)) {
                    settingsChoices(names, selected, colors) { index ->
                        state.expanded = null
                        val previous = ui
                        if (selected != index) change(index)
                        if (activeSettings == state && dialog.isShowing) {
                            populate(changed = key, recolor = previous.card != ui.card)
                        }
                    }
                }
            }

            val festive = s.christmas == 1
            val christmas = christmasCard {
                s.christmas = if (it) 1 else 0
                state.expanded = null
                update(SettingsSection.CHRISTMAS)
            }
            rows.addView(christmas, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(6) })
            if (changed == SettingsSection.CHRISTMAS) enter(christmas, 1f, 90)

            val primary = settingsGroup(rows)
            choices(primary, SettingsSection.LANGUAGE, R.string.app_language, listOf("English", "Русский"), s.appLanguage) {
                s.appLanguage = it
                recreate()
            }
            if (festive) {
                val current = s.christmasPalette
                section(primary, SettingsSection.FESTIVE_PALETTE, getString(R.string.festive_palette),
                    getString(current.title), current.highlight) {
                    festiveChoices(current) {
                        s.christmasPaletteIndex = it.ordinal
                        state.expanded = null
                        update(SettingsSection.FESTIVE_PALETTE)
                    }
                }
            }
            choices(
                primary, SettingsSection.DESIGN, R.string.calendar_design,
                WallpaperDesign.entries.map { getString(it.title) }, s.design,
            ) {
                s.design = it
                settingsChanged(animateCalendar = true)
            }
            if (!festive) {
                choices(primary, SettingsSection.THEME, R.string.wallpaper_theme, themeNames,
                    Wallpaper.theme(this), themeNames.indices.map(Wallpaper::backgroundColor)) {
                    s.schedule = 0
                    s.theme = it
                    settingsChanged()
                }
            }
            choices(primary, SettingsSection.SIZE, R.string.size,
                listOf(R.string.size_small, R.string.size_medium, R.string.size_large).map(::getString), s.size) {
                s.size = it
                settingsChanged()
            }

            val advanced = settingsGroup(rows)
            advanced.addView(settingRow(getString(R.string.more_options), null, expanded = state.advanced) {
                state.advanced = !state.advanced
                state.expanded = null
                populate(reveal = state.advanced)
            })
            if (state.advanced) {
                val advancedContent = column()
                advanced.addView(advancedContent)
                if (reveal && state.expanded == null) enter(advancedContent, 3f, 90, startAlpha = 0.55f)
                choices(advancedContent, SettingsSection.POSITION, R.string.position,
                    listOf(R.string.below_clock, R.string.center, R.string.bottom).map(::getString), s.place) {
                    s.place = it
                    settingsChanged()
                }
                fun colorOption(key: SettingsSection, name: Int, current: Int, save: (Int) -> Unit) {
                    section(advancedContent, key, getString(name), colorLabel(current), current.takeIf { it != 0 }) {
                        colorEditor(current) {
                            save(it)
                            state.expanded = null
                            update(key, animateCalendar = true)
                        }
                    }
                }
                if (!festive) {
                    colorOption(SettingsSection.ACCENT, R.string.accent_color, s.wallpaperAccent) { s.wallpaperAccent = it }
                    colorOption(SettingsSection.TEXT, R.string.text_color, s.wallpaperText) { s.wallpaperText = it }
                }
                choices(advancedContent, SettingsSection.LABELS, R.string.wallpaper_labels,
                    listOf(R.string.language_russian, R.string.language_english).map(::getString), s.lang) {
                    s.lang = it
                    settingsChanged(animateCalendar = true)
                }
                if (!festive) {
                    choices(advancedContent, SettingsSection.TARGET, R.string.apply_to, targets, s.target) {
                        s.target = it
                        settingsChanged()
                    }
                    choices(advancedContent, SettingsSection.MODE, R.string.theme_mode, modeNames, s.schedule) {
                        s.schedule = it
                        settingsChanged()
                    }
                    if (s.schedule == 2) {
                        choices(advancedContent, SettingsSection.DAY, R.string.day_theme, themeNames, s.dayTheme) {
                            s.dayTheme = it
                            settingsChanged()
                        }
                        choices(advancedContent, SettingsSection.NIGHT, R.string.night_theme, themeNames, s.nightTheme) {
                            s.nightTheme = it
                            settingsChanged()
                        }
                        for ((name, time) in listOf(R.string.day_starts to s.dayAt, R.string.night_starts to s.nightAt)) {
                            advancedContent.addView(settingRow(getString(name), String.format(Locale.ROOT, "%02d:%02d", time / 60, time % 60)) {
                                TimePickerDialog(this, { _, h, m ->
                                    if (name == R.string.day_starts) s.dayAt = h * 60 + m else s.nightAt = h * 60 + m
                                    update()
                                }, time / 60, time % 60, true).show()
                            })
                        }
                    }
                    if (s.enabled == 1) {
                        advancedContent.addView(settingRow(getString(R.string.auto_update), getString(R.string.turn_off), hasSubmenu = false) {
                            s.enabled = 0
                            worker.execute { Wallpaper.cancel(this) }
                            populate()
                        })
                    }
                }
                if (expandedView == null && state.expanded == null) expandedView = advancedContent.getChildAt(0)
            }

            if (dialog.isShowing) {
                scroll.post {
                    scroll.scrollTo(0, scrollPosition)
                    if (reveal) expandedView?.let {
                        it.requestRectangleOnScreen(Rect(0, 0, it.width, it.height), true)
                    }
                }
            }
        }

        populate()
        dialog.setContentView(panel)
        dialog.setOnDismissListener { if (activeSettings === state) activeSettings = null }
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setWindowAnimations(if (animate && ValueAnimator.areAnimatorsEnabled()) R.style.SettingsWindowMotion else 0)
            setGravity(Gravity.BOTTOM)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        dialog.window?.setLayout(minOf(resources.displayMetrics.widthPixels - px(16), px(520)), -2)
    }

    private fun settingsChoices(
        names: List<String>, selected: Int, colors: List<Int>?, change: (Int) -> Unit,
    ) = LinearLayout(this).apply {
        setPadding(px(8), 0, px(8), px(8))
        names.forEachIndexed { index, name ->
            val option = settingRow(
                name, null, selected = index == selected, swatch = colors?.get(index), compact = true,
            ) { change(index) }
            addView(option, LinearLayout.LayoutParams(0, -1, 1f).apply {
                if (index > 0) marginStart = px(4)
            })
        }
    }

    private fun festiveChoices(current: ChristmasPalette, change: (ChristmasPalette) -> Unit) =
        LinearLayout(this).apply {
            setPadding(px(8), 0, px(8), px(8))
            for (palette in ChristmasPalette.entries) {
                val option = FrameLayout(context).apply {
                    contentDescription = getString(palette.title)
                    isSelected = palette == current
                    isFocusable = true
                    background = ripple(if (isSelected) ui.selected else Color.TRANSPARENT, 12)
                    setOnClickListener { change(palette) }
                    addView(View(context).apply {
                        background = palette.background().apply {
                            cornerRadius = px(15).toFloat()
                            setStroke(px(if (palette == current) 2 else 1), palette.accent)
                        }
                    }, FrameLayout.LayoutParams(px(30), px(30), Gravity.CENTER))
                }
                addView(option, LinearLayout.LayoutParams(0, px(48), 1f))
            }
        }

    private fun christmasCard(change: (Boolean) -> Unit) = FrameLayout(this).apply {
        val palette = if (s.christmas == 1) s.christmasPalette else ChristmasPalette.CRANBERRY
        background = palette.background().apply {
            cornerRadius = px(18).toFloat()
            setStroke(px(1), (palette.muted and 0xFFFFFF) or 0x60000000)
        }
        clipToOutline = true
        addView(object : View(this@MainActivity) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

            override fun onDraw(canvas: Canvas) {
                val right = width.toFloat()
                val centerY = height * 0.48f
                paint.color = (palette.snow and 0xFFFFFF) or 0x52000000
                val x = right - px(92)
                val size = px(10).toFloat()
                paint.strokeWidth = px(1).toFloat()
                for (axis in 0..2) {
                    canvas.save()
                    canvas.rotate(axis * 60f, x, centerY)
                    canvas.drawLine(x - size, centerY, x + size, centerY, paint)
                    canvas.restore()
                }
                canvas.drawCircle(right - px(73), centerY + px(10), px(2).toFloat(), paint)
                canvas.drawCircle(right - px(106), centerY + px(15), px(1).toFloat(), paint)
                canvas.drawCircle(right - px(77), centerY - px(13), px(1).toFloat(), paint)
            }
        }.apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
        val heading = LinearLayout(this@MainActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(14), px(6), px(14), px(6))
        }
        heading.addView(label(getString(R.string.christmas_mode), 17f, palette.snow).apply {
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val toggle = Switch(this@MainActivity).apply {
            contentDescription = getString(R.string.christmas_mode)
            isChecked = s.christmas == 1
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = ColorStateList(states, intArrayOf(palette.accent, palette.muted))
            trackTintList = ColorStateList(states, intArrayOf(palette.muted, palette.highlight))
            setOnCheckedChangeListener { _, checked -> change(checked) }
        }
        heading.addView(toggle, LinearLayout.LayoutParams(-2, px(48)))
        heading.setOnClickListener { toggle.performClick() }
        addView(heading, FrameLayout.LayoutParams(-1, -2))
    }

    private fun colorLabel(color: Int) =
        if (color == 0) getString(R.string.theme_default) else String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)

    private fun colorEditor(current: Int, save: (Int) -> Unit) = column().apply {
        setPadding(px(8), 0, px(8), px(8))
        val input = EditText(context).apply {
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_DONE
            filters = arrayOf(InputFilter.LengthFilter(7), InputFilter.AllCaps())
            hint = "#RRGGBB"
            contentDescription = getString(R.string.custom_hex)
            if (current != 0) setText(colorLabel(current))
            setTextColor(ui.ink)
            setHintTextColor(ui.muted)
            textSize = 16f
            minHeight = px(50)
            setPadding(px(14), 0, px(14), 0)
            background = surface(ui.tile, 12, ui.line)
        }
        fun applyColor(color: Int) {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(input.windowToken, 0)
            save(color)
        }
        fun submitColor() {
            val hex = input.text.toString().trim().removePrefix("#")
            val rgb = hex.toIntOrNull(16)
            if (hex.length != 6 || rgb == null || hex.any { it !in "0123456789ABCDEFabcdef" }) {
                input.error = getString(R.string.hex_error)
            } else {
                applyColor(rgb or 0xFF000000.toInt())
            }
        }
        input.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_DONE) return@setOnEditorActionListener false
            submitColor()
            true
        }
        val swatches = LinearLayout(context).apply { gravity = Gravity.CENTER }
        val presets = intArrayOf(
            0xFFFF591C.toInt(), 0xFFFFC45C.toInt(), 0xFF51DEA4.toInt(),
            0xFF79B8FF.toInt(), 0xFFF3A9D7.toInt(), Color.WHITE,
        )
        for (color in presets) {
            val swatch = FrameLayout(context).apply {
                background = ripple(ui.tile, 12)
                contentDescription = colorLabel(color)
                isFocusable = true
                setOnClickListener {
                    input.setText(colorLabel(color))
                    input.setSelection(input.length())
                }
                addView(View(this@MainActivity).apply {
                    background = surface(color, 12)
                }, FrameLayout.LayoutParams(px(24), px(24), Gravity.CENTER))
            }
            swatches.addView(swatch, LinearLayout.LayoutParams(0, px(48), 1f))
        }
        addView(swatches)
        val editor = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        editor.addView(input, LinearLayout.LayoutParams(0, -2, 1f))
        editor.addView(action(getString(R.string.apply_color), primary = true) { submitColor() },
            LinearLayout.LayoutParams(-2, -2).apply { marginStart = px(8) })
        addView(editor, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(8) })
        if (current != 0) {
            addView(action(getString(R.string.use_theme_color)) { applyColor(0) }.apply {
                background = ripple(Color.TRANSPARENT, 12)
            })
        }
    }

    private fun settingsGroup(parent: LinearLayout) = column().apply {
        background = surface(ui.tile, 16)
        parent.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(10) })
    }

    private fun settingsChanged(animateCalendar: Boolean = false) {
        val recolored = refreshInterface(animate = true)
        if (!applying) apply.text = applyLabel()
        renderCalendar()
        if (recolored || animateCalendar) enter(calendar, 0f, 105, startAlpha = 0.82f)
        if (s.enabled != 1) return
        pendingSettingsWallpaper?.cancel(false)
        // Let the interface settle before supersampling a new static wallpaper.
        val delay = if (ValueAnimator.areAnimatorsEnabled()) 125L else 0L
        pendingSettingsWallpaper = worker.schedule({
            runCatching {
                if (s.enabled == 1) {
                    Wallpaper.apply(this, force = false)
                    Wallpaper.schedule(this)
                }
            }.onFailure { runOnUiThread { notifyFailure() } }
        }, delay, TimeUnit.MILLISECONDS)
    }

    private fun applyLabel() = if (s.christmas == 1) getString(R.string.set_live_wallpaper) else getString(R.string.set_wallpaper)

    private fun applyWallpaper() {
        if (applying) return
        if (s.christmas == 1) {
            val preview = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                ComponentName(this, ChristmasWallpaperService::class.java),
            )
            runCatching { startActivity(preview) }.onFailure { notifyFailure() }
            return
        }
        applying = true
        apply.isEnabled = false
        apply.text = getString(R.string.setting_wallpaper)
        worker.execute {
            val result = runCatching {
                Wallpaper.apply(this)
                s.enabled = 1
                Wallpaper.schedule(this)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                applying = false
                apply.isEnabled = true
                apply.text = if (result.isSuccess && s.christmas == 0) getString(R.string.wallpaper_set) else applyLabel()
                if (result.isSuccess) {
                    apply.announceForAccessibility(getString(R.string.wallpaper_set))
                    enter(apply, 2f, 80)
                    apply.postDelayed({ if (!applying) apply.text = applyLabel() }, 1800)
                    askBattery()
                } else {
                    notifyFailure()
                }
            }
        }
    }

    private fun notifyFailure() {
        if (!isDestroyed) Toast.makeText(this, getString(R.string.wallpaper_error), Toast.LENGTH_LONG).show()
    }

    private fun askBattery() {
        val power = getSystemService(PowerManager::class.java)
        if (power.isIgnoringBatteryOptimizations(packageName) || s.askedBattery == 1) return
        s.askedBattery = 1
        runCatching {
            startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        }
    }

    private fun settingRow(
        name: String, value: String?, selected: Boolean = false, swatch: Int? = null,
        hasSubmenu: Boolean = value != null, expanded: Boolean? = null, compact: Boolean = false,
        click: () -> Unit,
    ) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = px(48)
        val inset = px(if (compact) 8 else 14)
        setPadding(inset, px(6), inset, px(6))
        val standard = s.christmas == 0
        val fill = when {
            selected -> ui.selected
            compact -> ui.card
            else -> Color.TRANSPARENT
        }
        background = ripple(fill, 10, ui.accent.takeIf { standard && selected })
        fun LinearLayout.addSwatch(color: Int) {
            addView(View(this@MainActivity).apply {
                background = surface(color, 5, ui.line)
            }, LinearLayout.LayoutParams(px(10), px(10)).apply { marginEnd = px(8) })
        }
        if (compact && swatch != null) addSwatch(swatch)
        addView(label(name, if (compact) 13f else 15f, if (standard && selected) ui.accent else ui.ink).apply {
            if (compact) gravity = if (swatch == null) Gravity.CENTER else Gravity.START
            if (standard && (selected || expanded == true)) {
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            }
        }, LinearLayout.LayoutParams(0, -2, 1.15f))
        if (value != null) {
            val details = LinearLayout(context).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
                if (swatch != null) addSwatch(swatch)
                addView(label(value, 13f, if (standard && expanded == true) ui.accent else ui.muted).apply {
                    gravity = Gravity.END
                }, LinearLayout.LayoutParams(-2, -2))
            }
            addView(details, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = px(8) })
        }
        if (expanded != null || hasSubmenu) {
            val mark = when (expanded) {
                true -> "▴"
                false -> "▾"
                null -> "›"
            }
            addView(label(mark, 15f, if (standard && expanded == true) ui.accent else ui.muted).apply {
                gravity = Gravity.END
            },
                LinearLayout.LayoutParams(px(16), -2).apply { marginStart = px(8) })
        }
        contentDescription = if (value == null) name else "$name, $value"
        isSelected = selected
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        isFocusable = true
        setOnClickListener { click() }
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }

    private fun action(value: String, primary: Boolean = false, click: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        minimumHeight = px(48)
        minHeight = px(48)
        minimumWidth = 0
        minWidth = 0
        textSize = if (primary) 16f else 14f
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        styleAction(this, primary)
        setPadding(px(16), 0, px(16), 0)
        stateListAnimator = null
        setOnClickListener { click() }
    }

    private fun styleAction(button: Button, primary: Boolean) {
        val text = when {
            !primary -> ui.ink
            s.christmas == 0 -> accentInk(ui.accentFill)
            else -> ui.background
        }
        button.setTextColor(text)
        button.background = ripple(if (primary) ui.accentFill else ui.card, if (primary) 17 else 15)
    }

    private fun changeBackground(view: View, next: Drawable, animate: Boolean) {
        val current = view.background
        if (!animate || current == null || !ValueAnimator.areAnimatorsEnabled()) {
            view.background = next
            return
        }
        val previous = if (current is TransitionDrawable) current.getDrawable(1) else current
        val transition = TransitionDrawable(arrayOf(previous, next))
        view.background = transition
        transition.startTransition(105)
    }

    private fun enter(view: View, offset: Float, duration: Long, startAlpha: Float = 0.76f) {
        if (!ValueAnimator.areAnimatorsEnabled()) return
        view.animate().cancel()
        view.alpha = startAlpha
        view.translationY = offset * resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setInterpolator(easing)
            .setDuration(duration).start()
    }

    private fun surface(color: Int, radius: Int, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = px(radius).toFloat()
        setColor(color)
        if (stroke != null) setStroke(px(1), stroke)
    }

    private fun ripple(color: Int, radius: Int, stroke: Int? = null): RippleDrawable {
        val light = if (color == Color.TRANSPARENT) ui.background == lightColors.background else accentInk(color) == Color.BLACK
        val feedback = if (light) 0x332D1510 else 0x33FFFFFF
        return RippleDrawable(ColorStateList.valueOf(feedback), surface(color, radius, stroke), surface(Color.WHITE, radius))
    }

    private fun px(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private val darkColors = InterfaceColors(
            Wallpaper.backgroundColor(0), 0xFF131214.toInt(), 0xFF1D1B20.toInt(), 0xFF39353D.toInt(),
            0xFFFFF6F0.toInt(), 0xFFD8CCD0.toInt(), 0xFFFF9866.toInt(), 0xFF51382F.toInt(),
            accentFill = 0xFFFF6B32.toInt(),
        )
        private val redColors = InterfaceColors(
            Wallpaper.backgroundColor(1), 0xFF722723.toInt(), 0xFF943B35.toInt(), 0xFFC36858.toInt(),
            0xFFFFF8F3.toInt(), 0xFFFFE1D6.toInt(), 0xFFFFD6AF.toInt(), 0xFF8C382F.toInt(),
            accentFill = 0xFFFF657A.toInt(),
        )
        private val lightColors = InterfaceColors(
            Wallpaper.backgroundColor(2), 0xFFFFFBF7.toInt(), 0xFFF7EDE5.toInt(), 0xFFE1C9BC.toInt(),
            0xFF30221F.toInt(), 0xFF6D5148.toInt(), 0xFFAD3A17.toInt(), 0xFFFFE0CE.toInt(),
            accentFill = 0xFFFFAA35.toInt(),
        )
        private val themeColors = listOf(darkColors, redColors, lightColors)
        private val christmasColors = ChristmasPalette.entries.associateWith {
            InterfaceColors(it.middle, it.shadow, it.middle, it.highlight, it.snow, it.muted, it.accent, it.highlight)
        }
    }
}
