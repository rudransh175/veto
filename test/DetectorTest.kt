package app.reelblocker.step1

/**
 * JVM unit tests for Detector scoring (synthetic snapshots).
 * Run: kotlinc Detector.kt DetectorTest.kt -include-runtime -d test.jar && java -jar test.jar
 */
fun main() {
    var passed = 0; var failed = 0
    fun check(name: String, snap: Detector.Snapshot, expectBlock: Boolean) {
        val v = Detector.evaluate(snap)
        val ok = v.block == expectBlock
        if (ok) passed++ else failed++
        println("${if (ok) "PASS" else "FAIL"}  $name -> ${v.describe()} (expected block=$expectBlock)")
    }

    val IG = "com.instagram.android"
    val YT = "com.google.android.youtube"

    // 1. IG viewer, strong ID -> block (even with feed/DM noise around)
    check("IG viewer strong ID", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/clips_viewer_view_pager", "$IG:id/feed_timeline",
            "$IG:id/direct_thread", "$IG:id/clips_tab"),
        texts = setOf("Reels", "Friends"),
        fullscreenVideo = true, actionRail = true, bottomBar = false
    ), true)

    // 2. IG home feed with clips_tab -> NO block
    check("IG home feed", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/clips_tab", "$IG:id/feed_timeline", "$IG:id/story_tray"),
        texts = setOf("Instagram", "Home", "Search"),
        homeSelected = true, fullscreenVideo = false, actionRail = false, bottomBar = true
    ), false)

    // 3. YT home Shorts shelf -> NO block
    check("YT home Shorts shelf", Detector.Snapshot(
        pkg = YT,
        ids = setOf("$YT:id/reel_recycler", "$YT:id/shorts_video_cell", "$YT:id/home_recycler"),
        texts = setOf("Shorts", "Home"),
        homeSelected = true, fullscreenVideo = false, actionRail = false, bottomBar = true
    ), false)

    // 4. YT Shorts viewer -> block
    check("YT Shorts viewer", Detector.Snapshot(
        pkg = YT,
        ids = setOf("$YT:id/reel_watch_fragment_root"),
        descs = setOf("Shorts player"),
        fullscreenVideo = true, actionRail = true, bottomBar = true
    ), true)

    // 5. IG DM thread -> NO block
    check("IG DM thread", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/direct_thread", "$IG:id/clips_tab"),
        texts = setOf("Messages"),
        fullscreenVideo = false, actionRail = false, bottomBar = true
    ), false)

    // 6. Geometry-only viewer (all IDs renamed by an app update) -> block
    check("Geometry-only viewer (no known IDs)", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/some_new_viewer_thing"),
        texts = setOf("some.creator"),
        fullscreenVideo = true, actionRail = true, bottomBar = false
    ), true)

    // 7. Feed + partial geometry (big feed video, tab bar present) -> NO block
    check("Feed + geometry ambiguous", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/feed_timeline", "$IG:id/clips_tab"),
        texts = setOf("Instagram"),
        homeSelected = true, fullscreenVideo = true, actionRail = true, bottomBar = true
    ), false)

    // 8. IG Stories viewer -> NO block (fullscreen but stories-safe + reply bar)
    check("IG Stories viewer", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/reel_viewer_fragment", "$IG:id/story_reply_bar"),
        fullscreenVideo = true, actionRail = false, bottomBar = true
    ), false)

    // 9. YT Shorts via label+geometry only (strong ID renamed) -> block
    check("YT Shorts label+geometry", Detector.Snapshot(
        pkg = YT,
        ids = setOf("$YT:id/renamed_player"),
        descs = setOf("Shorts player"),
        fullscreenVideo = true, actionRail = true, bottomBar = true
    ), true)

    // 10. IG viewer via header+geometry (strong ID renamed) -> block
    check("IG viewer header+geometry", Detector.Snapshot(
        pkg = IG,
        ids = setOf("$IG:id/renamed_pager"),
        texts = setOf("Reels", "Friends"),
        fullscreenVideo = true, actionRail = true, bottomBar = false
    ), true)

    // 11. Weak ID alone -> NO block
    check("Weak ID alone", Detector.Snapshot(
        pkg = YT,
        ids = setOf("$YT:id/reel_progress_bar"),
        bottomBar = true
    ), false)

    // 12. Signature: handle-anchored, changes with author
    val sig1 = Detector.videoSignature(setOf("creator.one", "wait for it..."), emptySet())
    val sig2 = Detector.videoSignature(setOf("creator.two", "wait for it..."), emptySet())
    val sig1b = Detector.videoSignature(setOf("creator.one", "wait for it..."), emptySet())
    val sigOk = sig1 != null && sig1 != sig2 && sig1 == sig1b
    if (sigOk) passed++ else failed++
    println("${if (sigOk) "PASS" else "FAIL"}  video signature handle-anchored (sig1=$sig1 sig2=$sig2)")

    println("\n$passed passed, $failed failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
