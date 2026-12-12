package app.reelblocker.step1

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Veto 2.0 main UI. Five tabs (Home / Stats / Focus / Shield / Circle),
 * every pixel rendered from the current [VTheme] tokens — all 8 mockup
 * directions are selectable themes (Shield → Appearance).
 *
 * Smoothness rules: tab views are built once and kept; the 500 ms ticker
 * touches only the focus countdown and (every ~10 s) the watchdog card;
 * refreshes update text/ring values in place, never rebuild trees, so
 * scroll positions survive. Rings and the hero counter ride the spring
 * integrator in Ui.kt.
 *
 * v2 features here: theme picker with live mini-previews, schedules
 * (strict windows), strict mode, service watchdog (card + notification),
 * "Report missed reel". All v1 features and copy preserved.
 */
class MainActivity : Activity() {

    private lateinit var t: VTheme

    // Tabs
    private lateinit var tabViews: List<View>
    private lateinit var tabLabels: List<TextView>
    private var currentTab = 0
    private var themePicker: View? = null

    // Home
    private lateinit var watchdogCard: LinearLayout
    private lateinit var streakPill: TextView
    private lateinit var rings: RingsView
    private lateinit var legendAttempts: TextView
    private lateinit var legendSaved: TextView
    private lateinit var legendStreak: TextView
    private lateinit var heroNum: TextView
    private lateinit var heroSentence: TextView
    private lateinit var pillBlocked: TextView
    private lateinit var pillSaved: TextView
    private lateinit var pillScore: TextView
    private lateinit var homeIgRow: TextView
    private lateinit var homeYtRow: TextView
    private lateinit var homeUnattr: TextView
    private lateinit var homeOffNote: TextView
    private var heroSpring = Spring(0f, stiffness = 90f, damping = 16f)
    private var heroFramePosted = false

    // Stats
    private lateinit var statsSentence: TextView
    private lateinit var bars: BarsView
    private lateinit var barValues: List<TextView>
    private lateinit var barDays: List<TextView>
    private lateinit var statsIg: TextView
    private lateinit var statsYt: TextView
    private lateinit var statsIgW: TextView
    private lateinit var statsYtW: TextView
    private lateinit var statsSaved: TextView
    private lateinit var statsUnattr: TextView
    private lateinit var statsScore: TextView
    private lateinit var statsLongest: TextView
    private lateinit var statsTotal: TextView

    // Focus
    private lateinit var focusRing: RingView
    private lateinit var focusTime: TextView
    private lateinit var focusBtn: Button
    private lateinit var focusStatus: TextView
    private lateinit var focusWeek: TextView
    private val chipViews = HashMap<Int, TextView>()
    private var focusCompleteMsg = false
    private var focusNote: String? = null
    private lateinit var focusBlockIgSw: Switch
    private lateinit var focusBlockYtSw: Switch

    // Shield
    private lateinit var allowIgNum: TextView
    private lateinit var allowYtNum: TextView
    private lateinit var allowIgState: TextView
    private lateinit var allowYtState: TextView
    private val allowChipsIg = HashMap<Int, TextView>()
    private val allowChipsYt = HashMap<Int, TextView>()
    private lateinit var appLimitIgNum: TextView
    private lateinit var appLimitYtNum: TextView
    private lateinit var appLimitIgState: TextView
    private lateinit var appLimitYtState: TextView
    private val appLimitChipsIg = HashMap<Int, TextView>()
    private val appLimitChipsYt = HashMap<Int, TextView>()
    private lateinit var lockState: TextView
    private lateinit var lockBtnPrimary: Button
    private lateinit var lockBtnSecondary: Button
    private lateinit var strictSwitch: Switch
    private lateinit var strictState: TextView
    private lateinit var scheduleList: LinearLayout
    private lateinit var scheduleActiveLine: TextView
    private lateinit var themeNameLine: TextView
    private lateinit var a11yIcon: TextView
    private lateinit var a11yState: TextView
    private lateinit var battIcon: TextView
    private lateinit var battState: TextView
    private lateinit var autoIcon: TextView
    private lateinit var recentsIcon: TextView
    private lateinit var autoCheck: CheckBox
    private lateinit var recentsCheck: CheckBox
    private lateinit var logView: TextView

    // Circle
    private lateinit var circleNameInput: EditText
    private lateinit var circleCodeView: TextView
    private lateinit var circleAddInput: EditText
    private lateinit var circleAddStatus: TextView
    private lateinit var circleBoard: LinearLayout
    private lateinit var circleEmpty: TextView

    // Onboarding
    private var inOnboarding = false
    private var obIndex = 0
    private lateinit var obPages: List<View>
    private lateinit var obDots: TextView
    private lateinit var obNext: Button
    private lateinit var obA11yStatus: TextView

    // Protection cards (Home + Shield share one pref)
    private lateinit var homeSwitch: Switch
    private lateinit var shieldSwitch: Switch
    private lateinit var homeProtTitle: TextView
    private lateinit var homeProtSub: TextView
    private lateinit var shieldProtTitle: TextView
    private lateinit var shieldProtSub: TextView
    private var syncingSwitch = false

    private val handler = Handler(Looper.getMainLooper())
    private var tickCount = 0
    private var watchdogNotified = false
    private val ticker = object : Runnable {
        override fun run() {
            if (Prefs.recordFocusIfDone(this@MainActivity)) focusCompleteMsg = true
            if (currentTab == TAB_FOCUS || Prefs.focusActive(this@MainActivity))
                updateFocusUI()
            if (++tickCount % 20 == 0) checkWatchdog()
            handler.postDelayed(this, 500)
        }
    }

    private fun dp(v: Float) = Ui.dp(this, v)
    private fun screenWDp() =
        resources.displayMetrics.widthPixels / resources.displayMetrics.density

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        t = Themes.current(this)
        currentTab = savedInstanceState?.getInt("tab", 0) ?: 0
        if (Prefs.onboarded(this)) buildMainUI() else buildOnboarding()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", currentTab)
    }

    private fun buildMainUI() {
        inOnboarding = false
        val root = FrameLayout(this).apply { background = BgDrawable(t) }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        Ui.applySystemBarInsets(col)
        val content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        col.addView(content)

        tabViews = listOf(buildHome(), buildStats(), buildFocus(), buildShield(), buildCircle())
        tabViews.forEach { content.addView(it) }

        // --- Bottom tab bar ---
        col.addView(View(this).apply {
            setBackgroundColor(t.border)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, dp(1f)))
        })
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(t.tabBarBg)
            setPadding(dp(6f), dp(6f), dp(6f), dp(8f))
        }
        tabLabels = listOf("Home", "Stats", "Focus", "Shield", "Circle").mapIndexed { i, name ->
            TextView(this).apply {
                text = if (t.uppercase) name.uppercase() else name
                textSize = 11.5f
                gravity = Gravity.CENTER
                typeface = t.typeface(bold = true)
                if (t.uppercase) letterSpacing = t.letterSpacing
                setPadding(0, dp(9f), 0, dp(9f))
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginStart = dp(3f); marginEnd = dp(3f) }
                Ui.pressable(this)
                setOnClickListener { showTab(i) }
            }
        }
        tabLabels.forEach { tabBar.addView(it) }
        col.addView(tabBar)
        root.addView(col)
        setContentView(root)
        showTab(currentTab.coerceIn(0, 4))
    }

    override fun onResume() {
        super.onResume()
        if (inOnboarding) { refreshObA11y(); return }
        if (Prefs.recordFocusIfDone(this)) focusCompleteMsg = true
        refreshCurrent()
        checkWatchdog()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (themePicker != null) closeThemePicker() else super.onBackPressed()
    }

    private fun showTab(i: Int) {
        currentTab = i
        tabViews.forEachIndexed { idx, v ->
            v.visibility = if (idx == i) View.VISIBLE else View.GONE
        }
        tabViews[i].springIn()
        tabLabels.forEachIndexed { idx, v ->
            val active = idx == i
            v.setTextColor(if (active) t.tabActive else t.faint)
            v.background = if (active && t.tabActiveBg != 0) GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = Ui.dpF(this@MainActivity, 999f)
                setColor(t.tabActiveBg)
                if (t.shadow == ShadowStyle.HARD) setStroke(dp(2f), t.border)
            } else null
        }
        if (i == TAB_FOCUS && Prefs.focusDoneUnseen(this)) {
            focusCompleteMsg = true
            Prefs.clearFocusDoneUnseen(this)
        }
        refreshCurrent()
    }

    private fun refreshCurrent() {
        when (currentTab) {
            TAB_HOME -> refreshHome()
            TAB_STATS -> refreshStats()
            TAB_FOCUS -> updateFocusUI()
            TAB_SHIELD -> refreshShield()
            TAB_CIRCLE -> refreshCircle()
        }
    }

    // ================= WATCHDOG =================
    // If protection is ON but the accessibility service is dead (Realme
    // killed it / user toggled it off), say so loudly: in-app card +
    // notification. No POST_NOTIFICATIONS permission is requested (zero-
    // permission promise); on Android 13+ the notification may simply
    // not show, and the card is the fallback.

    private fun checkWatchdog() {
        if (inOnboarding) return
        val dead = Prefs.isEnabled(this) && !isServiceEnabled()
        if (::watchdogCard.isInitialized)
            watchdogCard.visibility = if (dead) View.VISIBLE else View.GONE
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (dead && !watchdogNotified) {
            watchdogNotified = true
            val channel = NotificationChannel(
                "veto_watchdog", "Protection alerts", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(channel)
            val pi = PendingIntent.getActivity(
                this, 0, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val notif = android.app.Notification.Builder(this, "veto_watchdog")
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle("Veto protection is off")
                .setContentText("Accessibility got turned off — Reels & Shorts aren't being blocked. Tap to fix.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            try { nm.notify(1, notif) } catch (e: Exception) { /* card is the fallback */ }
        } else if (!dead && watchdogNotified) {
            watchdogNotified = false
            nm.cancel(1)
        }
    }

    // ================= HOME =================

    private fun buildHome(): View {
        val col = tabColumn()

        // Watchdog warning (hidden unless service dead + protection on)
        watchdogCard = Ui.card(this, t, fill = t.surface).apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = 0
            visibility = View.GONE
        }
        watchdogCard.addView(Ui.text(this, t, "⚠ Protection can't work", 16f, t.bad, bold = true))
        watchdogCard.addView(Ui.text(this, t,
            "Accessibility is OFF — Realme may have killed it, or it was toggled off. " +
                "Reels & Shorts are not being blocked right now.",
            12.5f, t.muted).apply {
            setPadding(0, dp(4f), 0, 0); setLineSpacing(0f, 1.4f)
        })
        watchdogCard.addView(Ui.primaryButton(this, t, "Fix in Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(watchdogCard)

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, 0)
        }
        val headCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headCol.addView(Ui.title(this, t, "Veto" + t.wordmarkSuffix, 28f))
        headCol.addView(Ui.text(this, t, dateLine(), 12f, t.muted).apply {
            if (t.uppercase) letterSpacing = t.letterSpacing
        })
        topRow.addView(headCol)
        streakPill = Ui.pill(this, t)
        topRow.addView(streakPill)
        col.addView(topRow)

        // Rings + legend
        val ringRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(18f), 0, dp(4f))
        }
        rings = RingsView(this, t)
        val ringDp = (screenWDp() * 0.38f).coerceIn(124f, 176f)
        ringRow.addView(rings, LinearLayout.LayoutParams(dp(ringDp), dp(ringDp)))
        val legend = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), 0, 0, 0)
        }
        legendAttempts = legendLine(legend, t.ringColors[0])
        legendSaved = legendLine(legend, t.ringColors[1])
        legendStreak = legendLine(legend, t.ringColors[2])
        ringRow.addView(legend)
        col.addView(ringRow)

        // Hero
        heroNum = Ui.title(this, t, "0", 56f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
        }
        col.addView(heroNum)
        col.addView(Ui.label(this, t, "attempts blocked today").apply {
            gravity = Gravity.CENTER
        })
        heroSentence = Ui.text(this, t, "", 13.5f, t.text).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8f), dp(10f), dp(8f), 0)
            setLineSpacing(0f, 1.4f)
        }
        col.addView(heroSentence)

        val pills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(14f), 0, dp(2f))
        }
        pillBlocked = Ui.pill(this, t); pillSaved = Ui.pill(this, t); pillScore = Ui.pill(this, t)
        pills.addView(pillBlocked); pills.addView(pillSaved); pills.addView(pillScore)
        col.addView(pills)

        col.addView(protectionCard(isHome = true))

        homeOffNote = Ui.text(this, t, "", 12f, t.muted).apply {
            setPadding(dp(2f), dp(10f), 0, 0)
            visibility = View.GONE
        }
        col.addView(homeOffNote)

        homeIgRow = appRow(col, "Instagram Reels")
        homeYtRow = appRow(col, "YouTube Shorts")
        homeUnattr = Ui.text(this, t, "", 11.5f, t.faint).apply {
            setPadding(0, dp(8f), 0, 0)
        }
        col.addView(homeUnattr)

        return scroll(col)
    }

    private fun refreshHome() {
        val today = LocalDate.now()
        val attempts = Prefs.blocksOn(this, today)
        val streak = Prefs.currentStreak(this)
        streakPill.text = if (streak > 0) "$streak day streak" else "No streak yet"

        val goal = maxOf(ceil(Prefs.avgAttemptsPrev7(this)).toInt(), attempts, 1)
        val savedToday = Prefs.minutesSaved(attempts)
        val bestSaved = maxOf(Prefs.last7Days(this).maxOf { Prefs.minutesSaved(it.second) }, 1)
        rings.setFractions(floatArrayOf(
            attempts.toFloat() / goal,
            savedToday.toFloat() / bestSaved,
            minOf(streak, 7) / 7f
        ))
        legendAttempts.text = "$attempts/$goal attempts stopped"
        legendSaved.text = "$savedToday min saved (est.)"
        legendStreak.text = "$streak day streak"

        // Hero counter rides the spring toward the real value.
        heroSpring.target = attempts.toFloat()
        if (!heroFramePosted) {
            heroFramePosted = true
            heroNum.postOnAnimation(object : Runnable {
                override fun run() {
                    val v = heroSpring.step(0.016f)
                    heroNum.text = v.roundToInt().toString()
                    if (!heroSpring.settled) heroNum.postOnAnimation(this)
                    else heroFramePosted = false
                }
            })
        }
        val lastMs = Prefs.lastBlockMs(this)
        heroSentence.text = when {
            attempts == 0 -> "No attempts yet today."
            lastMs == 0L -> "Some of these were blocked before this update — time and app weren't recorded."
            else -> {
                val app = if (Prefs.lastBlockApp(this) == "yt") "YouTube Shorts" else "Instagram Reels"
                val fmt = if (isToday(lastMs)) SimpleDateFormat("h:mm a", Locale.US)
                    else SimpleDateFormat("EEE h:mm a", Locale.US)
                "$savedToday minutes given back (est.). Last blocked ${fmt.format(Date(lastMs))} · $app."
            }
        }
        pillBlocked.text = "$attempts blocked"
        pillSaved.text = "$savedToday min saved"
        pillScore.text = "Score ${Prefs.focusScore(this)}"

        homeIgRow.text = "${Prefs.watchedToday(this, true)} watched · " +
            "${Prefs.blocksOnApp(this, today, true)} stopped"
        homeYtRow.text = "${Prefs.watchedToday(this, false)} watched · " +
            "${Prefs.blocksOnApp(this, today, false)} stopped"
        val countingOnly = !Prefs.isEnabled(this) && isServiceEnabled()
        homeOffNote.visibility = if (countingOnly) View.VISIBLE else View.GONE
        if (countingOnly) homeOffNote.text = "Still counting what you watch."
        val unattr = Prefs.todayUnattributed(this)
        homeUnattr.text = if (unattr > 0)
            "+$unattr blocked before the per-app update — app not recorded." else ""
        homeUnattr.visibility = if (unattr > 0) View.VISIBLE else View.GONE

        syncProtection(homeSwitch, homeProtTitle, homeProtSub)
        checkWatchdog()
    }

    // ================= STATS =================

    private fun buildStats(): View {
        val col = tabColumn()
        col.addView(Ui.title(this, t, "This week", 26f))
        statsSentence = Ui.text(this, t, "", 13f, t.muted).apply {
            setPadding(0, dp(6f), 0, 0)
            setLineSpacing(0f, 1.45f)
        }
        col.addView(statsSentence)

        val chartCard = Ui.card(this, t)
        chartCard.addView(Ui.label(this, t, "Attempts per day"))
        bars = BarsView(this, t)
        chartCard.addView(bars, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(100f)).apply { topMargin = dp(12f) })
        barValues = (0..6).map {
            TextView(this).apply {
                textSize = 11f; setTextColor(t.muted); gravity = Gravity.CENTER
                typeface = t.typeface(bold = true)
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        chartCard.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
            barValues.forEach { addView(it) }
        })
        barDays = (0..6).map {
            TextView(this).apply {
                textSize = 10f; setTextColor(t.faint); gravity = Gravity.CENTER
                typeface = t.typeface()
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
        chartCard.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            barDays.forEach { addView(it) }
        })
        col.addView(chartCard)

        val totals = Ui.card(this, t)
        statsIg = totalsRow(totals, "Instagram Reels")
        statsYt = totalsRow(totals, "YouTube Shorts")
        statsIgW = totalsRow(totals, "Instagram Reels watched (est.)")
        statsYtW = totalsRow(totals, "YouTube Shorts watched (est.)")
        statsSaved = totalsRow(totals, "Time given back (est.)")
        col.addView(totals)
        statsUnattr = Ui.text(this, t, "", 11.5f, t.faint).apply {
            setPadding(dp(4f), dp(2f), 0, 0)
        }
        col.addView(statsUnattr)

        statsScore = plainRow(col, "Focus score today")
        statsLongest = plainRow(col, "Longest streak")
        statsTotal = plainRow(col, "Blocked all-time")
        return scroll(col)
    }

    private fun refreshStats() {
        val week = Prefs.last7Days(this)
        val total = week.sumOf { it.second }
        val best = week.maxByOrNull { it.second }
        statsSentence.text = if (total == 0) "No attempts recorded in the last 7 days yet."
            else "$total attempts stopped in the last 7 days. Best day: " +
                "${best!!.first.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)}, ${best.second}."

        bars.values = week.map { it.second }.toIntArray()
        week.forEachIndexed { i, (date, count) ->
            barValues[i].text = count.toString()
            barDays[i].text = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)
                .take(1).uppercase(Locale.US)
        }

        val today = LocalDate.now()
        var igWeek = 0; var ytWeek = 0
        for (i in 0..6) {
            val d = today.minusDays(i.toLong())
            igWeek += Prefs.blocksOnApp(this, d, true)
            ytWeek += Prefs.blocksOnApp(this, d, false)
        }
        statsIg.text = igWeek.toString()
        statsYt.text = ytWeek.toString()
        statsIgW.text = Prefs.watchedThisWeek(this, true).toString()
        statsYtW.text = Prefs.watchedThisWeek(this, false).toString()
        statsSaved.text = fmtMinutes(Prefs.minutesSaved(total))
        val unattr = total - igWeek - ytWeek
        statsUnattr.text = if (unattr > 0)
            "$unattr of these were blocked before the per-app update — app not recorded." else ""
        statsUnattr.visibility = if (unattr > 0) View.VISIBLE else View.GONE

        statsScore.text = Prefs.focusScore(this).toString()
        statsLongest.text = "${Prefs.longestStreak(this)} days"
        statsTotal.text = Prefs.totalAllTime(this).toString()
    }

    // ================= FOCUS =================

    private fun buildFocus(): View {
        val col = tabColumn()
        col.addView(Ui.title(this, t, "Focus", 26f))
        col.addView(Ui.text(this, t,
            "Your deep-work timer. The apps you pick below close completely while it runs.",
            13f, t.muted).apply { setPadding(0, dp(6f), 0, 0) })

        val focusRingDp = (screenWDp() * 0.62f).coerceIn(200f, 280f)
        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(focusRingDp + 16f)
            ).apply { topMargin = dp(16f) }
        }
        focusRing = RingView(this, t, t.good)
        ringBox.addView(focusRing, FrameLayout.LayoutParams(
            dp(focusRingDp), dp(focusRingDp), Gravity.CENTER))
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        focusTime = Ui.title(this, t, "25:00", 48f).apply { gravity = Gravity.CENTER }
        center.addView(focusTime)
        center.addView(Ui.label(this, t, "Deep work").apply { gravity = Gravity.CENTER })
        ringBox.addView(center, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        col.addView(ringBox)

        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(16f), 0, 0)
        }
        for (d in listOf(15, 25, 50, 90)) {
            val chip = Ui.chip(this, t, "$d min") {
                if (!Prefs.focusActive(this@MainActivity)) {
                    Prefs.setFocusDuration(this@MainActivity, d)
                    focusNote = null
                    updateFocusUI()
                }
            }
            chipViews[d] = chip
            chips.addView(chip)
        }
        col.addView(chips)

        focusBlockIgSw = focusBlockRow(col, "Block Instagram during focus",
            Prefs.focusBlockIg(this)) { Prefs.setFocusBlockIg(this@MainActivity, it) }
        focusBlockYtSw = focusBlockRow(col, "Block YouTube during focus",
            Prefs.focusBlockYt(this)) { Prefs.setFocusBlockYt(this@MainActivity, it) }

        focusBtn = Ui.primaryButton(this, t, "Start focus") {
            if (Prefs.focusActive(this@MainActivity)) {
                Prefs.cancelFocus(this@MainActivity)
                focusNote = "Session ended early — not counted."
                focusCompleteMsg = false
            } else {
                Prefs.startFocus(this@MainActivity, Prefs.focusDuration(this@MainActivity))
                focusNote = null
                focusCompleteMsg = false
            }
            updateFocusUI()
        }
        col.addView(focusBtn)
        focusStatus = Ui.text(this, t, "", 13f, t.muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, 0)
        }
        col.addView(focusStatus)

        plainRow(col, "During focus", "Picked apps stay closed")
        focusWeek = plainRow(col, "Sessions this week")
        return scroll(col)
    }

    private fun focusBlockRow(
        parent: LinearLayout, label: String, initial: Boolean, onChange: (Boolean) -> Unit
    ): Switch {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2f), dp(12f), dp(2f), 0)
        }
        row.addView(Ui.text(this, t, label, 13.5f, t.text).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val sw = Switch(this).apply {
            isChecked = initial
            Ui.styleSwitch(t, this)
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row.addView(sw)
        parent.addView(row)
        return sw
    }

    private fun updateFocusUI() {
        if (!::focusTime.isInitialized) return
        val now = System.currentTimeMillis()
        val end = Prefs.focusEndMs(this)
        val total = Prefs.focusTotalMs(this)
        val running = end > now
        val dur = Prefs.focusDuration(this)

        if (::focusBlockIgSw.isInitialized) {
            val v = Prefs.focusBlockIg(this)
            if (focusBlockIgSw.isChecked != v) focusBlockIgSw.isChecked = v
            val w = Prefs.focusBlockYt(this)
            if (focusBlockYtSw.isChecked != w) focusBlockYtSw.isChecked = w
        }

        for ((d, chip) in chipViews) {
            Ui.styleChip(this, t, chip, d == dur)
            chip.alpha = if (running) 0.4f else 1f
        }

        if (running && total > 0) {
            val remain = end - now
            focusTime.text = fmtClock(remain)
            focusRing.fraction = remain.toFloat() / total
            focusBtn.text = "End session"
            focusStatus.text = "Ends at ${SimpleDateFormat("h:mm a", Locale.US).format(Date(end))}"
        } else {
            focusTime.text = "%d:00".format(dur)
            focusRing.fraction = 1f
            focusBtn.text = "Start focus"
            focusStatus.text = when {
                focusCompleteMsg -> "Session complete — nice work."
                focusNote != null -> focusNote
                else -> ""
            }
        }
        val (n, mins) = Prefs.focusThisWeek(this)
        focusWeek.text = "$n · ${fmtMinutes(mins)}"
    }

    // ================= SHIELD =================

    private fun buildShield(): View {
        val col = tabColumn()
        col.addView(Ui.title(this, t, "Shield", 26f))
        col.addView(protectionCard(isHome = false))

        // --- Daily allowance ---
        val allowCard = Ui.card(this, t)
        allowCard.addView(Ui.text(this, t, "Daily allowance", 16f, t.text, bold = true))
        allowCard.addView(Ui.text(this, t,
            "Reels/Shorts that may play each day while protection is on — after that, blocking starts. " +
                "Counting is an estimate from what's on screen. Changes save instantly.",
            12f, t.muted).apply {
            setPadding(0, dp(2f), 0, dp(2f)); setLineSpacing(0f, 1.35f)
        })
        val (igNum, igState) = allowanceSection(allowCard, "Instagram Reels", true, allowChipsIg)
        allowIgNum = igNum; allowIgState = igState
        val (ytNum, ytState) = allowanceSection(allowCard, "YouTube Shorts", false, allowChipsYt)
        allowYtNum = ytNum; allowYtState = ytState
        col.addView(allowCard)

        // --- App time limits ---
        val appLimitCard = Ui.card(this, t)
        appLimitCard.addView(Ui.text(this, t, "App time limits", 16f, t.text, bold = true))
        appLimitCard.addView(Ui.text(this, t,
            "A daily budget for the whole app — feed, search, everything. When it's used up " +
                "and protection is on, the app closes until midnight. Time counts only while " +
                "Accessibility is on. Raising a limit is loosening, so the gate applies.",
            12f, t.muted).apply {
            setPadding(0, dp(2f), 0, dp(2f)); setLineSpacing(0f, 1.35f)
        })
        val (alIgNum, alIgState) = appLimitSection(appLimitCard, "Instagram", true, appLimitChipsIg)
        appLimitIgNum = alIgNum; appLimitIgState = alIgState
        val (alYtNum, alYtState) = appLimitSection(appLimitCard, "YouTube", false, appLimitChipsYt)
        appLimitYtNum = alYtNum; appLimitYtState = alYtState
        col.addView(appLimitCard)
        plainRow(col, "Block delay", "Instant")

        // --- Schedules (v2) ---
        val schedCard = Ui.card(this, t)
        schedCard.addView(Ui.text(this, t, "Schedules", 16f, t.text, bold = true))
        schedCard.addView(Ui.text(this, t,
            "Strict windows: while a schedule is active (and protection is on), " +
                "the daily allowance doesn't apply — every Reel and Short is stopped.",
            12f, t.muted).apply {
            setPadding(0, dp(2f), 0, dp(2f)); setLineSpacing(0f, 1.35f)
        })
        scheduleActiveLine = Ui.text(this, t, "", 12.5f, t.accent, bold = true).apply {
            setPadding(0, dp(4f), 0, 0)
        }
        schedCard.addView(scheduleActiveLine)
        scheduleList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        schedCard.addView(scheduleList)
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        presetRow.addView(Ui.chip(this, t, "+ Study 5–8 PM") {
            addSchedule(Prefs.Schedule("Study", 0b0111111, 17 * 60, 20 * 60, true))
        })
        presetRow.addView(Ui.chip(this, t, "+ Sleep 11 PM–7 AM") {
            addSchedule(Prefs.Schedule("Sleep", 0b1111111, 23 * 60, 7 * 60, true))
        })
        presetRow.addView(Ui.chip(this, t, "+ Custom") { showScheduleEditor(null) })
        schedCard.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(presetRow)
        })
        col.addView(schedCard)

        // --- Strict mode (v2) ---
        val strictCard = Ui.card(this, t)
        val strictRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val strictTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        strictTexts.addView(Ui.text(this, t, "Strict mode", 16f, t.text, bold = true))
        strictState = Ui.text(this, t, "", 12f, t.muted).apply {
            setPadding(0, dp(2f), 0, 0); setLineSpacing(0f, 1.35f)
        }
        strictTexts.addView(strictState)
        strictRow.addView(strictTexts)
        strictSwitch = Switch(this).apply {
            scaleX = 1.3f; scaleY = 1.3f
            Ui.styleSwitch(t, this)
            setOnCheckedChangeListener { _, on ->
                if (syncingSwitch) return@setOnCheckedChangeListener
                if (on) {
                    if (Prefs.pinIsSet(this@MainActivity)) {
                        Prefs.setStrictMode(this@MainActivity, true)
                        refreshStrict()
                    } else {
                        // Strict needs a PIN: set one first, gate flips it on.
                        syncingSwitch = true; isChecked = false; syncingSwitch = false
                        Prefs.setStrictPending(this@MainActivity, true)
                        LockGateActivity.launchSetPin(this@MainActivity)
                    }
                } else {
                    // Turning strict off is loosening — through the gate.
                    syncingSwitch = true; isChecked = true; syncingSwitch = false
                    LockGateActivity.launchStrictOff(this@MainActivity)
                }
            }
        }
        strictRow.addView(strictSwitch)
        strictCard.addView(strictRow)
        col.addView(strictCard)

        // --- Appearance / themes (v2) ---
        val themeCard = Ui.card(this, t)
        themeCard.addView(Ui.text(this, t, "Appearance", 16f, t.text, bold = true))
        themeNameLine = Ui.text(this, t, "", 12.5f, t.muted).apply {
            setPadding(0, dp(2f), 0, 0)
        }
        themeCard.addView(themeNameLine)
        themeCard.addView(Ui.primaryButton(this, t, "Choose theme") { openThemePicker() })
        col.addView(themeCard)

        // --- Settings lock ---
        val lockCard = Ui.card(this, t)
        lockCard.addView(Ui.text(this, t, "Settings lock", 16f, t.text, bold = true))
        lockState = Ui.text(this, t, "", 12.5f, t.muted).apply {
            setPadding(0, dp(2f), 0, 0); setLineSpacing(0f, 1.35f)
        }
        lockCard.addView(lockState)
        lockCard.addView(Ui.text(this, t,
            "This slows you down inside the app. It can't stop uninstalling the app " +
                "or turning off Accessibility in Android settings.",
            11.5f, t.faint).apply {
            setPadding(0, dp(4f), 0, dp(4f)); setLineSpacing(0f, 1.35f)
        })
        lockBtnPrimary = Ui.secondaryButton(this, t, "Set PIN & turn on lock") {
            if (Prefs.lockActive(this@MainActivity)) LockGateActivity.launchChangePin(this@MainActivity)
            else LockGateActivity.launchSetPin(this@MainActivity)
        }
        lockCard.addView(lockBtnPrimary)
        lockBtnSecondary = Ui.secondaryButton(this, t, "Turn off lock") {
            if (Prefs.lockActive(this@MainActivity)) LockGateActivity.launchLockOff(this@MainActivity)
        }
        lockCard.addView(lockBtnSecondary)
        col.addView(lockCard)

        // --- Realme survival checklist ---
        val checkCard = Ui.card(this, t)
        checkCard.addView(Ui.text(this, t, "Keep it alive on Realme", 16f, t.text, bold = true))
        checkCard.addView(Ui.text(this, t,
            "Realme kills background apps — these keep the blocker running.",
            12f, t.muted).apply { setPadding(0, dp(2f), 0, dp(6f)) })
        a11yIcon = icon(); a11yState = stateLine()
        checkCard.addView(checkRow(a11yIcon, "Accessibility", a11yState,
            Ui.smallButton(this, t, "Open") {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(72f), dp(42f)) }))
        battIcon = icon(); battState = stateLine()
        checkCard.addView(checkRow(battIcon, "Battery unrestricted", battState,
            Ui.smallButton(this, t, "Open") {
                try {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                } catch (e: ActivityNotFoundException) { openAppDetails() }
            }.apply { layoutParams = LinearLayout.LayoutParams(dp(72f), dp(42f)) }))
        autoIcon = icon()
        autoCheck = CheckBox(this).apply {
            isChecked = Prefs.autostartDone(this@MainActivity)
            buttonTintList = ColorStateList.valueOf(t.good)
            setOnCheckedChangeListener { _, done ->
                Prefs.setAutostartDone(this@MainActivity, done); refreshShield()
            }
        }
        checkCard.addView(checkRow(autoIcon, "Autostart ON",
            Ui.text(this, t,
                "Settings → Apps → Veto → allow Auto launch. Can't be checked automatically — tick when done.",
                12f, t.muted),
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                addView(Ui.smallButton(this@MainActivity, t, "Open") {
                    openAutostartSettings()
                }.apply { layoutParams = LinearLayout.LayoutParams(dp(72f), dp(42f)) })
                addView(autoCheck)
            }))
        recentsIcon = icon()
        recentsCheck = CheckBox(this).apply {
            isChecked = Prefs.recentsLockDone(this@MainActivity)
            buttonTintList = ColorStateList.valueOf(t.good)
            setOnCheckedChangeListener { _, done ->
                Prefs.setRecentsLockDone(this@MainActivity, done); refreshShield()
            }
        }
        checkCard.addView(checkRow(recentsIcon, "Locked in Recents",
            Ui.text(this, t,
                "Recents → Veto card → tap ⋮ / long-press → Lock. Tick when done.",
                12f, t.muted),
            recentsCheck))
        col.addView(checkCard)

        // --- Debug log + report ---
        val logCard = Ui.card(this, t)
        logCard.addView(Ui.text(this, t, "Debug log", 16f, t.text, bold = true))
        logCard.addView(Ui.text(this, t,
            "If blocking misses, screenshot this and send it back.", 12f, t.muted))
        logView = TextView(this).apply {
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(t.muted)
        }
        logCard.addView(ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(220f))
            addView(logView)
        })
        logCard.addView(Ui.secondaryButton(this, t, "Report missed reel") {
            val snap = Prefs.lastSnapshot(this@MainActivity)
            if (snap.isBlank()) {
                Toast.makeText(this@MainActivity,
                    "Open Instagram or YouTube first, then come back and report.",
                    Toast.LENGTH_LONG).show()
            } else {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "Veto missed-reel report")
                    putExtra(Intent.EXTRA_TEXT, snap)
                }
                startActivity(Intent.createChooser(send, "Send detection report"))
            }
        })
        logCard.addView(Ui.secondaryButton(this, t, "Clear log") {
            Prefs.clearLog(this@MainActivity); refreshLog()
        })
        col.addView(logCard)

        col.addView(Ui.secondaryButton(this, t, "Replay intro") {
            Prefs.setOnboarded(this@MainActivity, false)
            startActivity(Intent(this@MainActivity, MainActivity::class.java))
            finish()
        })

        col.addView(Ui.text(this, t, "v${versionName()} · no internet, no account", 11f, t.faint).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12f), 0, dp(8f))
        })
        return scroll(col)
    }

    private fun refreshShield() {
        syncProtection(shieldSwitch, shieldProtTitle, shieldProtSub)
        refreshAllowance()
        refreshAppLimits()
        refreshSchedules()
        refreshStrict()
        themeNameLine.text = "Current theme: ${t.name} — ${t.vibe}"
        refreshLockCard()
        val a11y = isServiceEnabled()
        setIcon(a11yIcon, a11y)
        a11yState.text = if (a11y) "Enabled" else "Not enabled — tap Open"
        a11yState.setTextColor(if (a11y) t.good else t.bad)

        val battOk = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .isIgnoringBatteryOptimizations(packageName)
        setIcon(battIcon, battOk)
        battState.text = if (battOk) "Unrestricted"
            else "Optimised — open the list, find Veto, choose Don't optimize"
        battState.setTextColor(if (battOk) t.good else t.bad)

        setIcon(autoIcon, Prefs.autostartDone(this))
        setIcon(recentsIcon, Prefs.recentsLockDone(this))
        refreshLog()
        checkWatchdog()
    }

    private fun refreshStrict() {
        if (!::strictSwitch.isInitialized) return
        syncingSwitch = true
        strictSwitch.isChecked = Prefs.strictMode(this)
        syncingSwitch = false
        strictState.text = if (Prefs.strictMode(this))
            "On — protection off, bigger allowances/limits, schedule edits and " +
                "strict off all take your PIN, a 60-second wait and a typed phrase."
        else
            "Off — loosening follows the settings lock only. Strict mode makes " +
                "the PIN gate apply to every loosening change, schedules included."
    }

    private fun refreshLog() {
        val log = Prefs.logText(this)
        logView.text = log.ifEmpty { "(empty — open Instagram / YouTube, then come back here)" }
    }

    // ================= SCHEDULES UI =================

    private fun fmtTime(mins: Int): String {
        val h24 = mins / 60; val m = mins % 60
        val suffix = if (h24 < 12) "AM" else "PM"
        val h = when { h24 == 0 -> 12; h24 > 12 -> h24 - 12; else -> h24 }
        return "%d:%02d %s".format(h, m, suffix)
    }

    private fun daysLabel(mask: Int): String {
        if (mask == 0b1111111) return "Every day"
        if (mask == 0b0011111) return "Mon–Fri"
        val names = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
        return names.filterIndexed { i, _ -> (mask shr i) and 1 == 1 }.joinToString(" ")
    }

    private fun refreshSchedules() {
        if (!::scheduleList.isInitialized) return
        val active = Prefs.activeSchedule(this)
        scheduleActiveLine.text = if (active != null)
            "● ${active.name} is active now — strict blocking until ${fmtTime(active.endMin)}."
        else ""
        scheduleActiveLine.visibility = if (active != null) View.VISIBLE else View.GONE

        scheduleList.removeAllViews()
        val list = Prefs.schedules(this)
        if (list.isEmpty()) {
            scheduleList.addView(Ui.text(this, t,
                "No schedules yet. Add Study or Sleep, or make your own.",
                12.5f, t.muted).apply { setPadding(0, dp(8f), 0, 0) })
            return
        }
        list.forEachIndexed { idx, s ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10f), 0, dp(2f))
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(Ui.text(this, t, s.name, 14.5f, t.text, bold = true))
            texts.addView(Ui.text(this, t,
                "${daysLabel(s.daysMask)} · ${fmtTime(s.startMin)} – ${fmtTime(s.endMin)}",
                12f, t.muted))
            texts.setOnClickListener { showScheduleEditor(idx) }
            row.addView(texts)
            val sw = Switch(this).apply {
                isChecked = s.enabled
                Ui.styleSwitch(t, this)
                setOnCheckedChangeListener { _, on ->
                    if (syncingSwitch) return@setOnCheckedChangeListener
                    val updated = Prefs.schedules(this@MainActivity).toMutableList()
                    if (idx >= updated.size) return@setOnCheckedChangeListener
                    updated[idx] = updated[idx].copy(enabled = on)
                    // Disabling is loosening; enabling is tightening.
                    applyScheduleChange(updated, loosening = !on)
                }
            }
            row.addView(sw)
            row.addView(Ui.text(this, t, "✕", 15f, t.faint).apply {
                setPadding(dp(12f), dp(6f), dp(2f), dp(6f))
                Ui.pressable(this)
                setOnClickListener {
                    val updated = Prefs.schedules(this@MainActivity).toMutableList()
                    if (idx < updated.size) {
                        updated.removeAt(idx)
                        applyScheduleChange(updated, loosening = true)
                    }
                }
            })
            scheduleList.addView(row)
        }
    }

    /** Adding/enabling applies instantly; loosening edits go through the
     *  gate when lock/strict is on (pending list stashed in Prefs). */
    private fun applyScheduleChange(updated: List<Prefs.Schedule>, loosening: Boolean) {
        if (loosening && Prefs.gateRequired(this)) {
            Prefs.setPendingSchedules(this, updated)
            LockGateActivity.launchSchedule(this)
            refreshSchedules() // repaint switches from prefs (unchanged until gate)
        } else {
            Prefs.saveSchedules(this, updated)
            refreshSchedules()
        }
    }

    private fun addSchedule(s: Prefs.Schedule) {
        val list = Prefs.schedules(this)
        if (list.any { it.name.equals(s.name, true) && it.startMin == s.startMin }) {
            Toast.makeText(this, "${s.name} schedule already exists.", Toast.LENGTH_SHORT).show()
            return
        }
        Prefs.saveSchedules(this, list + s)
        refreshSchedules()
    }

    /** Create (index null) or edit a schedule. Edits count as loosening
     *  when the gate is on; creating is tightening and instant. */
    private fun showScheduleEditor(index: Int?) {
        val existing = index?.let { Prefs.schedules(this).getOrNull(it) }
        var daysMask = existing?.daysMask ?: 0b0111111
        var startMin = existing?.startMin ?: 17 * 60
        var endMin = existing?.endMin ?: 20 * 60

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20f), dp(16f), dp(20f), dp(8f))
        }
        val nameInput = EditText(this).apply {
            hint = "Name (e.g. Study)"
            setText(existing?.name ?: "")
            setSingleLine(true)
            setTextColor(t.text); setHintTextColor(t.faint)
            background = Ui.fieldBg(this@MainActivity, t)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        col.addView(nameInput)

        val dayRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14f), 0, 0)
        }
        val dayNames = listOf("M", "T", "W", "T", "F", "S", "S")
        val dayChips = dayNames.mapIndexed { i, n ->
            Ui.chip(this, t, n) {
                daysMask = daysMask xor (1 shl i)
                refreshDayChips(dayRow, daysMask)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply { marginEnd = dp(4f) }
                setPadding(0, dp(8f), 0, dp(8f))
            }
        }
        dayChips.forEach { dayRow.addView(it) }
        col.addView(dayRow)
        refreshDayChips(dayRow, daysMask)

        lateinit var startBtn: Button
        lateinit var endBtn: Button
        startBtn = Ui.secondaryButton(this, t, "Starts ${fmtTime(startMin)}") {
            TimePickerDialog(this, { _, h, m ->
                startMin = h * 60 + m
                startBtn.text = "Starts ${fmtTime(startMin)}"
            }, startMin / 60, startMin % 60, false).show()
        }
        endBtn = Ui.secondaryButton(this, t, "Ends ${fmtTime(endMin)}") {
            TimePickerDialog(this, { _, h, m ->
                endMin = h * 60 + m
                endBtn.text = "Ends ${fmtTime(endMin)}"
            }, endMin / 60, endMin % 60, false).show()
        }
        col.addView(startBtn)
        col.addView(endBtn)
        col.addView(Ui.text(this, t,
            "Ends before it starts = runs past midnight (like Sleep).",
            11.5f, t.faint).apply { setPadding(0, dp(8f), 0, 0) })

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "New schedule" else "Edit schedule")
            .setView(col)
            .setPositiveButton("Save") { _, _ ->
                if (daysMask == 0) {
                    Toast.makeText(this, "Pick at least one day.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (startMin == endMin) {
                    Toast.makeText(this, "Start and end can't be the same.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val name = Prefs.sanitizeName(nameInput.text.toString())
                    .ifBlank { "Schedule" }
                val sched = Prefs.Schedule(name, daysMask, startMin, endMin,
                    existing?.enabled ?: true)
                val list = Prefs.schedules(this).toMutableList()
                if (index != null && index < list.size) {
                    list[index] = sched
                    applyScheduleChange(list, loosening = true)
                } else {
                    list.add(sched)
                    applyScheduleChange(list, loosening = false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun refreshDayChips(row: LinearLayout, mask: Int) {
        for (i in 0 until row.childCount) {
            val chip = row.getChildAt(i) as? TextView ?: continue
            Ui.styleChip(this, t, chip, (mask shr i) and 1 == 1)
        }
    }

    // ================= THEME PICKER =================

    private fun openThemePicker() {
        if (themePicker != null) return
        val root = window.decorView.findViewById<FrameLayout>(android.R.id.content)
            .getChildAt(0) as? FrameLayout ?: return
        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = BgDrawable(t)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT)
        }
        Ui.applySystemBarInsets(overlay)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20f), dp(14f), dp(12f), dp(6f))
        }
        head.addView(Ui.title(this, t, "Choose your Veto", 24f).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(Ui.text(this, t, "✕", 20f, t.muted, bold = true).apply {
            setPadding(dp(12f), dp(8f), dp(12f), dp(8f))
            Ui.pressable(this)
            setOnClickListener { closeThemePicker() }
        })
        overlay.addView(head)
        overlay.addView(Ui.text(this, t,
            "Eight faces, same guard. Tap one — it applies everywhere, instantly.",
            12.5f, t.muted).apply { setPadding(dp(20f), 0, dp(20f), dp(10f)) })

        val grid = GridLayout(this).apply {
            columnCount = 2
            setPadding(dp(14f), dp(4f), dp(14f), dp(20f))
        }
        val cellW = ((screenWDp() - 28f) / 2f)
        for (theme in Themes.ALL) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(6f), dp(6f), dp(6f), dp(10f))
                layoutParams = GridLayout.LayoutParams().apply {
                    width = dp(cellW)
                    height = GridLayout.LayoutParams.WRAP_CONTENT
                }
            }
            val selected = theme.id == t.id
            val preview = MiniHomeView(this, theme).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(cellW * 1.72f))
                if (selected) {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = Ui.dpF(this@MainActivity, cellW * 0.09f + 3f)
                        setStroke(dp(3f), t.accent)
                    }
                    setPadding(dp(3f), dp(3f), dp(3f), dp(3f))
                }
            }
            cell.addView(preview)
            cell.addView(Ui.text(this, t,
                (if (selected) "✓ " else "") + theme.name, 14f, t.text, bold = true).apply {
                setPadding(dp(2f), dp(8f), 0, 0)
            })
            cell.addView(Ui.text(this, t, theme.vibe, 11f, t.muted).apply {
                setPadding(dp(2f), dp(2f), dp(4f), 0)
                setLineSpacing(0f, 1.3f)
            })
            cell.isClickable = true
            Ui.pressable(cell)
            cell.setOnClickListener {
                if (theme.id != t.id) {
                    Prefs.setThemeId(this@MainActivity, theme.id)
                    recreate() // rebuilds every screen from the new tokens
                } else closeThemePicker()
            }
            grid.addView(cell)
        }
        overlay.addView(ScrollView(this).apply { addView(grid) })
        themePicker = overlay
        root.addView(overlay)
        overlay.springIn(18f)
    }

    private fun closeThemePicker() {
        val picker = themePicker ?: return
        (picker.parent as? FrameLayout)?.removeView(picker)
        themePicker = null
    }

    // ================= CIRCLE =================

    private fun buildCircle(): View {
        val col = tabColumn()
        col.addView(Ui.title(this, t, "Circle", 26f))
        col.addView(Ui.text(this, t,
            "A private board for you and your people — ranked by focus score and time won back. " +
                "No server, no account: you swap snapshot codes, and the board updates.",
            12.5f, t.muted).apply {
            setPadding(0, dp(6f), 0, 0); setLineSpacing(0f, 1.4f)
        })

        val youCard = Ui.card(this, t)
        youCard.addView(Ui.text(this, t, "Your code", 16f, t.text, bold = true))
        youCard.addView(Ui.text(this, t, "Display name", 12f, t.faint).apply {
            setPadding(0, dp(10f), 0, dp(4f))
        })
        val nameRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        circleNameInput = EditText(this).apply {
            setSingleLine(true)
            setTextColor(t.text); setHintTextColor(t.faint)
            hint = "Your name"
            textSize = 14f
            typeface = t.typeface()
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = Ui.fieldBg(this@MainActivity, t)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        nameRow.addView(circleNameInput)
        nameRow.addView(Ui.smallButton(this, t, "Save") {
            Prefs.setCircleName(this@MainActivity, circleNameInput.text.toString())
            refreshCircle()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(dp(76f), dp(44f))
                .apply { marginStart = dp(8f) }
        })
        youCard.addView(nameRow)
        youCard.addView(Ui.text(this, t, "My code — send this to your circle:", 12f, t.faint).apply {
            setPadding(0, dp(12f), 0, dp(4f))
        })
        circleCodeView = TextView(this).apply {
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(t.muted)
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = Ui.fieldBg(this@MainActivity, t)
        }
        youCard.addView(circleCodeView)
        val codeBtns = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10f), 0, 0)
        }
        codeBtns.addView(Ui.secondaryButton(this, t, "Copy my code") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText(
                "Veto code", Prefs.encodeMyCode(this@MainActivity)))
            circleAddStatus.text = "Your code is copied — send it to your circle."
            circleAddStatus.setTextColor(t.good)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        codeBtns.addView(Ui.secondaryButton(this, t, "Share code") {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, Prefs.encodeMyCode(this@MainActivity))
            }
            startActivity(Intent.createChooser(send, "Share your Veto code"))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply { marginStart = dp(8f) }
        })
        youCard.addView(codeBtns)
        col.addView(youCard)

        val addCard = Ui.card(this, t)
        addCard.addView(Ui.text(this, t, "Add a friend", 16f, t.text, bold = true))
        circleAddInput = EditText(this).apply {
            setTextColor(t.text); setHintTextColor(t.faint)
            hint = "Paste a friend's code (starts with RB1.)"
            textSize = 13f
            typeface = t.typeface()
            minLines = 2
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = Ui.fieldBg(this@MainActivity, t)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10f) }
        }
        addCard.addView(circleAddInput)
        addCard.addView(Ui.primaryButton(this, t, "Add to board") { addFriendFromInput() })
        circleAddStatus = Ui.text(this, t, "", 12f, t.muted).apply {
            setPadding(0, dp(6f), 0, 0)
        }
        addCard.addView(circleAddStatus)
        col.addView(addCard)

        col.addView(Ui.text(this, t, "This week's board", 16f, t.text, bold = true).apply {
            setPadding(dp(2f), dp(22f), 0, 0)
        })
        val boardCard = Ui.card(this, t)
        (boardCard.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10f)
        circleBoard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        boardCard.addView(circleBoard)
        col.addView(boardCard)
        circleEmpty = Ui.text(this, t,
            "Just you so far — share your code with your circle.", 12.5f, t.muted).apply {
            setPadding(dp(4f), dp(12f), 0, 0)
        }
        col.addView(circleEmpty)
        col.addView(Ui.text(this, t,
            "Codes are snapshots from the day they're made — swap fresh codes to update the board.",
            11.5f, t.faint).apply {
            setPadding(dp(4f), dp(6f), 0, 0); setLineSpacing(0f, 1.4f)
        })
        return scroll(col)
    }

    private fun refreshCircle() {
        if (!::circleBoard.isInitialized) return
        if (!circleNameInput.isFocused) {
            val n = Prefs.circleName(this)
            if (circleNameInput.text.toString() != n) circleNameInput.setText(n)
        }
        circleCodeView.text = Prefs.encodeMyCode(this)

        circleBoard.removeAllViews()
        val me = Prefs.myCircleMember(this)
        val members = Prefs.circleMembers(this)
        val rows = (members.map { it to false } + listOf(me to true))
            .sortedWith(compareByDescending<Pair<CircleMember, Boolean>> { it.first.score }
                .thenByDescending { it.first.savedMin })
        rows.forEachIndexed { i, (m, self) ->
            circleRow(i + 1, m, self)
            if (i < rows.lastIndex) circleBoard.addView(View(this).apply {
                setBackgroundColor(t.border)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, maxOf(1, dp(1f)))
            })
        }
        circleEmpty.visibility = if (members.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun circleRow(rank: Int, m: CircleMember, self: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(9f), 0, dp(9f))
        }
        val line1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line1.addView(Ui.text(this, t, "$rank", 14f, t.faint, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(dp(26f), LinearLayout.LayoutParams.WRAP_CONTENT)
        })
        line1.addView(Ui.text(this, t, if (self) "${m.name} (you)" else m.name, 14.5f,
            if (self) t.accent else t.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        line1.addView(Ui.text(this, t, "Score ${m.score}", 13.5f, t.text, bold = true))
        if (!self) {
            line1.addView(Ui.text(this, t, "✕", 14f, t.faint).apply {
                setPadding(dp(12f), 0, 0, 0)
                Ui.pressable(this)
                setOnClickListener { confirmRemoveMember(m.name) }
            })
        }
        row.addView(line1)
        val stale = m.genDate.isBefore(LocalDate.now().minusDays(7))
        val upd = "updated ${fmtDay(m.genDate)}" + if (stale) " · stale" else ""
        row.addView(Ui.text(this, t,
            "${fmtMinutes(m.savedMin)} saved · ${m.streak}d streak · ${m.stopped} stopped · " +
                "${m.watched} watched · $upd",
            11.5f, if (stale) t.bad else t.muted).apply {
            setPadding(dp(26f), dp(3f), 0, 0)
        })
        circleBoard.addView(row)
    }

    private fun addFriendFromInput() {
        val raw = circleAddInput.text.toString()
        if (raw.contains(Prefs.encodeMyCode(this))) {
            circleAddStatus.text = "That's your own code — send it to your circle instead."
            circleAddStatus.setTextColor(t.bad)
            return
        }
        val m = Prefs.decodeCode(raw)
        if (m == null) {
            circleAddStatus.text =
                "That doesn't look like a Veto code — it should start with RB1."
            circleAddStatus.setTextColor(t.bad)
            return
        }
        if (m.name.equals(Prefs.circleName(this), ignoreCase = true)) {
            circleAddStatus.text = "That's your own code — send it to your circle instead."
            circleAddStatus.setTextColor(t.bad)
            return
        }
        val evicted = Prefs.circleEvictionCandidate(this, m.name)
        if (evicted != null) {
            AlertDialog.Builder(this)
                .setTitle("Board is full")
                .setMessage("Adding ${m.name} will remove $evicted — your board keeps 30.")
                .setPositiveButton("Add anyway") { _, _ -> completeCircleAdd(m) }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        completeCircleAdd(m)
    }

    private fun completeCircleAdd(m: CircleMember) {
        Prefs.addCircleMember(this, m)
        circleAddInput.text.clear()
        circleAddStatus.text = "${m.name} is on the board."
        circleAddStatus.setTextColor(t.good)
        refreshCircle()
    }

    private fun confirmRemoveMember(name: String) {
        AlertDialog.Builder(this)
            .setTitle("Remove $name?")
            .setMessage("Their row leaves your board. You can add them again with a fresh code.")
            .setPositiveButton("Remove") { _, _ ->
                Prefs.removeCircleMember(this, name)
                refreshCircle()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun fmtDay(d: LocalDate): String =
        SimpleDateFormat("d MMM", Locale.US).format(
            Date.from(d.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant()))

    // ================= ONBOARDING =================

    private fun buildOnboarding() {
        inOnboarding = true
        obIndex = 0
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = BgDrawable(t)
        }
        Ui.applySystemBarInsets(root)
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(frame)

        val p1 = obPage()
        p1.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(RingView(this@MainActivity, t, t.accent).apply { fraction = 0.8f },
                LinearLayout.LayoutParams(dp(88f), dp(88f)))
        })
        p1.addView(Ui.title(this, t, "Veto" + t.wordmarkSuffix, 30f).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20f), 0, 0)
        })
        p1.addView(obBody("Reels and Shorts get stopped the moment they open. " +
            "Your DMs, Stories, feed and the rest of Instagram and YouTube stay exactly as they are."))
        p1.addView(obBody("New in 2.0: eight themes, strict-hour schedules, " +
            "a smarter detector, and strict mode. Shield tab has them all."))

        val p2 = obPage()
        p2.addView(obTitle("One switch does the work"))
        p2.addView(obBody("Android only lets an app see which screen is open through " +
            "Accessibility — that's the one permission Veto needs. " +
            "No internet, no account, nothing leaves this phone."))
        p2.addView(Ui.primaryButton(this, t, "Open Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        obA11yStatus = Ui.text(this, t, "", 13f, t.muted).apply {
            setPadding(0, dp(12f), 0, 0)
        }
        p2.addView(obA11yStatus)
        p2.addView(Ui.text(this, t,
            "If the Veto toggle there is greyed out: Settings → Apps → " +
                "Veto → ⋮ menu → Allow restricted settings, then come back and try again.",
            11.5f, t.faint).apply {
            setPadding(0, dp(10f), 0, 0); setLineSpacing(0f, 1.4f)
        })

        val p3 = obPage()
        p3.addView(obTitle("Keep it alive"))
        p3.addView(obBody("Realme phones kill background apps. Three quick things keep the " +
            "blocker running — the Shield tab has the full checklist with shortcuts:\n\n" +
            "•  Autostart ON\n•  Battery: Unrestricted\n•  Lock Veto in Recents"))
        p3.addView(obBody("You can finish them right after you start."))

        obPages = listOf(p1, p2, p3)
        obPages.forEach { frame.addView(it) }

        obDots = Ui.text(this, t, "", 13f, t.accent).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6f), 0, dp(10f))
        }
        root.addView(obDots)
        obNext = Ui.primaryButton(this, t, "Next") {
            if (obIndex < 2) showObPage(obIndex + 1) else {
                Prefs.setOnboarded(this@MainActivity, true)
                buildMainUI()
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = dp(20f); rightMargin = dp(20f); bottomMargin = dp(20f)
                topMargin = 0
            }
        }
        root.addView(obNext)
        setContentView(root)
        showObPage(0)
        refreshObA11y()
    }

    private fun obPage() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(28f), dp(40f), dp(28f), dp(16f))
        layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        visibility = View.GONE
    }

    private fun obTitle(s: String) = Ui.title(this, t, s, 23f)

    private fun obBody(s: String) = Ui.text(this, t, s, 14f, t.muted).apply {
        setPadding(0, dp(12f), 0, 0)
        setLineSpacing(0f, 1.5f)
    }

    private fun showObPage(i: Int) {
        obIndex = i
        obPages.forEachIndexed { idx, v ->
            v.visibility = if (idx == i) View.VISIBLE else View.GONE
            if (idx == i) v.springIn()
        }
        obDots.text = (0..2).joinToString("   ") { if (it == obIndex) "●" else "○" }
        obNext.text = if (obIndex == 2) "Start" else "Next"
        if (obIndex == 1) refreshObA11y()
    }

    private fun refreshObA11y() {
        if (!::obA11yStatus.isInitialized) return
        val on = isServiceEnabled()
        obA11yStatus.text = if (on) "✓ Accessibility is on — you're set."
            else "Accessibility is not on yet."
        obA11yStatus.setTextColor(if (on) t.good else t.muted)
    }

    // ================= shared pieces =================

    private fun protectionCard(isHome: Boolean): LinearLayout {
        val card = Ui.card(this, t)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val title = Ui.text(this, t, "", 17f, t.text, bold = true)
        val sub = Ui.text(this, t, "", 12.5f, t.muted)
        texts.addView(title); texts.addView(sub)
        row.addView(texts)
        val sw = Switch(this).apply {
            scaleX = 1.3f; scaleY = 1.3f
            Ui.styleSwitch(t, this)
            setOnCheckedChangeListener { _, on ->
                if (!syncingSwitch) {
                    if (!on && Prefs.gateRequired(this@MainActivity)) {
                        syncingSwitch = true
                        isChecked = true
                        syncingSwitch = false
                        LockGateActivity.launchTurnOff(this@MainActivity)
                    } else {
                        Prefs.setEnabled(this@MainActivity, on)
                        refreshCurrent()
                        if (currentTab != TAB_SHIELD) refreshShieldSwitchOnly()
                        if (currentTab != TAB_HOME && ::homeSwitch.isInitialized)
                            syncProtection(homeSwitch, homeProtTitle, homeProtSub)
                        checkWatchdog()
                    }
                }
            }
        }
        row.addView(sw)
        card.addView(row)
        if (isHome) { homeSwitch = sw; homeProtTitle = title; homeProtSub = sub }
        else { shieldSwitch = sw; shieldProtTitle = title; shieldProtSub = sub }
        return card
    }

    private fun syncProtection(sw: Switch, title: TextView, sub: TextView) {
        val on = Prefs.isEnabled(this)
        val a11y = isServiceEnabled()
        syncingSwitch = true
        sw.isChecked = on
        syncingSwitch = false
        val schedule = if (on) Prefs.activeSchedule(this) else null
        when {
            !a11y -> {
                title.text = "Setup needed"
                title.setTextColor(t.bad)
                sub.text = "Accessibility is OFF — blocking can't work. Fix it in the Shield tab checklist."
                sub.setTextColor(t.bad)
            }
            on && schedule != null -> {
                title.text = "Protection on · ${schedule.name}"
                title.setTextColor(t.text)
                sub.text = "Strict window until ${fmtTime(schedule.endMin)} — allowance paused"
                sub.setTextColor(t.accent)
            }
            on -> {
                title.text = "Protection on"
                title.setTextColor(t.text)
                sub.text = "Blocking Reels & Shorts viewers"
                sub.setTextColor(t.muted)
            }
            else -> {
                title.text = "Protection OFF"
                title.setTextColor(t.bad)
                sub.text = "Reels & Shorts are NOT being blocked."
                sub.setTextColor(t.bad)
            }
        }
    }

    private fun refreshShieldSwitchOnly() {
        if (::shieldSwitch.isInitialized)
            syncProtection(shieldSwitch, shieldProtTitle, shieldProtSub)
    }

    private fun isServiceEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        return am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            .any { it.resolveInfo.serviceInfo.packageName == packageName }
    }

    private fun openAppDetails() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")))
    }

    private fun openAutostartSettings() {
        val candidates = listOf(
            ComponentName("com.coloros.safecenter",
                "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oppo.safe",
                "com.oppo.safe.permission.startup.StartupAppListActivity")
        )
        for (cn in candidates) {
            try {
                startActivity(Intent().setComponent(cn)); return
            } catch (e: Exception) { /* try next */ }
        }
        openAppDetails()
    }

    private fun versionName(): String = try {
        @Suppress("DEPRECATION")
        packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }

    // --- small view helpers ---

    private fun tabColumn() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16f), dp(16f), dp(16f), dp(20f))
    }

    private fun scroll(col: LinearLayout) = ScrollView(this).apply {
        isFillViewport = true
        addView(col)
        visibility = View.GONE
    }

    private fun legendLine(parent: LinearLayout, color: Int): TextView {
        val v = Ui.text(this, t, "", 13f, color, bold = true).apply {
            setPadding(0, dp(5f), 0, dp(5f))
        }
        parent.addView(v)
        return v
    }

    private fun appRow(parent: LinearLayout, name: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2f), dp(11f), dp(2f), 0)
        }
        row.addView(Ui.text(this, t, name, 14f, t.text).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val v = Ui.text(this, t, "", 13f, t.muted)
        row.addView(v)
        parent.addView(row)
        return v
    }

    private fun totalsRow(parent: LinearLayout, name: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7f), 0, dp(7f))
        }
        row.addView(Ui.text(this, t, name, 14f, t.text).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val v = Ui.text(this, t, "", 14f, t.text, bold = true)
        row.addView(v)
        parent.addView(row)
        return v
    }

    private fun plainRow(parent: LinearLayout, name: String, value: String = ""): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(2f), dp(12f), dp(2f), 0)
        }
        row.addView(Ui.text(this, t, name, 13.5f, t.text).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val v = Ui.text(this, t, value, 12.5f, t.muted)
        row.addView(v)
        parent.addView(row)
        return v
    }

    // --- allowance controls ---

    private fun allowanceSection(
        parent: LinearLayout, name: String, ig: Boolean, chips: HashMap<Int, TextView>
    ): Pair<TextView, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        row.addView(Ui.text(this, t, name, 14.5f, t.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val num = Ui.text(this, t, "0", 17f, t.text, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(40f), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        row.addView(Ui.smallButton(this, t, "−") {
            applyAllowance(ig, Prefs.allowance(this@MainActivity, ig) - 1)
        })
        row.addView(num)
        row.addView(Ui.smallButton(this, t, "+") {
            applyAllowance(ig, Prefs.allowance(this@MainActivity, ig) + 1)
        })
        parent.addView(row)

        val state = Ui.text(this, t, "", 12f, t.muted).apply { setPadding(0, dp(4f), 0, 0) }
        parent.addView(state)

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(2f))
        }
        for (v in listOf(0, 5, 10, 20, 50)) {
            val chip = Ui.chip(this, t, v.toString()) { applyAllowance(ig, v) }
            chips[v] = chip
            chipRow.addView(chip)
        }
        parent.addView(chipRow)
        return num to state
    }

    private fun applyAllowance(ig: Boolean, target: Int) {
        if (target > Prefs.allowance(this, ig) && Prefs.gateRequired(this)) {
            LockGateActivity.launchAllowance(this, ig, target)
        } else {
            Prefs.setAllowance(this, ig, target)
            refreshAllowance()
        }
    }

    private fun refreshAllowance() {
        if (!::allowIgNum.isInitialized) return
        allowIgNum.text = Prefs.allowance(this, true).toString()
        allowYtNum.text = Prefs.allowance(this, false).toString()
        allowIgState.text = allowanceState(true)
        allowYtState.text = allowanceState(false)
        styleChips(allowChipsIg, Prefs.allowance(this, true))
        styleChips(allowChipsYt, Prefs.allowance(this, false))
    }

    private fun allowanceState(ig: Boolean): String {
        val watched = Prefs.watchedToday(this, ig)
        val n = Prefs.allowance(this, ig)
        val schedule = Prefs.activeSchedule(this)
        return when {
            !Prefs.isEnabled(this) ->
                "Counting only (protection off) — watched today: $watched"
            schedule != null ->
                "Watched today: $watched · ${schedule.name} strict window — allowance paused"
            n > 0 -> "Watched today: $watched of $n"
            else -> "Watched today: $watched · allowance 0 — every one is stopped"
        }
    }

    // --- app-limit controls ---

    private fun appLimitSection(
        parent: LinearLayout, name: String, ig: Boolean, chips: HashMap<Int, TextView>
    ): Pair<TextView, TextView> {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10f), 0, 0)
        }
        row.addView(Ui.text(this, t, name, 14.5f, t.text, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val num = Ui.text(this, t, "0", 17f, t.text, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(64f), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        row.addView(Ui.smallButton(this, t, "−") {
            applyAppLimit(ig, Prefs.appLimitMin(this@MainActivity, ig) - 15)
        })
        row.addView(num)
        row.addView(Ui.smallButton(this, t, "+") {
            applyAppLimit(ig, Prefs.appLimitMin(this@MainActivity, ig) + 15)
        })
        parent.addView(row)

        val state = Ui.text(this, t, "", 12f, t.muted).apply { setPadding(0, dp(4f), 0, 0) }
        parent.addView(state)

        val chipRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8f), 0, dp(2f))
        }
        for (v in listOf(0, 30, 60, 120)) {
            val chip = Ui.chip(this, t, if (v == 0) "Off" else v.toString()) {
                applyAppLimit(ig, v)
            }
            chips[v] = chip
            chipRow.addView(chip)
        }
        parent.addView(chipRow)
        return num to state
    }

    private fun applyAppLimit(ig: Boolean, target: Int) {
        val clamped = target.coerceIn(0, 1440)
        if (clamped > Prefs.appLimitMin(this, ig) && Prefs.gateRequired(this)) {
            LockGateActivity.launchAppLimit(this, ig, clamped)
        } else {
            Prefs.setAppLimitMin(this, ig, clamped)
            refreshAppLimits()
        }
    }

    private fun refreshAppLimits() {
        if (!::appLimitIgNum.isInitialized) return
        appLimitIgNum.text = "${Prefs.appLimitMin(this, true)} min"
        appLimitYtNum.text = "${Prefs.appLimitMin(this, false)} min"
        appLimitIgState.text = appLimitState(true)
        appLimitYtState.text = appLimitState(false)
        styleChips(appLimitChipsIg, Prefs.appLimitMin(this, true))
        styleChips(appLimitChipsYt, Prefs.appLimitMin(this, false))
    }

    private fun appLimitState(ig: Boolean): String {
        val usedMin = (Prefs.usageTodayMs(this, ig) / 60_000L).toInt()
        val n = Prefs.appLimitMin(this, ig)
        return when {
            !Prefs.isEnabled(this) ->
                "Used today: $usedMin min · protection off — limits not enforced"
            n > 0 -> "Used today: $usedMin of $n min"
            else -> "Used today: $usedMin min · no limit set"
        }
    }

    private fun refreshLockCard() {
        if (!::lockState.isInitialized) return
        if (Prefs.lockActive(this)) {
            lockState.text = "On — turning protection off, raising an allowance or an app " +
                "time limit, editing schedules, changing the PIN or turning this lock " +
                "off takes your PIN, a 60-second wait, and a typed phrase. " +
                "Tightening is always instant."
            lockBtnPrimary.text = "Change PIN"
            lockBtnSecondary.text = "Turn off lock"
            lockBtnSecondary.visibility = View.VISIBLE
        } else {
            lockState.text = "Off — every setting changes instantly right now" +
                if (Prefs.strictMode(this)) " (except what strict mode gates)." else "."
            lockBtnPrimary.text = "Set PIN & turn on lock"
            lockBtnSecondary.visibility = View.GONE
        }
    }

    private fun styleChips(chips: HashMap<Int, TextView>, selected: Int) {
        for ((v, chip) in chips) Ui.styleChip(this, t, chip, v == selected)
    }

    private fun icon() = TextView(this).apply {
        textSize = 20f
        typeface = t.typeface(bold = true)
        gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(dp(30f), LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun setIcon(view: TextView, done: Boolean) {
        view.text = if (done) "✓" else "○"
        view.setTextColor(if (done) t.good else t.bad)
    }

    private fun stateLine() = Ui.text(this, t, "", 12f, t.muted)

    private fun checkRow(icon: TextView, label: String, sub: TextView, control: View): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        row.addView(icon)
        val mid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(6f), 0, dp(8f), 0)
        }
        mid.addView(Ui.text(this, t, label, 15f, t.text, bold = true))
        mid.addView(sub)
        row.addView(mid)
        row.addView(control)
        return row
    }

    private fun dateLine(): String =
        SimpleDateFormat("EEEE d MMM", Locale.US).format(Date())

    private fun isToday(ms: Long): Boolean {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return fmt.format(Date(ms)) == fmt.format(Date())
    }

    private fun fmtMinutes(mins: Int): String =
        if (mins < 60) "$mins min" else "${mins / 60} h ${mins % 60} min"

    private fun fmtClock(ms: Long): String {
        val secs = (ms + 999) / 1000
        return "%d:%02d".format(secs / 60, secs % 60)
    }

    companion object {
        private const val TAB_HOME = 0
        private const val TAB_STATS = 1
        private const val TAB_FOCUS = 2
        private const val TAB_SHIELD = 3
        private const val TAB_CIRCLE = 4
    }
}
