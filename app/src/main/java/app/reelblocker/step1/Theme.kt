package app.reelblocker.step1

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable

/**
 * Theme engine (v2): every screen renders from one token set, so all 8
 * mockup directions ship as selectable themes. Tokens cover more than
 * colour — shape, border weight, shadow style, typeface, ring style and
 * background treatment all vary, which is what keeps Noir Gold from
 * being "Opal but yellow".
 *
 * Fonts are framework families only (sans/serif/mono): the mockups used
 * Inter/Fraunces/Nunito/Space Grotesk, which we can't bundle without
 * growing the APK; serif display + weight/letter-spacing carry the same
 * intent. shortcut: Clay's rounded Nunito falls back to bold sans.
 */
enum class ShadowStyle { NONE, SOFT, HARD, CLAY, GLASS }
enum class FontKind { SANS, SERIF, MONO }

class VTheme(
    val id: String,
    val name: String,
    val vibe: String,
    val dark: Boolean,
    val bgStops: IntArray,                 // vertical gradient, top→bottom
    val blobs: List<Triple<Float, Float, Int>> = emptyList(), // cx,cy fractions + colour (radial glows)
    val gridLines: Int = 0,                // cyber HUD grid colour, 0 = none
    val surface: Int,
    val surfaceAlt: Int,
    val border: Int,
    val borderWidthDp: Float = 1f,
    val text: Int,
    val muted: Int,
    val faint: Int,
    val accent: Int,
    val accent2: Int,
    val onAccent: Int,
    val good: Int,
    val bad: Int,
    val radiusDp: Float,
    val shadow: ShadowStyle,
    val shadowColor: Int = 0xFF000000.toInt(),
    val font: FontKind = FontKind.SANS,
    val displayFont: FontKind = FontKind.SANS,
    val uppercase: Boolean = false,
    val letterSpacing: Float = 0f,
    val ringColors: IntArray,
    val ringTrack: Int,
    val ringWidthDp: Float = 13f,
    val ringRoundCap: Boolean = true,
    val tabBarBg: Int,
    val tabActive: Int,
    val tabActiveBg: Int = 0,              // pill behind active tab, 0 = none
    val chipBg: Int,
    val fieldBg: Int,
    val wordmarkSuffix: String = "",
    val statSurfaces: IntArray? = null     // per-stat card colours (E/H)
) {
    fun typeface(bold: Boolean = false, display: Boolean = false): Typeface {
        val base = when (if (display) displayFont else font) {
            FontKind.SANS -> Typeface.DEFAULT
            FontKind.SERIF -> Typeface.SERIF
            FontKind.MONO -> Typeface.MONOSPACE
        }
        return if (bold) Typeface.create(base, Typeface.BOLD) else base
    }
}

object Themes {
    private fun c(hex: String) = Color.parseColor(hex)
    private fun ca(alpha: Int, hex: String) =
        (alpha shl 24) or (Color.parseColor(hex) and 0x00FFFFFF)

    val OPAL = VTheme(
        id = "opal", name = "Opal Calm", dark = true,
        vibe = "True black, glass cards, one pink-violet accent.",
        bgStops = intArrayOf(c("#0A0A0C"), c("#000000")),
        blobs = listOf(Triple(0.5f, -0.05f, ca(0x38, "#FA114F"))),
        surface = ca(0x17, "#FFFFFF"), surfaceAlt = ca(0x0F, "#FFFFFF"),
        border = ca(0x24, "#FFFFFF"), text = c("#FFFFFF"),
        muted = c("#BCBBC0"), faint = c("#8E8E93"),
        accent = c("#FA114F"), accent2 = c("#A06BFF"), onAccent = c("#FFFFFF"),
        good = c("#30D158"), bad = c("#FF453A"),
        radiusDp = 20f, shadow = ShadowStyle.GLASS,
        ringColors = intArrayOf(c("#FA114F"), c("#A06BFF"), c("#04C7DD")),
        ringTrack = c("#26262A"),
        tabBarBg = ca(0xE6, "#0A0A0C"), tabActive = c("#FA5C8A"),
        chipBg = c("#1C1C1E"), fieldBg = c("#1C1C1E")
    )

    val AURORA = VTheme(
        id = "aurora", name = "Aurora Glass", dark = true,
        vibe = "Gradient-mesh backdrop, frosted glass floating over it.",
        bgStops = intArrayOf(c("#141433"), c("#0A0A1C")),
        blobs = listOf(
            Triple(0.05f, 0.02f, ca(0x8C, "#2EE6C8")),
            Triple(0.98f, 0.20f, ca(0x80, "#FF5CA8")),
            Triple(0.5f, 0.78f, ca(0x8C, "#7C5CFF")),
            Triple(0.88f, 1.02f, ca(0x66, "#04C7DD"))
        ),
        surface = ca(0x24, "#FFFFFF"), surfaceAlt = ca(0x1A, "#FFFFFF"),
        border = ca(0x47, "#FFFFFF"), text = c("#FFFFFF"),
        muted = ca(0xD9, "#FFFFFF"), faint = ca(0xA6, "#FFFFFF"),
        accent = c("#7C5CFF"), accent2 = c("#FF5CA8"), onAccent = c("#FFFFFF"),
        good = c("#2EE6C8"), bad = c("#FF6B81"),
        radiusDp = 22f, shadow = ShadowStyle.GLASS,
        ringColors = intArrayOf(c("#2EE6C8"), c("#7C5CFF"), c("#FF5CA8")),
        ringTrack = ca(0x33, "#FFFFFF"),
        tabBarBg = ca(0x2E, "#FFFFFF"), tabActive = c("#FFFFFF"),
        chipBg = ca(0x2E, "#FFFFFF"), fieldBg = ca(0x24, "#FFFFFF")
    )

    val NOIR = VTheme(
        id = "noir", name = "Noir Gold", dark = true,
        vibe = "Warm black, gold hairlines, serif numerals. A watch, not an app.",
        bgStops = intArrayOf(c("#14100B"), c("#0C0A08")),
        blobs = listOf(Triple(0.5f, -0.04f, ca(0x30, "#C9A45C"))),
        surface = ca(0x12, "#C9A45C"), surfaceAlt = ca(0x0A, "#C9A45C"),
        border = ca(0x66, "#C9A45C"), text = c("#F2EAD9"),
        muted = c("#CBB98F"), faint = c("#9A8558"),
        accent = c("#C9A45C"), accent2 = c("#E8CF8F"), onAccent = c("#171208"),
        good = c("#B7C98A"), bad = c("#D97B5F"),
        radiusDp = 4f, shadow = ShadowStyle.NONE,
        font = FontKind.SANS, displayFont = FontKind.SERIF,
        uppercase = true, letterSpacing = 0.14f,
        ringColors = intArrayOf(c("#E8CF8F"), c("#C9A45C"), c("#9A7A38")),
        ringTrack = ca(0x33, "#C9A45C"), ringWidthDp = 3f, ringRoundCap = false,
        tabBarBg = c("#0C0A08"), tabActive = c("#E8CF8F"),
        chipBg = ca(0x1A, "#C9A45C"), fieldBg = ca(0x14, "#C9A45C")
    )

    val EDITORIAL = VTheme(
        id = "editorial", name = "Editorial Light", dark = false,
        vibe = "Warm paper, magazine type, ink rules, one red accent.",
        bgStops = intArrayOf(c("#F7F2E7"), c("#F4EFE4")),
        surface = c("#FFFDF6"), surfaceAlt = c("#EFE8D8"),
        border = c("#16140F"), borderWidthDp = 1.5f, text = c("#16140F"),
        muted = c("#55503F"), faint = c("#8A8271"),
        accent = c("#D92B1F"), accent2 = c("#16140F"), onAccent = c("#FFFFFF"),
        good = c("#2E7D32"), bad = c("#D92B1F"),
        radiusDp = 6f, shadow = ShadowStyle.HARD, shadowColor = c("#16140F"),
        font = FontKind.SANS, displayFont = FontKind.SERIF,
        uppercase = true, letterSpacing = 0.12f,
        ringColors = intArrayOf(c("#D92B1F"), c("#16140F"), c("#B49B62")),
        ringTrack = c("#DDD3BD"),
        tabBarBg = c("#F4EFE4"), tabActive = c("#D92B1F"),
        chipBg = c("#EFE8D8"), fieldBg = c("#FFFDF6"),
        wordmarkSuffix = "."
    )

    val BRUTAL = VTheme(
        id = "brutal", name = "Neo-Brutalist", dark = false,
        vibe = "Bold borders, hard shadows, loud colour blocks.",
        bgStops = intArrayOf(c("#FFF3D6"), c("#FFF3D6")),
        surface = c("#FFFFFF"), surfaceAlt = c("#FFF3D6"),
        border = c("#111111"), borderWidthDp = 2.5f, text = c("#111111"),
        muted = c("#3D3D3D"), faint = c("#6E6E6E"),
        accent = c("#6C3BFF"), accent2 = c("#FFD21F"), onAccent = c("#FFFFFF"),
        good = c("#1E9E4A"), bad = c("#E02424"),
        radiusDp = 14f, shadow = ShadowStyle.HARD, shadowColor = c("#111111"),
        uppercase = true, letterSpacing = 0.04f,
        ringColors = intArrayOf(c("#6C3BFF"), c("#FF5CA8"), c("#00A8CC")),
        ringTrack = c("#111111"), ringWidthDp = 15f,
        tabBarBg = c("#FFF3D6"), tabActive = c("#111111"),
        tabActiveBg = c("#FFD21F"),
        chipBg = c("#FFFFFF"), fieldBg = c("#FFFFFF"),
        wordmarkSuffix = "!",
        statSurfaces = intArrayOf(c("#FFFFFF"), c("#FFD9EC"), c("#C9ECFF"))
    )

    val CLAY = VTheme(
        id = "clay", name = "Clay Soft", dark = false,
        vibe = "Pastel claymorphism — pillowy cards, gentle, not preachy.",
        bgStops = intArrayOf(c("#FFE9DC"), c("#DCF3FF")),
        blobs = listOf(
            Triple(0.15f, 0.1f, ca(0x59, "#FFB59E")),
            Triple(0.9f, 0.55f, ca(0x4D, "#C4B5FD")),
            Triple(0.3f, 0.95f, ca(0x40, "#8FE3FF"))
        ),
        surface = ca(0xE8, "#FFFFFF"), surfaceAlt = ca(0xCC, "#FFFFFF"),
        border = ca(0x00, "#FFFFFF"), borderWidthDp = 0f, text = c("#4A3F55"),
        muted = c("#7A6E88"), faint = c("#A79BB4"),
        accent = c("#FF7A59"), accent2 = c("#8A6BFF"), onAccent = c("#FFFFFF"),
        good = c("#2BB673"), bad = c("#E5534B"),
        radiusDp = 26f, shadow = ShadowStyle.CLAY,
        ringColors = intArrayOf(c("#FF7A59"), c("#8A6BFF"), c("#2BB3C0")),
        ringTrack = ca(0xBF, "#FFFFFF"), ringWidthDp = 16f,
        tabBarBg = ca(0xEB, "#FFFFFF"), tabActive = c("#FFFFFF"),
        tabActiveBg = c("#FF7A59"),
        chipBg = ca(0xE8, "#FFFFFF"), fieldBg = ca(0xE8, "#FFFFFF")
    )

    val CYBER = VTheme(
        id = "cyber", name = "Cyber Neon", dark = true,
        vibe = "Dark HUD terminal: grid lines, mono type, neon glow.",
        bgStops = intArrayOf(c("#070B16"), c("#05070D")),
        blobs = listOf(Triple(0.5f, -0.02f, ca(0x30, "#FF2BD6"))),
        gridLines = ca(0x14, "#00F0FF"),
        surface = ca(0x14, "#00F0FF"), surfaceAlt = ca(0x0D, "#00F0FF"),
        border = ca(0x70, "#00F0FF"), text = c("#D8F6FF"),
        muted = c("#9BE8F5"), faint = c("#6FB7C9"),
        accent = c("#00F0FF"), accent2 = c("#FF2BD6"), onAccent = c("#03151A"),
        good = c("#2BFF88"), bad = c("#FF3860"),
        radiusDp = 6f, shadow = ShadowStyle.NONE,
        font = FontKind.MONO, displayFont = FontKind.MONO,
        uppercase = true, letterSpacing = 0.1f,
        ringColors = intArrayOf(c("#00F0FF"), c("#FF2BD6"), c("#2BFF88")),
        ringTrack = ca(0x2E, "#00F0FF"), ringWidthDp = 10f,
        tabBarBg = ca(0xE6, "#050A12"), tabActive = c("#00F0FF"),
        chipBg = ca(0x1F, "#00F0FF"), fieldBg = ca(0x14, "#00F0FF")
    )

    val MATERIAL = VTheme(
        id = "material", name = "Material Expressive", dark = true,
        vibe = "Tonal colour containers, giant radii, pill actions.",
        bgStops = intArrayOf(c("#17141D"), c("#141218")),
        surface = c("#2B2930"), surfaceAlt = c("#211F26"),
        border = ca(0x00, "#FFFFFF"), borderWidthDp = 0f, text = c("#E6E0E9"),
        muted = c("#CAC4D0"), faint = c("#938F99"),
        accent = c("#D0BCFF"), accent2 = c("#A8C7FA"), onAccent = c("#381E72"),
        good = c("#B9F0D4"), bad = c("#F2B8B5"),
        radiusDp = 28f, shadow = ShadowStyle.NONE,
        ringColors = intArrayOf(c("#A8C7FA"), c("#D3B8FD"), c("#B9F0D4")),
        ringTrack = c("#2B2930"), ringWidthDp = 16f,
        tabBarBg = c("#211F26"), tabActive = c("#E8DEF8"),
        tabActiveBg = c("#4A4458"),
        chipBg = c("#2B2930"), fieldBg = c("#2B2930"),
        statSurfaces = intArrayOf(c("#3A2F14"), c("#173A3D"), c("#3D2436"))
    )

    val ALL = listOf(OPAL, AURORA, NOIR, EDITORIAL, BRUTAL, CLAY, CYBER, MATERIAL)

    fun byId(id: String): VTheme = ALL.firstOrNull { it.id == id } ?: OPAL
    fun current(ctx: Context): VTheme = byId(Prefs.themeId(ctx))
}

/** Full-screen background: vertical gradient + radial glows + optional HUD grid. */
class BgDrawable(private val t: VTheme) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat(); val h = b.height().toFloat()
        if (w <= 0 || h <= 0) return
        paint.shader = LinearGradient(0f, 0f, 0f, h, t.bgStops, null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
        for ((cx, cy, col) in t.blobs) {
            val r = maxOf(w, h) * 0.62f
            paint.shader = RadialGradient(w * cx, h * cy, r,
                intArrayOf(col, col and 0x00FFFFFF), null, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, paint)
            paint.shader = null
        }
        if (t.gridLines != 0) {
            paint.color = t.gridLines
            paint.strokeWidth = 1f
            val step = w / 14f
            var x = step
            while (x < w) { canvas.drawLine(x, 0f, x, h, paint); x += step }
            var y = step
            while (y < h) { canvas.drawLine(0f, y, w, y, paint); y += step }
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.OPAQUE
}

/**
 * Card surface per theme shadow style. HARD draws an offset solid block
 * behind the card (brutalist/editorial); CLAY draws soft drop + inner
 * top light; GLASS draws translucent fill + hairline + top highlight;
 * SOFT/NONE are plain fill + optional border. The view's padding must
 * leave room for the hard offset (callers add it via Ui.card).
 */
class CardDrawable(
    private val t: VTheme,
    private val fill: Int = t.surface,
    private val radiusDp: Float = t.radiusDp,
    private val density: Float
) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private fun dp(v: Float) = v * density

    override fun draw(canvas: Canvas) {
        val b = bounds
        val r = dp(radiusDp)
        val hard = if (t.shadow == ShadowStyle.HARD) dp(4f) else 0f
        val rect = RectF(b.left.toFloat(), b.top.toFloat(),
            b.right - hard, b.bottom - hard)

        when (t.shadow) {
            ShadowStyle.HARD -> {
                paint.style = Paint.Style.FILL
                paint.color = t.shadowColor
                canvas.drawRoundRect(RectF(rect.left + hard, rect.top + hard,
                    rect.right + hard, rect.bottom + hard), r, r, paint)
            }
            ShadowStyle.CLAY, ShadowStyle.SOFT -> {
                paint.style = Paint.Style.FILL
                paint.color = 0x2E000000.toInt()
                canvas.drawRoundRect(RectF(rect.left, rect.top + dp(6f),
                    rect.right, rect.bottom + dp(6f)), r, r, paint)
            }
            else -> {}
        }

        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawRoundRect(rect, r, r, paint)

        if (t.shadow == ShadowStyle.GLASS || t.shadow == ShadowStyle.CLAY) {
            // Inner top light, clipped to the card shape.
            val path = Path().apply { addRoundRect(rect, r, r, Path.Direction.CW) }
            canvas.save(); canvas.clipPath(path)
            paint.color = if (t.shadow == ShadowStyle.GLASS) 0x2EFFFFFF.toInt() else 0xB3FFFFFF.toInt()
            val inset = dp(12f)
            canvas.drawRect(rect.left + inset, rect.top + dp(1f),
                rect.right - inset, rect.top + dp(2.5f), paint)
            if (t.shadow == ShadowStyle.CLAY) {
                paint.color = 0x26B49BD8.toInt()
                canvas.drawRect(rect.left + inset, rect.bottom - dp(3f),
                    rect.right - inset, rect.bottom - dp(1f), paint)
            }
            canvas.restore()
        }

        if (t.borderWidthDp > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(t.borderWidthDp)
            paint.color = t.border
            val half = paint.strokeWidth / 2f
            canvas.drawRoundRect(RectF(rect.left + half, rect.top + half,
                rect.right - half, rect.bottom - half), r, r, paint)
        }
    }
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
}
