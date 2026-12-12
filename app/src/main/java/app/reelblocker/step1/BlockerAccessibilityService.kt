package app.reelblocker.step1

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Detection v2 service. The guessing itself lives in [Detector] (scored
 * multi-signal, JVM-tested); this class is the Android adapter:
 *
 *  - Fast path first: targeted findAccessibilityNodeInfosByViewId checks
 *    for the strong viewer IDs + window class, before any tree walk.
 *  - BFS collect (capped, visible nodes) only when the fast path is
 *    inconclusive, early-exiting the moment a strong ID appears on a
 *    screen we're going to block anyway.
 *  - Geometry is digested during the walk: near-fullscreen video node,
 *    right-edge action rail, bottom bar — the signals that survive
 *    Instagram/YouTube renaming their view IDs.
 *  - Content-changed floods are debounced per package (120 ms, trailing
 *    re-check) and identical snapshots inside 1 s are skipped, so a
 *    scrolling feed no longer costs a full tree walk per event.
 *  - Near misses (score 30–49) are logged with their top signals, and
 *    the latest snapshot is kept in Prefs for Shield's
 *    "Report missed reel".
 *
 * Preserved from v1 exactly: whole-app time limits + focus app blocking
 * run before viewer logic on the package alone; counting semantics
 * (entry/next/scroll, allowance interplay, session reset on
 * enforcement); usage settling in ≤60 s chunks; block cooldown.
 *
 * v2 schedules: inside an active schedule window (protection on) the
 * allowance is ignored — strict blocking — and the block screen shows
 * its schedule mode.
 */
class BlockerAccessibilityService : AccessibilityService() {

    private var lastBlockMs = 0L
    private val lastLogMs = HashMap<String, Long>()
    private val lastNearMissMs = HashMap<String, Long>()
    private var lastSnapshotStoreMs = 0L

    private class WatchState {
        var inViewer = false
        var countedSig: Int? = null
        var lastCountMs = 0L
    }
    private val watchStates = HashMap<String, WatchState>()

    // v4.1 usage/focus state (in-memory only, as v1)
    private var fgPkg: String? = null
    private var fgSinceMs = 0L
    private val lastAppLimitEnforceMs = HashMap<String, Long>()
    private val lastFocusEnforceMs = HashMap<String, Long>()

    // v2 debounce + snapshot cache
    private val handler = Handler(Looper.getMainLooper())
    private val lastProcessMs = HashMap<String, Long>()
    private val pendingRecheck = HashMap<String, Runnable>()
    private val lastSnapHash = HashMap<String, Int>()
    private val lastSnapHashMs = HashMap<String, Long>()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg != IG && pkg != YT) return
        val now = System.currentTimeMillis()
        val ig = pkg == IG

        // ---- v4.1 mechanisms (unchanged from v1) ----
        settleUsage(pkg, now)
        if (Prefs.focusActive(this) &&
            (if (ig) Prefs.focusBlockIg(this) else Prefs.focusBlockYt(this)) &&
            now - (lastFocusEnforceMs[pkg] ?: 0L) >= ENFORCE_THROTTLE_MS
        ) {
            enforceFocusBlock(pkg, now)
            return
        }
        val appLimitMin = Prefs.appLimitMin(this, ig)
        if (Prefs.isEnabled(this) && appLimitMin > 0 &&
            Prefs.usageTodayMs(this, ig) >= appLimitMin * 60_000L &&
            now - (lastAppLimitEnforceMs[pkg] ?: 0L) >= ENFORCE_THROTTLE_MS
        ) {
            enforceAppLimit(pkg, appLimitMin, now)
            return
        }

        // ---- v2 debounce: content-changed floods coalesce ----
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            now - (lastProcessMs[pkg] ?: 0L) < DEBOUNCE_MS
        ) {
            pendingRecheck.remove(pkg)?.let { handler.removeCallbacks(it) }
            val r = Runnable {
                pendingRecheck.remove(pkg)
                evaluateViewer(pkg, AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED, "")
            }
            pendingRecheck[pkg] = r
            handler.postDelayed(r, DEBOUNCE_MS + 10)
            return
        }
        pendingRecheck.remove(pkg)?.let { handler.removeCallbacks(it) }
        evaluateViewer(pkg, event.eventType, event.className?.toString() ?: "")
    }

    /** Viewer detection + counting + blocking for one package. */
    private fun evaluateViewer(pkg: String, eventType: Int, eventClass: String) {
        val now = System.currentTimeMillis()
        lastProcessMs[pkg] = now
        val ig = pkg == IG
        val pack = Detector.packFor(pkg) ?: return
        val root = findRoot(pkg) ?: return

        // ---- fast path: strong-ID lookup without walking the tree ----
        var snap: Detector.Snapshot? = null
        for (sub in pack.strongIds) {
            val found = try {
                root.findAccessibilityNodeInfosByViewId("$pkg:id/$sub")
            } catch (e: Exception) { null }
            if (!found.isNullOrEmpty() && found.any { it.isVisibleToUser }) {
                snap = Detector.Snapshot(
                    pkg = pkg,
                    ids = setOf("$pkg:id/$sub"),
                    classes = setOf(eventClass, root.className?.toString() ?: "")
                )
                break
            }
        }
        // Full collect when inconclusive, or when we need the signature
        // for counting (allowance/bypass/off modes let videos play).
        val enabled = Prefs.isEnabled(this)
        val schedule = if (enabled) Prefs.activeSchedule(this) else null
        val bypassed = now < Prefs.bypassUntil(this, pkg)
        val allowance = when {
            !enabled -> 0
            schedule != null -> 0          // strict window: allowance ignored
            else -> Prefs.allowance(this, ig)
        }
        val willCount = !enabled || bypassed ||
            (allowance > 0 && Prefs.watchedToday(this, ig) < allowance)
        if (snap == null || willCount) {
            val collected = collect(root, pkg, eventClass, earlyExitStrong = !willCount)
            // Identical screen re-reported inside 1 s: nothing new to
            // decide or count (scroll events exempt — they are the
            // counting fallback when no signature is visible).
            val hash = collected.ids.hashCode() * 31 + collected.texts.hashCode()
            if (eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                lastSnapHash[pkg] == hash && now - (lastSnapHashMs[pkg] ?: 0L) < 1000
            ) return
            lastSnapHash[pkg] = hash
            lastSnapHashMs[pkg] = now
            snap = collected
        }

        val verdict = Detector.evaluate(snap)
        storeSnapshot(pkg, snap, verdict, now)
        val st = watchStates.getOrPut(pkg) { WatchState() }
        for ((p, s) in watchStates) if (p != pkg) { s.inViewer = false; s.countedSig = null }

        var action = "none"
        if (!verdict.block) {
            st.inViewer = false
            st.countedSig = null
            if (verdict.score >= Detector.NEAR_MISS_FLOOR &&
                now - (lastNearMissMs[pkg] ?: 0L) >= NEAR_MISS_THROTTLE_MS
            ) {
                lastNearMissMs[pkg] = now
                logLine(pkg, "near-miss ${verdict.describe()}")
            }
        } else {
            val sig = Detector.videoSignature(snap.texts, snap.descs)
            val entered = !st.inViewer
            st.inViewer = true
            var isNewVideo = false
            var countKind = ""
            when {
                entered -> { isNewVideo = true; countKind = "entry" }
                sig != null && st.countedSig != null && sig != st.countedSig &&
                    now - st.lastCountMs >= SIG_MIN_INTERVAL_MS ->
                    { isNewVideo = true; countKind = "next" }
                sig == null && eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED &&
                    now - st.lastCountMs >= SCROLL_COUNT_THROTTLE_MS ->
                    { isNewVideo = true; countKind = "scroll" }
            }
            if (sig != null && (isNewVideo || st.countedSig == null)) st.countedSig = sig

            var doBlock = false
            when {
                !enabled || bypassed -> {
                    if (isNewVideo) {
                        val n = Prefs.recordWatched(this, ig)
                        st.lastCountMs = now
                        logLine(pkg, "action=count kind=$countKind watched_today=$n")
                        action = "count"
                    } else if (bypassed) action = "skip-bypass"
                }
                allowance > 0 -> {
                    if (isNewVideo) {
                        if (Prefs.watchedToday(this, ig) >= allowance) doBlock = true
                        else {
                            val n = Prefs.recordWatched(this, ig)
                            st.lastCountMs = now
                            logLine(pkg, "action=count kind=$countKind watched_today=$n")
                            action = "count"
                        }
                    }
                }
                else -> doBlock = true
            }

            if (doBlock) {
                if (now - lastBlockMs >= COOLDOWN_MS) {
                    lastBlockMs = now
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    val todayCount = Prefs.recordBlock(this, ig)
                    action = "BACK"
                    st.inViewer = false
                    st.countedSig = null
                    try {
                        startActivity(Intent(this, BlockActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                            putExtra(BlockActivity.EXTRA_COUNT, todayCount)
                            putExtra(BlockActivity.EXTRA_PKG, pkg)
                            putExtra(BlockActivity.EXTRA_LIMIT, allowance)
                            if (schedule != null) {
                                putExtra(BlockActivity.EXTRA_MODE, BlockActivity.MODE_SCHEDULE)
                                putExtra(BlockActivity.EXTRA_SCHEDULE, schedule.name)
                            }
                        })
                    } catch (e: Exception) { /* bounce already happened */ }
                } else {
                    action = "skip-cooldown"
                    st.inViewer = false
                }
            }
        }
        logEvent(pkg, snap, verdict, action, now)
    }

    // ================= tree walk + geometry =================

    private fun findRoot(pkg: String): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { return it }
        val wins = windows ?: return null
        return wins.firstOrNull { it.root?.packageName?.toString() == pkg }?.root
            ?: wins.singleOrNull()?.root
    }

    /** BFS over visible nodes, capped; digests geometry on the way.
     *  Early-exits on a strong ID when [earlyExitStrong] (we're going to
     *  block, so the rest of the tree can't change the outcome). */
    private fun collect(
        root: AccessibilityNodeInfo, pkg: String, eventClass: String,
        earlyExitStrong: Boolean
    ): Detector.Snapshot {
        val pack = Detector.packFor(pkg)
        val ids = HashSet<String>(); val texts = HashSet<String>(); val descs = HashSet<String>()
        var homeSelected = false
        val dm = resources.displayMetrics
        val screenW = dm.widthPixels.toFloat()
        val screenH = dm.heightPixels.toFloat()
        var fullscreenVideo = false
        var bottomBar = false
        val railBuckets = HashSet<Int>()
        val rect = Rect()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (!queue.isEmpty() && visited < MAX_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node.isVisibleToUser) {
                node.viewIdResourceName?.let { id ->
                    ids.add(id)
                    if (earlyExitStrong && pack != null &&
                        pack.strongIds.any { id.contains(it) }
                    ) {
                        return Detector.Snapshot(pkg, ids, texts, descs,
                            setOf(eventClass, root.className?.toString() ?: ""),
                            homeSelected, fullscreenVideo, railBuckets.size >= 3, bottomBar)
                    }
                }
                node.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { texts.add(it.take(50)) }
                node.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                    ?.let { descs.add(it.take(50)) }
                if (node.isSelected && (node.text?.toString()?.trim() == "Home" ||
                        node.contentDescription?.toString()?.contains("Home") == true))
                    homeSelected = true
                node.getBoundsInScreen(rect)
                val w = rect.width().toFloat(); val h = rect.height().toFloat()
                if (w >= screenW * 0.85f && h >= screenH * 0.78f) fullscreenVideo = true
                // Tab bars are ~7-9% of screen height; a thin progress
                // bar at the very bottom must not count as one.
                if (rect.top > screenH * 0.88f && w > screenW * 0.7f &&
                    h in (screenH * 0.035f)..(screenH * 0.12f))
                    bottomBar = true
                val cx = rect.centerX().toFloat(); val cy = rect.centerY().toFloat()
                if (cx > screenW * 0.80f && w < screenW * 0.22f &&
                    h in 1f..(screenH * 0.18f) && cy in (screenH * 0.15f)..(screenH * 0.92f)
                ) railBuckets.add((cy / (screenH * 0.08f)).toInt())
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
        return Detector.Snapshot(
            pkg, ids, texts, descs,
            setOf(eventClass, root.className?.toString() ?: ""),
            homeSelected, fullscreenVideo, railBuckets.size >= 3, bottomBar
        )
    }

    // ================= v4.1 mechanisms (v1 semantics) =================

    private fun settleUsage(pkg: String, now: Long) {
        val prev = fgPkg
        if (prev != null && fgSinceMs > 0L) {
            val chunk = (now - fgSinceMs).coerceIn(0L, USAGE_CHUNK_CAP_MS)
            if (chunk > 0L) Prefs.addUsageMs(this, prev == IG, chunk)
        }
        fgPkg = pkg
        fgSinceMs = now
    }

    private fun enforceAppLimit(pkg: String, limitMin: Int, now: Long) {
        lastAppLimitEnforceMs[pkg] = now
        watchStates[pkg]?.let { it.inViewer = false; it.countedSig = null }
        performGlobalAction(GLOBAL_ACTION_HOME)
        logLine(pkg, "rule=- action=applimit limit_min=$limitMin")
        try {
            startActivity(Intent(this, BlockActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(BlockActivity.EXTRA_PKG, pkg)
                putExtra(BlockActivity.EXTRA_MODE, BlockActivity.MODE_APPLIMIT)
                putExtra(BlockActivity.EXTRA_LIMIT_MIN, limitMin)
            })
        } catch (e: Exception) { /* Home bounce already happened */ }
    }

    private fun enforceFocusBlock(pkg: String, now: Long) {
        lastFocusEnforceMs[pkg] = now
        watchStates[pkg]?.let { it.inViewer = false; it.countedSig = null }
        performGlobalAction(GLOBAL_ACTION_HOME)
        logLine(pkg, "rule=- action=focusblock")
        val remainMs = Prefs.focusEndMs(this) - now
        try {
            startActivity(Intent(this, BlockActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(BlockActivity.EXTRA_PKG, pkg)
                putExtra(BlockActivity.EXTRA_MODE, BlockActivity.MODE_FOCUS)
                putExtra(BlockActivity.EXTRA_REMAIN_MS, remainMs)
            })
        } catch (e: Exception) { /* Home bounce already happened */ }
    }

    // ================= logging / report snapshot =================

    private fun logLine(pkg: String, msg: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        Prefs.addLog(this, "$time ${if (pkg == IG) "IG" else "YT"} $msg")
    }

    private fun logEvent(pkg: String, s: Detector.Snapshot,
                         v: Detector.Verdict, action: String, now: Long) {
        if (action != "BACK") {
            if (now - (lastLogMs[pkg] ?: 0L) < LOG_THROTTLE_MS) return
            if (v.score < Detector.NEAR_MISS_FLOOR && action == "none") return
        }
        lastLogMs[pkg] = now
        logLine(pkg, "${v.describe()} action=$action")
    }

    /** Keep the latest screen summary for "Report missed reel" (2 s throttle). */
    private fun storeSnapshot(pkg: String, s: Detector.Snapshot,
                              v: Detector.Verdict, now: Long) {
        if (now - lastSnapshotStoreMs < 2000) return
        lastSnapshotStoreMs = now
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))
        val text = buildString {
            append("Veto detection report\n")
            append("time: $time\napp: $pkg\n")
            append("verdict: ${v.describe()}\n")
            append("geometry: fullscreen=${s.fullscreenVideo} rail=${s.actionRail} " +
                "bottomBar=${s.bottomBar} homeSelected=${s.homeSelected}\n")
            append("classes: ${s.classes.joinToString(", ")}\n")
            append("ids (${s.ids.size}): ${s.ids.sorted().take(40).joinToString(", ")}\n")
            append("texts: ${(s.texts + s.descs).take(12).joinToString(" / ")}")
        }
        Prefs.setLastSnapshot(this, text)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val IG = "com.instagram.android"
        private const val YT = "com.google.android.youtube"
        private const val MAX_NODES = 800
        private const val COOLDOWN_MS = 800L
        private const val LOG_THROTTLE_MS = 2000L
        private const val NEAR_MISS_THROTTLE_MS = 5000L
        private const val DEBOUNCE_MS = 120L
        private const val SIG_MIN_INTERVAL_MS = 1200L
        private const val SCROLL_COUNT_THROTTLE_MS = 2500L
        private const val USAGE_CHUNK_CAP_MS = 60_000L
        private const val ENFORCE_THROTTLE_MS = 5_000L
    }
}
