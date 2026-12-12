package app.reelblocker.step1

/**
 * Detection v2 — scored multi-signal evaluation (pure Kotlin, no Android
 * imports, so the scoring is unit-tested on the JVM with synthetic
 * snapshots; see test/DetectorTest.kt).
 *
 * v1 was binary rules over hardcoded view-ID lists: if Instagram renamed
 * one ID in an update, detection silently died. v2 keeps every v1 signal
 * but scores them, and adds GEOMETRY — what the screen looks like (a
 * near-fullscreen vertical video, a right-edge action rail, no bottom
 * tab bar), which survives ID renames because the apps can't change it
 * without redesigning the viewer.
 *
 * Score math guarantees the v1 invariants:
 *  - A strong viewer ID (+100) ALWAYS blocks: total negative weight is
 *    clamped to -49, so strong >= 51 > threshold 50 no matter what else
 *    is on screen (feed veto / DM safe can never override it).
 *  - Weak IDs (clips_tab, reel_recycler…) are +5 — noted, never enough.
 *  - Geometry alone (25+20+15=60) blocks a viewer with zero known IDs.
 *  - Feed + geometry (60-30=30) does not block; DM thread does not.
 *
 * Adding an app later (TikTok/Snap/FB) = one more SignalPack entry.
 */
object Detector {

    const val THRESHOLD = 50
    const val NEAR_MISS_FLOOR = 30

    /** Everything the service could observe about one screen. Bounds are
     *  pre-digested into geometry booleans by the service's tree walk. */
    data class Snapshot(
        val pkg: String,
        val ids: Set<String> = emptySet(),       // full resource names
        val texts: Set<String> = emptySet(),
        val descs: Set<String> = emptySet(),
        val classes: Set<String> = emptySet(),   // window/root/event class names
        val homeSelected: Boolean = false,
        val fullscreenVideo: Boolean = false,    // a node >=85% w and >=78% h
        val actionRail: Boolean = false,         // >=3 small nodes stacked on right edge
        val bottomBar: Boolean = false           // wide bar in the bottom strip
    )

    data class Verdict(
        val score: Int,
        val block: Boolean,
        val strong: Boolean,
        val signals: List<Pair<String, Int>>     // (name, weight) that fired
    ) {
        fun describe(): String =
            "score=$score ${if (block) "BLOCK" else "pass"} [" +
                signals.joinToString(", ") { "${it.first}:${if (it.second >= 0) "+" else ""}${it.second}" } + "]"
    }

    /** Per-app signal lists. Substrings matched against full resource names. */
    class SignalPack(
        val pkg: String,
        val strongIds: List<String>,
        val weakIds: List<String>,
        val feedIds: List<String>,
        val safeIds: List<String>          // DM/thread screens
    )

    val IG_PACK = SignalPack(
        pkg = "com.instagram.android",
        strongIds = listOf(
            "clips_viewer_view_pager", "clip_viewer_view_pager", "clips_viewer_media_container",
            "clips_swipe_refresh_container", "clips_video_container", "reels_viewer_root"
        ),
        weakIds = listOf("clips_tab"),
        feedIds = listOf("feed_timeline", "main_feed", "stories_tray", "story_tray"),
        safeIds = listOf("thread_view", "direct_thread", "direct_inbox", "inbox_thread", "thread_fragment")
    )

    val YT_PACK = SignalPack(
        pkg = "com.google.android.youtube",
        strongIds = listOf("reel_watch_fragment_root", "shorts_player", "reel_player_page_container"),
        weakIds = listOf("reel_recycler", "shorts_video_cell", "reel_progress_bar"),
        feedIds = listOf("home_recycler", "app_home"),
        safeIds = emptyList()
    )

    fun packFor(pkg: String): SignalPack? = when (pkg) {
        IG_PACK.pkg -> IG_PACK
        YT_PACK.pkg -> YT_PACK
        else -> null
    }

    private fun matchAny(ids: Set<String>, subs: List<String>): String? {
        for (id in ids) for (sub in subs) if (id.contains(sub)) return sub
        return null
    }

    fun evaluate(s: Snapshot): Verdict {
        val pack = packFor(s.pkg) ?: return Verdict(0, false, false, emptyList())
        val ig = s.pkg == IG_PACK.pkg
        val fired = ArrayList<Pair<String, Int>>()
        var score = 0
        fun add(name: String, w: Int) { fired.add(name to w); score += w }

        // --- identity signals (v1 lists, now weighted) ---
        val strong = matchAny(s.ids, pack.strongIds)
        if (strong != null) add("id-strong:$strong", 100)
        matchAny(s.ids, pack.weakIds)?.let { add("id-weak:$it", 5) }

        // --- header / label / class fallbacks (v1) ---
        if (ig) {
            if (s.texts.contains("Reels") && s.texts.contains("Friends"))
                add("header:reels-friends", 35)
            if (s.classes.any { it.contains("clips", true) }) add("class:clips", 20)
        } else {
            if (s.descs.any { it.contains("Shorts player", true) } ||
                s.texts.any { it.contains("Shorts player", true) })
                add("label:shorts-player", 45)
            if (s.classes.any { it.contains("reel", true) }) add("class:reel", 20)
        }

        // --- geometry (v2): what a viewer looks like, IDs or not ---
        if (s.fullscreenVideo) add("geo:fullscreen-video", 25)
        if (s.actionRail) add("geo:action-rail", 20)
        if (!s.bottomBar) add("geo:no-bottom-bar", 15)

        // --- negative signals (v1 veto/safes, now weighted) ---
        var negative = 0
        fun sub(name: String, w: Int) { fired.add(name to -w); negative += w }
        matchAny(s.ids, pack.feedIds)?.let { sub("feed:$it", 30) }
        if (ig && (s.texts.contains("Instagram") || s.descs.contains("Instagram")))
            sub("feed:ig-wordmark", 30)
        if (!ig && (s.texts.contains("Shorts") || s.descs.contains("Shorts")) && s.homeSelected)
            sub("feed:shorts-shelf", 35)
        matchAny(s.ids, pack.safeIds)?.let { sub("safe-dm:$it", 40) }
        if (ig && s.ids.any { it.contains("reel_viewer_") || it.contains("story_") })
            sub("safe:stories", 30)
        if (s.homeSelected) sub("home-tab", 10)
        if (s.bottomBar) sub("bottom-bar", 10)

        // Clamp negatives at -49: a strong ID (+100) therefore always
        // clears the threshold — the v1 "veto never overrides strong"
        // invariant, expressed as score math.
        score -= minOf(negative, 49)
        return Verdict(score, score >= THRESHOLD, strong != null, fired)
    }

    // ================= watched-counting signature (v2) =================
    // v1 hashed all visible text — noisy (like counts, captions with
    // timers). v2 anchors on the author handle when one is visible: a
    // short token that looks like a username. Same handle + same caption
    // head = same video; swipe changes at least one of them.

    private val TIMER = Regex("""\d{1,2}:\d{2}(:\d{2})?""")
    private val HANDLE = Regex("""@?[A-Za-z0-9][A-Za-z0-9._]{2,29}""")
    private val CHROME = setOf(
        "Reels", "Friends", "Home", "Search", "Create", "Profile", "You",
        "Shorts", "Subscriptions", "Library", "Explore", "Notifications",
        "Messages", "Follow", "Following", "Like", "Comment", "Share", "Save"
    )

    /** Stable per-video signature, or null when nothing usable is visible
     *  (counting then falls back to scroll events, as in v1). */
    fun videoSignature(texts: Set<String>, descs: Set<String>): Int? {
        val all = texts + descs
        val handle = all.filter { t ->
            t !in CHROME && HANDLE.matches(t) &&
                (t.startsWith("@") || t.contains('.') || t.contains('_') ||
                    t.any { it.isDigit() })
        }.minOrNull()
        val caption = all.filter { t ->
            t.length >= 12 && t !in CHROME && !TIMER.matches(t)
        }.maxByOrNull { it.length }?.take(40)
        if (handle == null && caption == null) {
            // v1 fallback: hash of all non-chrome text.
            val cands = all.filter { t ->
                t.length >= 3 && t !in CHROME && !TIMER.matches(t) &&
                    !t.all { it.isDigit() || it in ",.KM " }
            }.sorted()
            return if (cands.isEmpty()) null else cands.hashCode()
        }
        return listOf(handle ?: "", caption ?: "").hashCode()
    }
}
