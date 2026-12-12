package app.reelblocker.step1

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs

/**
 * Themed view helpers (v2). Everything visual goes through the current
 * VTheme tokens — no hardcoded colours outside Theme.kt.
 */
object Ui {
    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpF(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    /** Pad [view] clear of the system bars; background still fills the window. */
    fun applySystemBarInsets(view: View) {
        val pl = view.paddingLeft; val pt = view.paddingTop
        val pr = view.paddingRight; val pb = view.paddingBottom
        view.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            val bars = insets.systemWindowInsets
            v.setPadding(pl + bars.left, pt + bars.top, pr + bars.right, pb + bars.bottom)
            insets
        }
        view.requestApplyInsets()
    }

    /** Press scale + haptic tick. Native animator, zero idle cost. */
    fun pressable(view: View, haptic: Boolean = true) {
        fun anim(prop: String, value: Float) =
            ObjectAnimator.ofFloat(view, prop, value).apply { duration = 110 }
        val pressed = AnimatorSet().apply {
            playTogether(anim(View.SCALE_X.name, 0.97f), anim(View.SCALE_Y.name, 0.97f))
        }
        val released = AnimatorSet().apply {
            playTogether(anim(View.SCALE_X.name, 1f), anim(View.SCALE_Y.name, 1f))
        }
        view.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), released)
        }
        if (haptic) {
            val old = view.getTag(TAG_HAPTIC) as? View.OnClickListener
            if (old == null) {
                view.setTag(TAG_HAPTIC, true)
                view.setOnTouchListener { v, e ->
                    if (e.action == android.view.MotionEvent.ACTION_DOWN)
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    false
                }
            }
        }
    }
    private const val TAG_HAPTIC = 0x5645544F // "VETO"

    // ---- text ----
    fun text(ctx: Context, t: VTheme, s: String, size: Float, color: Int,
             bold: Boolean = false, display: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s; textSize = size; setTextColor(color)
            typeface = t.typeface(bold, display)
            if (display && t.letterSpacing > 0f) letterSpacing = t.letterSpacing
        }

    fun label(ctx: Context, t: VTheme, s: String): TextView =
        text(ctx, t, if (t.uppercase) s.uppercase() else s, 11f, t.faint, bold = true).apply {
            letterSpacing = maxOf(t.letterSpacing, 0.08f)
        }

    fun title(ctx: Context, t: VTheme, s: String, size: Float = 26f): TextView =
        text(ctx, t, s, size, t.text, bold = true, display = true)

    // ---- containers ----
    fun card(ctx: Context, t: VTheme, fill: Int = t.surface,
             radiusDp: Float = t.radiusDp): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(ctx, 16f)
            val hard = if (t.shadow == ShadowStyle.HARD) dp(ctx, 4f) else 0
            setPadding(pad, pad, pad + hard, pad + hard)
            background = CardDrawable(t, fill, radiusDp, ctx.resources.displayMetrics.density)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 14f) }
        }

    fun pill(ctx: Context, t: VTheme, s: String = ""): TextView =
        text(ctx, t, s, 11.5f, t.text, bold = true).apply {
            val h = dp(ctx, 11f); val v = dp(ctx, 7f)
            setPadding(h, v, h, v)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(ctx, 999f)
                setColor(t.chipBg)
                if (t.borderWidthDp > 0f) setStroke(dp(ctx, t.borderWidthDp), t.border)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(ctx, 7f) }
        }

    /** Chip with selected state; restyle via [styleChip]. */
    fun chip(ctx: Context, t: VTheme, s: String, onClick: () -> Unit): TextView =
        text(ctx, t, s, 12.5f, t.muted, bold = true).apply {
            gravity = android.view.Gravity.CENTER
            pressable(this)
            val h = dp(ctx, 14f); val v = dp(ctx, 8f)
            setPadding(h, v, h, v)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(ctx, 8f) }
            setOnClickListener { onClick() }
        }

    fun styleChip(ctx: Context, t: VTheme, chip: TextView, selected: Boolean) {
        chip.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(ctx, 999f)
            if (selected) {
                if (t.accent == t.accent2) setColor(t.accent)
                else {
                    orientation = GradientDrawable.Orientation.LEFT_RIGHT
                    colors = intArrayOf(t.accent, t.accent2)
                }
            } else setColor(t.chipBg)
            if (t.borderWidthDp > 0f) setStroke(dp(ctx, t.borderWidthDp), t.border)
        }
        chip.setTextColor(if (selected) t.onAccent else t.muted)
    }

    // ---- buttons ----
    fun primaryButton(ctx: Context, t: VTheme, s: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = s; textSize = 15f
            typeface = t.typeface(bold = true)
            isAllCaps = t.uppercase
            if (t.uppercase) letterSpacing = t.letterSpacing
            setTextColor(t.onAccent)
            pressable(this)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dpF(ctx, minOf(t.radiusDp, 28f))
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
                colors = intArrayOf(t.accent, t.accent2)
                if (t.borderWidthDp > 0f) setStroke(dp(ctx, t.borderWidthDp), t.border)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 16f) }
            setPadding(0, dp(ctx, 13f), 0, dp(ctx, 13f))
            setOnClickListener { onClick() }
        }

    fun secondaryButton(ctx: Context, t: VTheme, s: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = s; textSize = 14f
            typeface = t.typeface(bold = true)
            isAllCaps = t.uppercase
            setTextColor(t.text)
            pressable(this)
            background = CardDrawable(t, t.surfaceAlt, minOf(t.radiusDp, 28f),
                ctx.resources.displayMetrics.density)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 10f) }
            setPadding(0, dp(ctx, 12f), 0, dp(ctx, 12f))
            setOnClickListener { onClick() }
        }

    /** Small square stepper / icon button. */
    fun smallButton(ctx: Context, t: VTheme, s: String, onClick: () -> Unit): Button =
        Button(ctx).apply {
            text = s; textSize = 16f
            typeface = t.typeface(bold = true)
            setTextColor(t.text)
            pressable(this)
            background = CardDrawable(t, t.surfaceAlt, minOf(t.radiusDp, 16f),
                ctx.resources.displayMetrics.density)
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 46f), dp(ctx, 42f))
            setOnClickListener { onClick() }
        }

    fun fieldBg(ctx: Context, t: VTheme) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dpF(ctx, minOf(t.radiusDp, 18f))
        setColor(t.fieldBg)
        if (t.borderWidthDp > 0f) setStroke(dp(ctx, t.borderWidthDp), t.border)
    }

    fun styleSwitch(t: VTheme, sw: Switch) {
        sw.trackTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(t.good, if (t.dark) 0xFF5A2A2A.toInt() else 0xFFD8CFC0.toInt())
        )
        sw.thumbTintList = android.content.res.ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Color.WHITE, if (t.dark) 0xFFFECACA.toInt() else 0xFFFFFFFF.toInt())
        )
    }
}

/**
 * Hand-rolled spring (~30 lines): critically-damped-ish integrator used
 * for ring fills, counters and tab transitions. No AndroidX physics.
 */
class Spring(private var value: Float, private val stiffness: Float = 140f,
             private val damping: Float = 18f) {
    var target: Float = value
    private var velocity = 0f
    val current: Float get() = value
    val settled: Boolean get() = abs(target - value) < 0.001f && abs(velocity) < 0.01f

    /** Advance by [dtSec]; returns the new value. */
    fun step(dtSec: Float): Float {
        val dt = dtSec.coerceIn(0.001f, 0.05f)
        val force = -stiffness * (value - target) - damping * velocity
        velocity += force * dt
        value += velocity * dt
        if (settled) { value = target; velocity = 0f }
        return value
    }

    fun snap(v: Float) { value = v; target = v; velocity = 0f }
}

/** Triple activity rings, spring-animated toward target fractions. */
class RingsView(ctx: Context, private val t: VTheme) : View(ctx) {
    private val springs = Array(3) { Spring(0f) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private var lastFrameMs = 0L
    private val frame = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val dt = if (lastFrameMs == 0L) 0.016f else (now - lastFrameMs) / 1000f
            lastFrameMs = now
            var moving = false
            for (s in springs) { s.step(dt); if (!s.settled) moving = true }
            invalidate()
            if (moving) postOnAnimation(this) else lastFrameMs = 0L
        }
    }

    fun setFractions(f: FloatArray, animate: Boolean = true) {
        for (i in 0..2) {
            val v = f.getOrElse(i) { 0f }.coerceIn(0f, 1f)
            if (animate) springs[i].target = v else springs[i].snap(v)
        }
        removeCallbacks(frame)
        lastFrameMs = 0L
        postOnAnimation(frame)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(frame)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val stroke = maxOf(Ui.dpF(context, t.ringWidthDp), width / 16f)
        paint.strokeWidth = stroke
        paint.strokeCap = if (t.ringRoundCap) Paint.Cap.ROUND else Paint.Cap.BUTT
        var inset = stroke / 2f + density
        for (i in 0..2) {
            val rect = RectF(inset, inset, width - inset, height - inset)
            paint.color = t.ringTrack
            canvas.drawArc(rect, 0f, 360f, false, paint)
            val f = springs[i].current.coerceIn(0f, 1f)
            if (f > 0.001f) {
                // Gradient sweep accent→accent2 on the outer ring only;
                // inner rings keep their own colours for legibility.
                if (i == 0 && t.accent != t.accent2) {
                    paint.shader = android.graphics.SweepGradient(
                        width / 2f, height / 2f,
                        intArrayOf(t.accent, t.accent2, t.accent), null)
                } else paint.shader = null
                paint.color = t.ringColors[i]
                canvas.drawArc(rect, -90f, 360f * f, false, paint)
                paint.shader = null
            }
            inset += stroke + stroke * 0.45f
        }
    }
}

/** Single ring (Focus countdown / splash / onboarding). */
class RingView(ctx: Context, private val t: VTheme, private val ringColor: Int) : View(ctx) {
    var fraction = 1f
        set(value) { field = value.coerceIn(0f, 1f); invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val stroke = width / 14f
        paint.strokeWidth = stroke
        paint.strokeCap = if (t.ringRoundCap) Paint.Cap.ROUND else Paint.Cap.BUTT
        val rect = RectF(stroke / 2f + 1f, stroke / 2f + 1f,
            width - stroke / 2f - 1f, height - stroke / 2f - 1f)
        paint.color = t.ringTrack
        canvas.drawArc(rect, 0f, 360f, false, paint)
        if (fraction > 0f) {
            paint.color = ringColor
            canvas.drawArc(rect, -90f, 360f * fraction, false, paint)
        }
    }
}

/** 7-day bar chart, today in accent. */
class BarsView(ctx: Context, private val t: VTheme) : View(ctx) {
    var values = IntArray(7)
        set(value) { field = value; invalidate() }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val max = maxOf(values.maxOrNull() ?: 0, 1)
        val gap = width * 0.035f
        val barW = (width - gap * (values.size + 1)) / values.size
        val radius = minOf(barW * 0.3f, Ui.dpF(context, t.radiusDp))
        for (i in values.indices) {
            val h = if (values[i] == 0) height * 0.03f
                else height * 0.12f + (height * 0.85f) * (values[i].toFloat() / max)
            val left = gap + i * (barW + gap)
            if (t.shadow == ShadowStyle.HARD) {
                paint.color = t.shadowColor
                canvas.drawRoundRect(RectF(left + 3f, height - h + 3f,
                    left + barW + 3f, height.toFloat()), radius, radius, paint)
            }
            paint.color = if (i == values.lastIndex) t.accent else t.faint
            if (i != values.lastIndex) paint.alpha = 140 else paint.alpha = 255
            canvas.drawRoundRect(RectF(left, height - h, left + barW, height.toFloat()),
                radius, radius, paint)
            paint.alpha = 255
        }
    }
}

/**
 * Live mini-preview of the Home screen in a given theme, drawn from the
 * theme's own tokens (background, ring, cards, tab bar) for the picker.
 */
class MiniHomeView(ctx: Context, private val t: VTheme) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bg = BgDrawable(t)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0 || h <= 0) return
        canvas.save()
        val clip = android.graphics.Path().apply {
            addRoundRect(RectF(0f, 0f, w, h), w * 0.09f, w * 0.09f,
                android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clip)
        bg.setBounds(0, 0, width, height)
        bg.draw(canvas)

        val pad = w * 0.09f
        // wordmark
        paint.typeface = t.typeface(bold = true, display = true)
        paint.textSize = w * 0.115f
        paint.color = t.text
        canvas.drawText("Veto" + t.wordmarkSuffix, pad, h * 0.105f, paint)
        // avatar dot
        paint.color = t.accent
        canvas.drawCircle(w - pad - w * 0.05f, h * 0.085f, w * 0.05f, paint)
        // date line
        paint.typeface = t.typeface()
        paint.textSize = w * 0.045f
        paint.color = t.muted
        canvas.drawText("Sat 12 Dec", pad, h * 0.145f, paint)

        // hero ring
        val cx = w / 2f; val cy = h * 0.36f; val r = w * 0.27f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = w * 0.045f
        paint.strokeCap = if (t.ringRoundCap) Paint.Cap.ROUND else Paint.Cap.BUTT
        paint.color = t.ringTrack
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = android.graphics.SweepGradient(cx, cy,
            intArrayOf(t.accent, t.accent2, t.accent), null)
        paint.color = t.accent
        canvas.drawArc(RectF(cx - r, cy - r, cx + r, cy + r), -90f, 265f, false, paint)
        paint.shader = null
        paint.style = Paint.Style.FILL
        paint.typeface = t.typeface(bold = true, display = true)
        paint.textSize = w * 0.17f
        paint.color = t.text
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText("37", cx, cy + w * 0.045f, paint)
        paint.typeface = t.typeface(bold = true)
        paint.textSize = w * 0.038f
        paint.color = t.muted
        canvas.drawText("BLOCKED TODAY", cx, cy + w * 0.105f, paint)
        paint.textAlign = Paint.Align.LEFT

        // stat cards
        val cardY = h * 0.585f; val cardH = h * 0.095f
        val gap = w * 0.03f
        val cardW = (w - pad * 2 - gap * 2) / 3f
        for (i in 0..2) {
            val left = pad + i * (cardW + gap)
            val fill = t.statSurfaces?.getOrNull(i) ?: t.surface
            drawMiniCard(canvas, RectF(left, cardY, left + cardW, cardY + cardH), fill)
        }
        // protection card
        val protY = cardY + cardH + h * 0.025f
        drawMiniCard(canvas, RectF(pad, protY, w - pad, protY + h * 0.1f), t.surface)
        paint.color = t.good
        val togW = w * 0.16f; val togH = h * 0.038f
        val togX = w - pad - w * 0.045f - togW
        val togY = protY + h * 0.05f - togH / 2f
        canvas.drawRoundRect(RectF(togX, togY, togX + togW, togY + togH),
            togH / 2f, togH / 2f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(togX + togW - togH / 2f, togY + togH / 2f, togH * 0.38f, paint)
        // shield glyph block
        paint.color = t.accent
        canvas.drawRoundRect(RectF(pad + w * 0.04f, protY + h * 0.028f,
            pad + w * 0.115f, protY + h * 0.072f), w * 0.02f, w * 0.02f, paint)

        // tab bar
        val tabY = h * 0.915f
        paint.color = t.tabBarBg
        canvas.drawRect(0f, tabY, w, h, paint)
        for (i in 0..4) {
            val tx = w * (0.1f + i * 0.2f)
            paint.color = if (i == 0) t.tabActive else t.faint
            canvas.drawCircle(tx, tabY + h * 0.032f, w * 0.026f, paint)
        }
        canvas.restore()
    }

    private fun drawMiniCard(canvas: Canvas, rect: RectF, fill: Int) {
        val r = minOf(Ui.dpF(context, t.radiusDp) * 0.55f, rect.height() / 2f)
        if (t.shadow == ShadowStyle.HARD) {
            paint.style = Paint.Style.FILL
            paint.color = t.shadowColor
            canvas.drawRoundRect(RectF(rect.left + 3f, rect.top + 3f,
                rect.right + 3f, rect.bottom + 3f), r, r, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(rect, r, r, paint)
        if (t.borderWidthDp > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = maxOf(1f, Ui.dpF(context, t.borderWidthDp) * 0.7f)
            paint.color = t.border
            canvas.drawRoundRect(rect, r, r, paint)
            paint.style = Paint.Style.FILL
        }
    }
}

/** Fade+rise tab transition using the spring integrator. */
fun View.springIn(riseDp: Float = 14f) {
    val density = resources.displayMetrics.density
    alpha = 0f
    translationY = riseDp * density
    animate().alpha(1f).translationY(0f)
        .setDuration(240)
        .setInterpolator(DecelerateInterpolator(1.6f))
        .start()
}
