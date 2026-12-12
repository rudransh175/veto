package app.reelblocker.step1

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Block screen (v2 themed). Same contract as v1: breathing ring, real
 * attempt count, 5-second pause before "Go back" unlocks, "Open anyway"
 * 60 s bypass that breaks the streak (attempt mode only). Modes:
 * attempt / allowance-limit / app-limit / focus / schedule (v2 strict
 * window — no escape hatch, like focus).
 */
class BlockActivity : Activity() {

    private lateinit var t: VTheme
    private var pkg: String = ""
    private var limit = 0
    private var mode: String = MODE_ATTEMPT
    private var limitMin = 0
    private var remainMs = 0L
    private var scheduleName: String = ""
    private lateinit var headline: TextView
    private lateinit var subline: TextView
    private lateinit var goBackBtn: Button
    private lateinit var openAnywayView: TextView
    private lateinit var breath: BreathView
    private var shownAtMs = 0L
    private var countdownDone = false

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            val remain = COUNTDOWN_MS - (System.currentTimeMillis() - shownAtMs)
            if (remain <= 0) {
                countdownDone = true
                goBackBtn.isEnabled = true
                goBackBtn.text = "Go back"
                styleGoBack()
            } else {
                goBackBtn.text = "Go back (${(remain + 999) / 1000})"
                handler.postDelayed(this, 200)
            }
        }
    }
    private val focusTicker = object : Runnable {
        override fun run() {
            if (mode != MODE_FOCUS || isFinishing) return
            updateFocusSubline()
            handler.postDelayed(this, 1000)
        }
    }

    private fun syncFocusTicker() {
        handler.removeCallbacks(focusTicker)
        if (mode == MODE_FOCUS) handler.post(focusTicker)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t = Themes.current(this)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: ""
        readModeExtras(intent)
        shownAtMs = System.currentTimeMillis()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = BgDrawable(t)
            setPadding(Ui.dp(this@BlockActivity, 28f), Ui.dp(this@BlockActivity, 28f),
                Ui.dp(this@BlockActivity, 28f), Ui.dp(this@BlockActivity, 28f))
        }
        Ui.applySystemBarInsets(root)

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 0.6f))

        breath = BreathView(this, t)
        root.addView(breath, LinearLayout.LayoutParams(
            Ui.dp(this, 128f), Ui.dp(this, 128f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })

        headline = Ui.title(this, t, "", 24f).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@BlockActivity, 30f), 0, 0)
        }
        root.addView(headline)

        subline = Ui.text(this, t, "", 14f, t.muted).apply {
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.4f)
            setPadding(0, Ui.dp(this@BlockActivity, 12f), 0, 0)
        }
        root.addView(subline)
        limit = intent.getIntExtra(EXTRA_LIMIT, 0)
        updateHeadline(intent.getIntExtra(EXTRA_COUNT, 0), limit)

        root.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

        goBackBtn = Button(this).apply {
            textSize = 15f
            typeface = t.typeface(bold = true)
            isAllCaps = t.uppercase
            isEnabled = false
            Ui.pressable(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT)
            setPadding(0, Ui.dp(this@BlockActivity, 14f), 0, Ui.dp(this@BlockActivity, 14f))
            setOnClickListener { goHome() }
        }
        styleGoBack()
        root.addView(goBackBtn)

        openAnywayView = Ui.text(this, t, "Open anyway — costs your streak", 13f, t.faint).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@BlockActivity, 18f), 0, Ui.dp(this@BlockActivity, 6f))
            isClickable = true
            Ui.pressable(this)
            setOnClickListener { openAnyway() }
            visibility = if (mode == MODE_ATTEMPT) View.VISIBLE else View.GONE
        }
        root.addView(openAnywayView)

        setContentView(root)
        handler.post(ticker)
        syncFocusTicker()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pkg = intent.getStringExtra(EXTRA_PKG) ?: pkg
        limit = intent.getIntExtra(EXTRA_LIMIT, limit)
        readModeExtras(intent)
        if (::openAnywayView.isInitialized)
            openAnywayView.visibility = if (mode == MODE_ATTEMPT) View.VISIBLE else View.GONE
        updateHeadline(intent.getIntExtra(EXTRA_COUNT, 0), limit)
        syncFocusTicker()
    }

    private fun readModeExtras(intent: Intent) {
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_ATTEMPT
        limitMin = intent.getIntExtra(EXTRA_LIMIT_MIN, limitMin)
        remainMs = intent.getLongExtra(EXTRA_REMAIN_MS, remainMs)
        scheduleName = intent.getStringExtra(EXTRA_SCHEDULE) ?: scheduleName
    }

    private fun appName(): String =
        if (pkg == "com.google.android.youtube") "YouTube" else "Instagram"

    override fun onResume() { super.onResume(); breath.start() }
    override fun onPause() { breath.stop(); super.onPause() }
    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        handler.removeCallbacks(focusTicker)
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (countdownDone) goHome() }

    private fun updateHeadline(count: Int, limit: Int) {
        when (mode) {
            MODE_APPLIMIT -> {
                headline.text = "${appName()}'s done for today."
                subline.text = "You set $limitMin min/day — it resets at midnight."
            }
            MODE_FOCUS -> {
                headline.text = "Focus is running."
                updateFocusSubline()
            }
            MODE_SCHEDULE -> {
                headline.text = if (scheduleName.isNotBlank())
                    "$scheduleName hours." else "Strict hours."
                subline.text = "Your schedule is holding the line — " +
                    "allowance doesn't apply right now. It'll lift on its own."
            }
            else -> {
                if (limit > 0) {
                    headline.text = "That's your $limit for today."
                    subline.text = "Daily limit reached — it resets at midnight."
                } else {
                    headline.text = if (count > 0) "That's attempt $count today." else "Caught you."
                    subline.text = "The urge peaks for about ninety seconds.\n" +
                        "Breathe with the circle — it's already fading."
                }
            }
        }
    }

    private fun updateFocusSubline() {
        val endMs = Prefs.focusEndMs(this)
        val leftMs = if (endMs > 0L) endMs - System.currentTimeMillis() else remainMs
        subline.text = if (leftMs > 0) {
            val secs = (leftMs + 999) / 1000
            "${appName()} stays closed until your session ends " +
                "(${"%d:%02d".format(secs / 60, secs % 60)} left)."
        } else {
            "Your focus session has ended — ${appName()} is open again."
        }
    }

    private fun styleGoBack() {
        val enabled = goBackBtn.isEnabled
        goBackBtn.setTextColor(if (enabled) t.onAccent else t.faint)
        goBackBtn.background = android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = Ui.dpF(this@BlockActivity, minOf(t.radiusDp, 28f))
            if (enabled) {
                orientation = android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT
                colors = intArrayOf(t.accent, t.accent2)
            } else setColor(t.surfaceAlt)
            if (t.borderWidthDp > 0f)
                setStroke(Ui.dp(this@BlockActivity, t.borderWidthDp), t.border)
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
        finish()
    }

    private fun openAnyway() {
        if (pkg.isNotEmpty()) {
            Prefs.setBypass(this, pkg, System.currentTimeMillis() + BYPASS_MS)
            Prefs.markBroken(this)
        }
        finish()
    }

    /** Breathing ring in theme accent, 0.85→1.0 over ~4 s. */
    private class BreathView(ctx: Context, private val t: VTheme) : View(ctx) {
        private var pulse = 0.85f
        private var animator: ValueAnimator? = null
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        fun start() {
            if (animator != null) return
            animator = ValueAnimator.ofFloat(0.85f, 1.0f).apply {
                duration = 2000
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { pulse = it.animatedValue as Float; invalidate() }
                start()
            }
        }
        fun stop() { animator?.cancel(); animator = null }
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val stroke = width / 14f
            paint.strokeWidth = stroke
            paint.strokeCap = if (t.ringRoundCap) Paint.Cap.ROUND else Paint.Cap.BUTT
            val r = (width / 2f - stroke) * pulse
            val rect = RectF(width / 2f - r, height / 2f - r, width / 2f + r, height / 2f + r)
            paint.color = t.ringTrack
            canvas.drawArc(rect, 0f, 360f, false, paint)
            paint.shader = android.graphics.SweepGradient(width / 2f, height / 2f,
                intArrayOf(t.accent, t.accent2, t.accent), null)
            paint.color = t.accent
            canvas.drawArc(rect, -90f, 270f, false, paint)
            paint.shader = null
        }
    }

    companion object {
        const val EXTRA_COUNT = "count"
        const val EXTRA_PKG = "pkg"
        const val EXTRA_LIMIT = "limit"
        const val EXTRA_MODE = "mode"
        const val EXTRA_LIMIT_MIN = "limit_min"
        const val EXTRA_REMAIN_MS = "remain_ms"
        const val EXTRA_SCHEDULE = "schedule"
        const val MODE_ATTEMPT = "attempt"
        const val MODE_APPLIMIT = "applimit"
        const val MODE_FOCUS = "focus"
        const val MODE_SCHEDULE = "schedule"
        private const val COUNTDOWN_MS = 5_000L
        private const val BYPASS_MS = 60_000L
    }
}
