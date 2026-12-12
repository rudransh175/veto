package app.reelblocker.step1

import android.animation.ObjectAnimator
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Settings-lock gate (v2 themed, same flow as v1): PIN → 60 s countdown
 * → typed phrase → pending loosening change applied HERE, so a discarded
 * gate can never half-apply. Leaving mid-countdown aborts.
 *
 * v2 additions: the gate also serves strict mode (gateRequired = lock OR
 * strict), with two new pending actions — ACTION_STRICT_OFF and
 * ACTION_SCHEDULE (replacement schedule list stashed in Prefs). Setting
 * a PIN while "strict_pending" is set switches strict mode on.
 */
class LockGateActivity : Activity() {

    private lateinit var t: VTheme
    private var mode: String = MODE_SET_PIN
    private var action: String = ""
    private var allowIg: Boolean = true
    private var allowValue: Int = 0
    private var limitIg: Boolean = true
    private var limitValue: Int = 0

    private var step = STEP_PIN
    private lateinit var col: LinearLayout
    private var countdownEndMs = 0L

    private lateinit var pinInput: EditText
    private lateinit var pinError: TextView
    private lateinit var pinWait: TextView
    private lateinit var pinConfirm: Button
    private lateinit var countNum: TextView

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            when (step) {
                STEP_PIN -> if (::pinWait.isInitialized) updatePinWait()
                STEP_COUNTDOWN -> {
                    val remain = countdownEndMs - System.currentTimeMillis()
                    if (remain <= 0) showPhraseStep()
                    else if (::countNum.isInitialized)
                        countNum.text = ((remain + 999) / 1000).toString()
                }
            }
            if (!isFinishing) handler.postDelayed(this, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t = Themes.current(this)
        mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_SET_PIN
        action = intent.getStringExtra(EXTRA_ACTION) ?: ""
        allowIg = intent.getBooleanExtra(EXTRA_ALLOW_IG, true)
        allowValue = intent.getIntExtra(EXTRA_ALLOW_VALUE, 0)
        limitIg = intent.getBooleanExtra(EXTRA_LIMIT_IG, true)
        limitValue = intent.getIntExtra(EXTRA_LIMIT_VALUE, 0)

        // Gating with no PIN makes no sense (stale launch). Strict mode
        // implies a PIN exists (enforced when it's switched on).
        if (mode != MODE_SET_PIN && !Prefs.pinIsSet(this)) {
            finish()
            return
        }

        col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = BgDrawable(t)
            setPadding(Ui.dp(this@LockGateActivity, 24f), Ui.dp(this@LockGateActivity, 24f),
                Ui.dp(this@LockGateActivity, 24f), Ui.dp(this@LockGateActivity, 24f))
        }
        Ui.applySystemBarInsets(col)
        setContentView(col)

        if (mode == MODE_SET_PIN) showNewPinStep(firstTime = true)
        else showPinStep()
        handler.post(ticker)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Deliberately ignored (v1): a second launch can't stack a gate
        // or restart the countdown; the first pending change survives.
    }

    override fun onPause() {
        super.onPause()
        if (step == STEP_COUNTDOWN && !isFinishing) finish()
    }

    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        super.onDestroy()
    }

    // ================= STEP 1 — PIN =================

    private fun showPinStep() {
        step = STEP_PIN
        col.removeAllViews()
        col.addView(titleText("Settings lock"))
        col.addView(subText("Enter your PIN ${actionDescription()}."))
        pinInput = pinField("PIN")
        col.addView(pinInput)
        pinError = errorText()
        col.addView(pinError)
        pinWait = subText("").apply { setTextColor(t.bad) }
        col.addView(pinWait)
        pinConfirm = Ui.primaryButton(this, t, "Continue") { submitPin() }
        col.addView(pinConfirm)
        col.addView(cancelLink())
        updatePinWait()
    }

    private fun actionDescription(): String = when {
        mode == MODE_CHANGE_PIN -> "to change your PIN"
        action == ACTION_TURN_OFF -> "to turn protection OFF"
        action == ACTION_ALLOWANCE ->
            "to raise the ${if (allowIg) "Instagram Reels" else "YouTube Shorts"} allowance to $allowValue"
        action == ACTION_APP_LIMIT ->
            "to raise the ${if (limitIg) "Instagram" else "YouTube"} app time limit to $limitValue min/day"
        action == ACTION_LOCK_OFF -> "to turn the settings lock OFF"
        action == ACTION_STRICT_OFF -> "to turn strict mode OFF"
        action == ACTION_SCHEDULE -> "to change your schedules"
        else -> "to continue"
    }

    private fun updatePinWait(): Boolean {
        val remain = Prefs.lockWaitUntil(this) - System.currentTimeMillis()
        val waiting = remain > 0
        pinConfirm.isEnabled = !waiting
        pinConfirm.alpha = if (waiting) 0.4f else 1f
        pinWait.visibility = if (waiting) View.VISIBLE else View.GONE
        if (waiting) pinWait.text = "Too many wrong PINs — try again in ${(remain + 999) / 1000} s."
        return waiting
    }

    private fun submitPin() {
        if (updatePinWait()) return
        val pin = pinInput.text.toString()
        if (!Prefs.verifyPin(this, pin)) {
            val n = Prefs.lockWrongCount(this) + 1
            if (n >= MAX_WRONG) {
                Prefs.setLockWrongCount(this, 0)
                Prefs.setLockWaitUntil(this, System.currentTimeMillis() + WRONG_WAIT_MS)
                showPinError("Too many wrong tries. Wait 30 seconds.")
            } else {
                Prefs.setLockWrongCount(this, n)
                showPinError("Wrong PIN — ${MAX_WRONG - n} tries left before a wait.")
            }
            shake(pinInput)
            pinInput.text.clear()
            updatePinWait()
            return
        }
        Prefs.setLockWrongCount(this, 0)
        showCountdownStep()
    }

    private fun showPinError(msg: String) {
        pinError.text = msg
        pinError.visibility = View.VISIBLE
    }

    // ================= STEP 2 — 60 s countdown =================

    private fun showCountdownStep() {
        step = STEP_COUNTDOWN
        countdownEndMs = System.currentTimeMillis() + COUNTDOWN_MS
        col.removeAllViews()
        col.addView(titleText("One minute"))
        col.addView(subText(
            "Loosening is slow on purpose. Stay on this screen — " +
                "leaving cancels the change and nothing is applied."))
        countNum = Ui.title(this, t, "60", 72f).apply {
            gravity = Gravity.CENTER
            setPadding(0, Ui.dp(this@LockGateActivity, 36f), 0, Ui.dp(this@LockGateActivity, 36f))
        }
        col.addView(countNum)
        col.addView(cancelLink())
    }

    // ================= STEP 3 — typed phrase =================

    private fun showPhraseStep() {
        step = STEP_PHRASE
        col.removeAllViews()
        col.addView(titleText("Type it to mean it"))
        col.addView(subText("Type this phrase exactly to apply the change:"))
        val card = Ui.card(this, t)
        card.addView(Ui.text(this, t, "\"$PHRASE\"", 16f, t.text, display = true).apply {
            gravity = Gravity.CENTER
        })
        col.addView(card)

        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            textSize = 16f
            typeface = t.typeface()
            setTextColor(t.text)
            setHintTextColor(t.faint)
            hint = "Type the phrase"
            setPadding(Ui.dp(this@LockGateActivity, 16f), Ui.dp(this@LockGateActivity, 14f),
                Ui.dp(this@LockGateActivity, 16f), Ui.dp(this@LockGateActivity, 14f))
            background = Ui.fieldBg(this@LockGateActivity, t)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@LockGateActivity, 16f) }
        }
        col.addView(input)
        val err = errorText()
        col.addView(err)
        col.addView(Ui.primaryButton(this, t, "Apply the change") {
            val typed = input.text.toString().trim()
            if (typed.equals(PHRASE, ignoreCase = true)) {
                if (mode == MODE_CHANGE_PIN) showNewPinStep(firstTime = false)
                else {
                    applyPending()
                    finish()
                }
            } else {
                err.text = "That doesn't match — check the wording and try again."
                err.visibility = View.VISIBLE
                shake(input)
            }
        })
        col.addView(cancelLink())
    }

    // ================= PIN set / change =================

    private fun showNewPinStep(firstTime: Boolean) {
        step = STEP_NEWPIN
        col.removeAllViews()
        if (firstTime) {
            col.addView(titleText("Set your PIN"))
            col.addView(subText(
                "Pick a 4–6 digit PIN. Turning the lock ON is instant — after that, " +
                    "loosening anything (protection off, a bigger allowance, schedules, " +
                    "this lock) takes the PIN, a 60-second wait and a typed phrase.\n\n" +
                    "Forgot your PIN later? There is NO recovery. The only reset is " +
                    "clearing this app's data or reinstalling — and that erases all " +
                    "your stats too."))
        } else {
            col.addView(titleText("Choose a new PIN"))
            col.addView(subText("4–6 digits. The new PIN replaces the old one."))
        }
        val pin1 = pinField("New PIN")
        val pin2 = pinField("Repeat PIN")
        col.addView(pin1)
        col.addView(pin2)
        val err = errorText()
        col.addView(err)
        col.addView(Ui.primaryButton(this, t,
            if (firstTime) "Turn on lock" else "Set new PIN") {
            val a = pin1.text.toString()
            val b = pin2.text.toString()
            when {
                !a.matches(Regex("\\d{4,6}")) -> {
                    err.text = "PIN must be 4–6 digits."; err.visibility = View.VISIBLE; shake(pin1)
                }
                a != b -> {
                    err.text = "The two PINs don't match."; err.visibility = View.VISIBLE; shake(pin2)
                }
                else -> {
                    Prefs.setPin(this, a)
                    if (firstTime) {
                        Prefs.setLockEnabled(this, true)
                        if (Prefs.strictPending(this)) {
                            Prefs.setStrictMode(this, true)
                            Prefs.setStrictPending(this, false)
                        }
                    }
                    finish()
                }
            }
        })
        col.addView(cancelLink())
    }

    // ================= apply =================

    private fun applyPending() {
        when (action) {
            ACTION_TURN_OFF -> Prefs.setEnabled(this, false)
            ACTION_ALLOWANCE -> Prefs.setAllowance(this, allowIg, allowValue)
            ACTION_APP_LIMIT -> Prefs.setAppLimitMin(this, limitIg, limitValue)
            ACTION_LOCK_OFF -> Prefs.clearPinAndLock(this)
            ACTION_STRICT_OFF -> Prefs.setStrictMode(this, false)
            ACTION_SCHEDULE -> Prefs.applyPendingSchedules(this)
        }
    }

    // ================= helpers =================

    private fun titleText(s: String) = Ui.title(this, t, s, 26f)

    private fun subText(s: String) = Ui.text(this, t, s, 13.5f, t.muted).apply {
        setLineSpacing(0f, 1.45f)
        setPadding(0, Ui.dp(this@LockGateActivity, 8f), 0, 0)
    }

    private fun errorText() = Ui.text(this, t, "", 13f, t.bad).apply {
        setPadding(0, Ui.dp(this@LockGateActivity, 10f), 0, 0)
        visibility = View.GONE
    }

    private fun pinField(hintText: String) = EditText(this).apply {
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        filters = arrayOf(InputFilter.LengthFilter(6))
        textSize = 22f
        gravity = Gravity.CENTER
        typeface = t.typeface()
        setTextColor(t.text)
        setHintTextColor(t.faint)
        hint = hintText
        setPadding(Ui.dp(this@LockGateActivity, 16f), Ui.dp(this@LockGateActivity, 14f),
            Ui.dp(this@LockGateActivity, 16f), Ui.dp(this@LockGateActivity, 14f))
        background = Ui.fieldBg(this@LockGateActivity, t)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(this@LockGateActivity, 16f) }
    }

    private fun cancelLink() = Ui.text(this, t, "Cancel", 13f, t.faint).apply {
        gravity = Gravity.CENTER
        setPadding(0, Ui.dp(this@LockGateActivity, 18f), 0, Ui.dp(this@LockGateActivity, 6f))
        isClickable = true
        Ui.pressable(this)
        setOnClickListener { finish() }
    }

    private fun shake(v: View) {
        ObjectAnimator.ofFloat(v, View.TRANSLATION_X, 0f, 12f, -12f, 8f, -8f, 0f).apply {
            duration = 300
            start()
        }
    }

    companion object {
        const val PHRASE = "I am choosing to loosen my guard"

        private const val EXTRA_MODE = "mode"
        private const val EXTRA_ACTION = "action"
        private const val EXTRA_ALLOW_IG = "allow_ig"
        private const val EXTRA_ALLOW_VALUE = "allow_value"
        private const val EXTRA_LIMIT_IG = "limit_ig"
        private const val EXTRA_LIMIT_VALUE = "limit_value"

        const val MODE_SET_PIN = "set_pin"
        const val MODE_GATE = "gate"
        const val MODE_CHANGE_PIN = "change_pin"

        const val ACTION_TURN_OFF = "turn_off"
        const val ACTION_ALLOWANCE = "allowance"
        const val ACTION_APP_LIMIT = "app_limit"
        const val ACTION_LOCK_OFF = "lock_off"
        const val ACTION_STRICT_OFF = "strict_off"
        const val ACTION_SCHEDULE = "schedule"

        private const val STEP_PIN = 0
        private const val STEP_COUNTDOWN = 1
        private const val STEP_PHRASE = 2
        private const val STEP_NEWPIN = 3

        private const val COUNTDOWN_MS = 60_000L
        private const val MAX_WRONG = 5
        private const val WRONG_WAIT_MS = 30_000L

        fun launchSetPin(ctx: Context) {
            ctx.startActivity(Intent(ctx, LockGateActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_SET_PIN))
        }

        fun launchChangePin(ctx: Context) {
            ctx.startActivity(Intent(ctx, LockGateActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_CHANGE_PIN))
        }

        fun launchTurnOff(ctx: Context) = launchGate(ctx, ACTION_TURN_OFF, true, 0)
        fun launchLockOff(ctx: Context) = launchGate(ctx, ACTION_LOCK_OFF, true, 0)
        fun launchStrictOff(ctx: Context) = launchGate(ctx, ACTION_STRICT_OFF, true, 0)
        fun launchSchedule(ctx: Context) = launchGate(ctx, ACTION_SCHEDULE, true, 0)

        fun launchAllowance(ctx: Context, ig: Boolean, value: Int) =
            launchGate(ctx, ACTION_ALLOWANCE, ig, value)

        fun launchAppLimit(ctx: Context, ig: Boolean, value: Int) {
            ctx.startActivity(Intent(ctx, LockGateActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_GATE)
                .putExtra(EXTRA_ACTION, ACTION_APP_LIMIT)
                .putExtra(EXTRA_LIMIT_IG, ig)
                .putExtra(EXTRA_LIMIT_VALUE, value))
        }

        private fun launchGate(ctx: Context, action: String, ig: Boolean, value: Int) {
            ctx.startActivity(Intent(ctx, LockGateActivity::class.java)
                .putExtra(EXTRA_MODE, MODE_GATE)
                .putExtra(EXTRA_ACTION, action)
                .putExtra(EXTRA_ALLOW_IG, ig)
                .putExtra(EXTRA_ALLOW_VALUE, value))
        }
    }
}
