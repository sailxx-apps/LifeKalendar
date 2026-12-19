package com.sailxx.kalendar

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.UiModeManager
import android.app.WallpaperManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.util.TypedValue
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.reflect.KProperty

// Настройки: тема, размер, положение, язык подписей, куда ставить.
class Settings(private val p: SharedPreferences) {
    var theme by Pref(p, "theme", 0)      // 0 чёрная, 1 красная, 2 светлая
    var schedule by Pref(p, "schedule", 0) // 0 одна тема, 1 как в системе, 2 по времени
    var dayTheme by Pref(p, "dayTheme", 2)
    var nightTheme by Pref(p, "nightTheme", 0)
    var dayAt by Pref(p, "dayAt", 7 * 60)     // минуты от полуночи
    var nightAt by Pref(p, "nightAt", 21 * 60)
    var size by Pref(p, "size", 1)        // 0 S, 1 M, 2 L
    var place by Pref(p, "place", 0)      // 0 ниже часов, 1 по центру, 2 внизу
    var lang by Pref(p, "lang", 1)        // 0 рус, 1 eng
    var appLanguage by Pref(p, "appLanguage", 0)  // 0 English, 1 Russian
    var target by Pref(p, "target", 0)    // 0 блокировка, 1 рабочий стол, 2 оба
    var design by Pref(p, "design", 0)
    var christmas by Pref(p, "christmas", 0)
    var christmasPaletteIndex by Pref(p, "christmasPalette", 0)
    internal val christmasPalette get() = ChristmasPalette.entries.getOrElse(christmasPaletteIndex) { ChristmasPalette.CRANBERRY }
    var wallpaperAccent by Pref(p, "wallpaperAccent", 0)
    var wallpaperText by Pref(p, "wallpaperText", 0)
    var enabled by Pref(p, "enabled", 0)
    var width by Pref(p, "width", 0)
    var height by Pref(p, "height", 0)

    // Что стоит на экране сейчас: «дата|тема». Будильник не переставляет обои зря.
    var applied: String
        get() = p.getString("applied", "") ?: ""
        set(v) = p.edit().putString("applied", v).apply()

    // Когда обои ставились последний раз (миллисекунды) — видно в приложении, сработало ли автообновление.
    var lastRun: Long
        get() = p.getLong("lastRun", 0)
        set(v) = p.edit().putLong("lastRun", v).apply()
    var askedBattery by Pref(p, "askedBattery", 0)

    companion object {
        fun of(ctx: Context) = Settings(ctx.getSharedPreferences("kalendar", Context.MODE_PRIVATE))
    }
}

class Pref(private val p: SharedPreferences, private val key: String, private val def: Int) {
    operator fun getValue(o: Any, prop: KProperty<*>): Int = p.getInt(key, def)
    operator fun setValue(o: Any, prop: KProperty<*>, v: Int) = p.edit().putInt(key, v).apply()
}

internal class Palette(val bg: Int, val past: Int, val today: Int, val future: Int, val label: Int)

private val palettes = listOf(
    Palette(0xFF08080A.toInt(), 0xFFF2F2F2.toInt(), 0xFFFF591C.toInt(), 0x38FFFFFF, 0xB3FFFFFF.toInt()),
    Palette(0xFFB32C28.toInt(), 0xFFFFE6B3.toInt(), 0xFFFFFFFF.toInt(), 0x40000000, 0xFFFFD0C8.toInt()),
    Palette(0xFFEDEAE7.toInt(), 0xFF262626.toInt(), 0xFFB43710.toInt(), 0x2E000000, 0xFF635753.toInt()),
)
internal enum class ChristmasPalette(
    val title: Int, val highlight: Int, val middle: Int, val shadow: Int,
    val snow: Int, val accent: Int, val muted: Int, today: Int,
) {
    CRANBERRY(
        R.string.palette_cranberry, 0xFF9D2438.toInt(), 0xFF79172A.toInt(), 0xFF4F101F.toInt(),
        0xFFFFF3E9.toInt(), Color.WHITE, 0xFFF0CCD2.toInt(), 0xFFFFC45C.toInt(),
    ),
    FIR(
        R.string.palette_fir, 0xFF25634C.toInt(), 0xFF174838.toInt(), 0xFF0B2B23.toInt(),
        0xFFE6FFF1.toInt(), 0xFFCCF8DF.toInt(), 0xFFACDCCA.toInt(), 0xFFFFDC86.toInt(),
    ),
    FROST(
        R.string.palette_frost, 0xFF2E5683.toInt(), 0xFF1E3D60.toInt(), 0xFF101F3E.toInt(),
        0xFFEDF8FF.toInt(), 0xFFC9EDFF.toInt(), 0xFFBCD7EF.toInt(), 0xFFA8E7FF.toInt(),
    ),
    PLUM(
        R.string.palette_plum, 0xFF794270.toInt(), 0xFF572E58.toInt(), 0xFF30182F.toInt(),
        0xFFFFF1FA.toInt(), 0xFFFFD5ED.toInt(), 0xFFEDC3DF.toInt(), 0xFFFFB6DD.toInt(),
    );

    val calendar = Palette(middle, snow, today, (snow and 0xFFFFFF) or 0x42000000, muted)

    fun background() = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(highlight, middle, shadow),
    )
}

enum class WallpaperDesign(val title: Int) {
    DOTS(R.string.design_dots),
    TILES(R.string.design_mosaic),
    RINGS(R.string.design_orbit),
}

private val monthsRu = listOf("Янв", "Фев", "Мар", "Апр", "Май", "Июн", "Июл", "Авг", "Сен", "Окт", "Ноя", "Дек")
private val monthsEn = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

object Wallpaper {
    private val labelTypeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    private val staticArtworkScale by lazy {
        // Android enlarges image wallpapers around the display center. Live wallpapers use their surface as-is.
        val system = Resources.getSystem()
        val id = system.getIdentifier("config_wallpaperMaxScale", "dimen", "android")
        val value = TypedValue()
        if (id != 0) system.getValue(id, value, true)
        if (value.type == TypedValue.TYPE_FLOAT && value.float.isFinite() && value.float > 1f) {
            1f / value.float
        } else {
            1f
        }
    }

    private data class ArtworkLayout(
        val left: Float, val top: Float, val width: Float,
        val pitch: Float, val verticalPitch: Float, val footerHeight: Float,
    ) {
        val monthWidth = pitch * 7
        val columnGap = (width - 3 * monthWidth) / 2
        val labelHeight = verticalPitch * 1.5f
        val rowGap = verticalPitch * 1.1f
        val monthHeight = labelHeight + 5 * verticalPitch
        val height = 4 * monthHeight + 3 * rowGap + footerHeight
    }

    fun backgroundColor(theme: Int) = palettes[theme].bg

    fun screen(ctx: Context): Pair<Int, Int> {
        val s = Settings.of(ctx)
        if (s.width > 0 && s.height > 0) return s.width to s.height
        val m = ctx.resources.displayMetrics
        return minOf(m.widthPixels, m.heightPixels) to maxOf(m.widthPixels, m.heightPixels)
    }

    private fun inNight(t: Int, dayAt: Int, nightAt: Int) =
        if (dayAt <= nightAt) t !in dayAt until nightAt else t in nightAt until dayAt

    private fun isNight(ctx: Context, s: Settings, now: LocalDateTime): Boolean = when (s.schedule) {
        1 -> systemNight(ctx, now)
        2 -> inNight(now.hour * 60 + now.minute, s.dayAt, s.nightAt)
        else -> false
    }

    // Тёмная тема телефона. Включена или выключена вручную — так и есть; «по расписанию» — считаем по его времени,
    // а не по конфигурации процесса: фоновый процесс мог проспать смену темы и держать старую.
    fun systemNight(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Boolean {
        val ui = ctx.getSystemService(UiModeManager::class.java)
        val custom = customNight(ui)
        return when {
            ui.nightMode == UiModeManager.MODE_NIGHT_YES -> true
            ui.nightMode == UiModeManager.MODE_NIGHT_NO -> false
            custom != null -> inNight(now.hour * 60 + now.minute, custom.second, custom.first)
            else -> Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
    }

    // Своё расписание тёмной темы (Android 11+): начало и конец в минутах от полуночи.
    private fun customNight(ui: UiModeManager): Pair<Int, Int>? {
        if (Build.VERSION.SDK_INT < 30 || ui.nightMode != UiModeManager.MODE_NIGHT_CUSTOM) return null
        val a = ui.customNightModeStart
        val b = ui.customNightModeEnd
        if (a == b) return null
        return (a.hour * 60 + a.minute) to (b.hour * 60 + b.minute)
    }

    fun theme(ctx: Context, now: LocalDateTime = LocalDateTime.now()): Int {
        val s = Settings.of(ctx)
        val t = when (s.schedule) {
            0 -> s.theme
            // «Система»: тёмная тема телефона — чёрные обои, светлая — светлые.
            1 -> if (isNight(ctx, s, now)) 0 else 2
            else -> if (isNight(ctx, s, now)) s.nightTheme else s.dayTheme
        }
        return t.coerceIn(0, 2)
    }

    private fun artworkLayout(s: Settings, w: Int, h: Int, dashboard: Boolean): ArtworkLayout {
        // Сетка 3×4 месяца, в каждом точки по 7 в ряд (до 5 рядов).
        var gridW = w * if (dashboard) 0.98f else 0.90f
        // Планшет или складной экран почти квадратный: сетка по ширине не влезла бы по высоте, ужимаем её.
        // Высота сетки растёт прямо пропорционально ширине, поэтому достаточно одного пересчёта.
        val wideScreen = w >= h
        val maxH = h * when {
            dashboard -> 0.98f
            s.place == 1 -> 0.80f
            s.place == 2 || wideScreen -> 0.70f
            else -> 0.55f
        }
        val verticalScale = if (dashboard) 1.25f else 1.04f
        val footerUnits = if (dashboard) 0f else 2.6f
        val fullH = gridW * 0.86f / 21 * ((4 * 6.5f + 3 * 1.1f) * verticalScale + footerUnits)
        if (fullH > maxH) gridW *= maxH / fullH
        gridW *= if (dashboard) 0.94f else when (s.size) {
            0 -> 0.60f
            2 -> 0.80f
            else -> 0.69f
        }
        val pitch = gridW * 0.86f / 21
        val verticalPitch = pitch * verticalScale
        val footerH = pitch * footerUnits
        val gridH = 29.3f * verticalPitch + footerH
        val centeredTop = (h - gridH) / 2
        val top = if (dashboard) centeredTop else {
            val wallpaperTop = when (s.place) {
                1 -> centeredTop
                2 -> h * 0.87f - gridH
                else -> centeredTop + if (wideScreen) 0f else minOf(h * 0.06f, w * 0.13f)
            }
            wallpaperTop - minOf(h * 0.035f, w * 0.075f)
        }
        return ArtworkLayout((w - gridW) / 2, top, gridW, pitch, verticalPitch, footerH)
    }

    private fun ArtworkLayout.compensateForStaticZoom(w: Int, h: Int): ArtworkLayout {
        val scale = staticArtworkScale
        val centerX = w / 2f
        val centerY = h / 2f
        return ArtworkLayout(
            centerX + (left - centerX) * scale, centerY + (top - centerY) * scale,
            width * scale, pitch * scale, verticalPitch * scale, footerHeight * scale,
        )
    }

    fun drawDashboard(ctx: Context, canvas: Canvas, w: Int, h: Int, date: LocalDate, christmas: Boolean) {
        val settings = Settings.of(ctx)
        val palette = if (christmas) settings.christmasPalette.calendar else palettes[theme(ctx)]
        artworkLayout(settings, w, h, dashboard = true).draw(
            canvas, settings, palette, date, dashboard = true, christmas = christmas,
        )
    }

    fun drawChristmas(ctx: Context, canvas: Canvas, w: Int, h: Int, date: LocalDate) {
        val settings = Settings.of(ctx)
        val palette = settings.christmasPalette
        drawChristmasBackground(canvas, w, h, palette)
        artworkLayout(settings, w, h, dashboard = false).draw(
            canvas, settings, palette.calendar, date, dashboard = false, christmas = true,
        )
    }

    fun render(
        ctx: Context, w: Int, h: Int, date: LocalDate = LocalDate.now(), christmas: Boolean = false,
    ): Bitmap {
        val settings = Settings.of(ctx)
        val festive = settings.christmasPalette.takeIf { christmas }
        val palette = festive?.calendar ?: palettes[theme(ctx)]
        val baseLayout = artworkLayout(settings, w, h, dashboard = false)
        val layout = if (christmas) baseLayout else baseLayout.compensateForStaticZoom(w, h)
        // Supersample only the artwork. Two exact half-size passes average the full 4×4 sample grid.
        val artLeft = floor(layout.left - layout.pitch / 4).toInt().coerceAtLeast(0)
        val artTop = (floor(layout.top).toInt() - 1).coerceAtLeast(0)
        val artW = ceil(layout.left + layout.width + layout.pitch / 4).toInt().coerceAtMost(w) - artLeft
        val artH = (ceil(layout.top + layout.height).toInt() + 1).coerceAtMost(h) - artTop
        val artPixels = artW.toLong() * artH
        // The intermediate bitmap and its downsampled copy coexist during scaling.
        val sampleBudget = minOf(16_000_000L, Runtime.getRuntime().maxMemory() / 16)
        val samples = when {
            artPixels * 16 <= sampleBudget -> 4
            artPixels * 4 <= sampleBudget -> 2
            else -> 1
        }
        var artwork = Bitmap.createBitmap(artW * samples, artH * samples, Bitmap.Config.ARGB_8888)
        val c = Canvas(artwork).apply {
            scale(samples.toFloat(), samples.toFloat())
            translate(-artLeft.toFloat(), -artTop.toFloat())
        }
        layout.draw(c, settings, palette, date, dashboard = false, christmas = christmas)
        while (artwork.width > artW) {
            val smaller = Bitmap.createScaledBitmap(artwork, artwork.width / 2, artwork.height / 2, true)
            artwork.recycle()
            artwork = smaller
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val output = Canvas(bmp)
        if (festive != null) drawChristmasBackground(output, w, h, festive) else output.drawColor(palette.bg)
        output.drawBitmap(artwork, artLeft.toFloat(), artTop.toFloat(), null)
        artwork.recycle()
        return bmp
    }

    private fun ArtworkLayout.draw(
        c: Canvas, s: Settings, pal: Palette, date: LocalDate, dashboard: Boolean, christmas: Boolean,
    ) {
        val design = WallpaperDesign.entries.getOrElse(s.design) { WallpaperDesign.DOTS }
        val r = pitch * 0.30f
        val dot = Paint(Paint.ANTI_ALIAS_FLAG)
        val today = Paint(Paint.ANTI_ALIAS_FLAG)
        val todayColor = s.wallpaperAccent.takeIf { !christmas && it != 0 } ?: pal.today
        val innerColor = when (todayColor) {
            Color.WHITE -> Color.WHITE
            else -> Color.rgb(
                (Color.red(todayColor) + 255) / 2,
                (Color.green(todayColor) + 255) / 2,
                (Color.blue(todayColor) + 255) / 2,
            )
        }
        val edgeColor = if (todayColor == Color.WHITE) 0xFFFFBC81.toInt() else todayColor
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = labelTypeface
            textSize = pitch * 0.78f
        }
        val names = if (s.lang == 1) monthsEn else monthsRu
        val currentMonth = date.monthValue
        val currentDay = date.dayOfMonth
        val customText = if (christmas) 0 else s.wallpaperText

        for (m in 0 until 12) {
            val month = m + 1
            val x0 = left + (m % 3) * (monthWidth + columnGap)
            val y0 = top + (m / 3) * (monthHeight + rowGap)
            text.color = when {
                customText != 0 -> customText
                month == currentMonth -> pal.past
                else -> pal.label
            }
            c.drawText(names[m], x0 + pitch / 2 - r, y0 + text.textSize, text)

            val days = java.time.Month.of(month).length(date.isLeapYear)
            for (d in 1..days) {
                val past = month < currentMonth || month == currentMonth && d < currentDay
                dot.color = if (past) pal.past else pal.future
                val i = d - 1
                val x = x0 + (i % 7) * pitch + pitch / 2
                val y = y0 + labelHeight + (i / 7 + 0.5f) * verticalPitch
                if (month == currentMonth && d == currentDay) {
                    today.shader = RadialGradient(
                        x - r * 0.17f, y - r * 0.19f, r * 1.18f,
                        intArrayOf(innerColor, todayColor, edgeColor),
                        floatArrayOf(0f, if (todayColor == Color.WHITE) 0.53f else 0.78f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    c.drawCircle(x, y, r, today)
                } else when (design) {
                    WallpaperDesign.DOTS -> c.drawCircle(x, y, r, dot)
                    WallpaperDesign.TILES -> c.drawRoundRect(
                        x - r, y - r, x + r, y + r, r * 0.45f, r * 0.45f, dot,
                    )
                    WallpaperDesign.RINGS -> {
                        dot.style = Paint.Style.STROKE
                        dot.strokeWidth = r * 0.31f
                        c.drawCircle(x, y, r * 0.83f, dot)
                        dot.style = Paint.Style.FILL
                        if (past) c.drawCircle(x, y, r * 0.23f, dot)
                    }
                }
            }
        }

        if (!dashboard) {
            val daysLeft = date.lengthOfYear() - date.dayOfYear
            val pct = date.dayOfYear * 100 / date.lengthOfYear()
            val a = if (s.lang == 1) "${daysLeft}d left" else "осталось $daysLeft дн."
            val b = "  ·  $pct%"
            text.textSize = pitch * 0.85f
            val wa = text.measureText(a)
            val wb = text.measureText(b)
            val ty = top + height - pitch * 0.6f
            val tx = left + (width - wa - wb) / 2
            text.color = todayColor
            c.drawText(a, tx, ty, text)
            text.color = customText.takeIf { it != 0 } ?: pal.label
            c.drawText(b, tx + wa, ty, text)
        }

    }

    private fun drawChristmasBackground(canvas: Canvas, w: Int, h: Int, palette: ChristmasPalette) {
        palette.background().apply { setBounds(0, 0, w, h) }.draw(canvas)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        // A quiet fir silhouette frames the base below the calendar.
        for (index in 0..10) {
            val x = w * index / 10f
            val size = h * (0.046f + ((index * 7) % 6) * 0.009f)
            val half = w * (0.066f + (index % 3) * 0.012f)
            paint.color = palette.shadow
            paint.alpha = if (index % 2 == 0) 255 else 200
            path.rewind()
            path.moveTo(x, h - size)
            path.lineTo(x + half * 0.64f, h - size * 0.52f)
            path.lineTo(x + half * 0.38f, h - size * 0.53f)
            path.lineTo(x + half, h.toFloat())
            path.lineTo(x - half, h.toFloat())
            path.lineTo(x - half * 0.38f, h - size * 0.53f)
            path.lineTo(x - half * 0.64f, h - size * 0.52f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    @Synchronized
    fun apply(ctx: Context, force: Boolean = true, automatic: Boolean = !force) {
        val s = Settings.of(ctx)
        if (s.christmas == 1 || automatic && s.enabled == 0) return
        val (screenWidth, screenHeight) = screen(ctx)
        // Keep the output bitmap proportional to the screen on low-memory devices.
        val maxPixels = Runtime.getRuntime().maxMemory() / 12
        val scale = sqrt(maxPixels.toDouble() / (screenWidth.toLong() * screenHeight)).coerceAtMost(1.0)
        val w = (screenWidth * scale).toInt().coerceAtLeast(1)
        val h = (screenHeight * scale).toInt().coerceAtLeast(1)
        val date = LocalDate.now()
        val key = "${date}|${theme(ctx)}|${s.design}|${s.wallpaperAccent}|${s.wallpaperText}|${s.size}|${s.place}|${s.lang}|${s.target}|${w}x$h|11"
        if (!force && key == s.applied) return
        val bmp = render(ctx, w, h, date)
        val flags = when (s.target) {
            1 -> WallpaperManager.FLAG_SYSTEM
            2 -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
            else -> WallpaperManager.FLAG_LOCK
        }
        try {
            if (s.christmas == 1 || automatic && s.enabled == 0) return
            WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, flags)
        } finally {
            bmp.recycle()
        }
        s.applied = key
        s.lastRun = System.currentTimeMillis()
    }

    private fun alarm(ctx: Context) = PendingIntent.getBroadcast(
        ctx, 0, Intent(ctx, UpdateReceiver::class.java).setAction(UpdateReceiver.UPDATE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    // Ближайший будильник: полночь, смена темы по времени (своей или системной) или проверка темы
    // раз в 10 минут, если система меняет её по закату и рассвету. После срабатывания ставится снова.
    // Точный будильник: неточный в режиме сна Android откладывает на часы — из-за этого обои не менялись в полночь.
    @Synchronized
    fun schedule(ctx: Context, rearmTheme: Boolean = false) {
        val s = Settings.of(ctx)
        if (s.christmas == 1 || s.enabled == 0) {
            cancel(ctx)
            return
        }
        val zone = ZoneId.systemDefault()
        val now = LocalDateTime.now(zone)
        val times = mutableListOf(now.toLocalDate().plusDays(1).atStartOfDay())
        fun at(m: Int) {
            var t = now.toLocalDate().atStartOfDay().plusMinutes(m.toLong())
            if (!t.isAfter(now)) t = t.plusDays(1)
            times += t
        }
        when (s.schedule) {
            1 -> {
                val ui = ctx.getSystemService(UiModeManager::class.java)
                val custom = customNight(ui)
                if (custom != null) {
                    at(custom.first)
                    at(custom.second)
                } else if (ui.nightMode != UiModeManager.MODE_NIGHT_YES && ui.nightMode != UiModeManager.MODE_NIGHT_NO) {
                    times += now.plusMinutes(10)
                }
            }
            2 -> {
                at(s.dayAt)
                at(s.nightAt)
            }
        }
        val at = times.min().atZone(zone).toInstant().toEpochMilli() + 5_000
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(ctx))
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm(ctx))
        }
        watchTheme(ctx, rearmTheme)
        backup(ctx)
    }

    @Synchronized
    fun cancel(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(alarm(ctx))
        val js = ctx.getSystemService(JobScheduler::class.java)
        js.cancel(THEME_JOB)
        js.cancel(BACKUP_JOB)
    }

    // Запасной путь, если будильник всё же не пришёл (оболочки телефонов иногда их режут):
    // задача раз в 15 минут проверяет дату и тему. Переживает перезагрузку.
    private fun backup(ctx: Context) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        if (js.getPendingJob(BACKUP_JOB) != null) return
        js.schedule(
            JobInfo.Builder(BACKUP_JOB, ComponentName(ctx, ThemeJob::class.java))
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build(),
        )
    }

    // Режим «Система»: задача срабатывает сразу, как только в системе переключают тёмную тему.
    // Будильник раз в 5 минут остаётся запасным вариантом.
    private fun watchTheme(ctx: Context, rearm: Boolean) {
        val js = ctx.getSystemService(JobScheduler::class.java)
        val s = Settings.of(ctx)
        if (s.schedule != 1 || s.enabled == 0) {
            js.cancel(THEME_JOB)
            return
        }
        if (!rearm && js.getPendingJob(THEME_JOB) != null) return
        val b = JobInfo.Builder(THEME_JOB, ComponentName(ctx, ThemeJob::class.java))
        for (key in listOf("ui_night_mode", "ui_night_mode_override_on", "ui_night_mode_override_off")) {
            b.addTriggerContentUri(JobInfo.TriggerContentUri(android.provider.Settings.Secure.getUriFor(key), 0))
        }
        // Небольшая пауза: настройка записывается чуть раньше, чем приложения получают новую тему.
        b.setTriggerContentUpdateDelay(1_500).setTriggerContentMaxDelay(5_000)
        js.schedule(b.build())
    }

    private const val THEME_JOB = 1
    private const val BACKUP_JOB = 2

    fun isThemeJob(params: JobParameters) = params.jobId == THEME_JOB
}

class ThemeJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Thread {
            try {
                if (Settings.of(this).enabled == 1) Wallpaper.apply(this, force = false)
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
                // Rearm the one-shot observer after finishing it. The periodic job stays registered.
                runCatching { Wallpaper.schedule(this, rearmTheme = Wallpaper.isThemeJob(params)) }
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters) = false
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val s = Settings.of(ctx)
        if (s.enabled == 0 || s.christmas == 1) return
        val pending = goAsync()
        Thread {
            try {
                Wallpaper.apply(ctx, force = intent.action != UPDATE, automatic = true)
            } catch (_: Exception) {
            } finally {
                try {
                    runCatching { Wallpaper.schedule(ctx) }
                } finally {
                    pending.finish()
                }
            }
        }.start()
    }

    companion object {
        const val UPDATE = "com.sailxx.kalendar.UPDATE"
    }
}
