package app.reelblocker.step1

import android.animation.ValueAnimator
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.TextView

/** Splash (v2 themed): ring sweep + wordmark, hands off at ~1.1 s. */
class SplashActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private var navigated = false
    private var ringAnimator: ValueAnimator? = null

    private val go = Runnable {
        if (navigated || isFinishing) return@Runnable
        navigated = true
        startActivity(Intent(this, MainActivity::class.java))
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = Themes.current(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = BgDrawable(t)
        }
        Ui.applySystemBarInsets(root)

        val ring = RingView(this, t, t.accent).apply { fraction = 0f }
        root.addView(ring, LinearLayout.LayoutParams(Ui.dp(this, 96f), Ui.dp(this, 96f)))

        val label = TextView(this).apply {
            text = "VETO" + t.wordmarkSuffix
            textSize = 16f
            typeface = t.typeface(bold = true, display = true)
            letterSpacing = 0.35f
            setTextColor(t.text)
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@SplashActivity, 22f), 0, 0)
            alpha = 0f
            translationY = Ui.dp(this@SplashActivity, 8f).toFloat()
        }
        root.addView(label)
        setContentView(root)

        ringAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 700
            interpolator = DecelerateInterpolator()
            addUpdateListener { ring.fraction = it.animatedValue as Float }
            start()
        }
        label.animate().alpha(1f).translationY(0f)
            .setStartDelay(150).setDuration(600).start()

        handler.postDelayed(go, TOTAL_MS)
    }

    override fun onDestroy() {
        handler.removeCallbacks(go)
        ringAnimator?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TOTAL_MS = 1_100L
    }
}
