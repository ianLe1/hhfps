package com.hhfps.client.screen

import com.hhfps.HhfpsConstants
import com.hhfps.client.ClientState
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphics
import net.minecraft.client.resources.DefaultPlayerSkin
import org.slf4j.LoggerFactory
import kotlin.math.abs

/** Shared CS2/COD-style drawing helpers for the HHFPS screens. */
object UiKit {
    private val LOGGER = LoggerFactory.getLogger("hhfps/ui")
    private val BG = HhfpsConstants.id("textures/gui/menu_bg.png")
    private var bgMode = 0 // 0 unknown, 1 texture, 2 procedural

    val ORANGE = 0xFFFF7A1A.toInt()
    val ORANGE_SOFT = 0xFFFFB066.toInt()
    val WHITE = 0xFFFFFFFF.toInt()
    val DIM = 0xFFC2C9D2.toInt()
    val FAINT = 0xB4AEB6C2.toInt()
    val DARK = 0xFF0A0D12.toInt()
    val PANEL = 0xEE0C1016.toInt()
    val TEXT_DARK = 0xFF101010.toInt()

    fun background(g: GuiGraphics, width: Int, height: Int) {
        if (Minecraft.getInstance().level != null) {
            liveWorldScrim(g, width, height)
            return
        }
        MenuFrames.currentFrame()?.let { (id, size) ->
            g.blit(id, 0, 0, width, height, 0f, 0f, size.first, size.second, size.first, size.second)
            return
        }
        if (bgMode == 0) {
            val present = runCatching {
                Minecraft.getInstance().resourceManager.getResource(BG).isPresent
            }.getOrDefault(false)
            bgMode = if (present) 1 else 2
            LOGGER.info("menu background mode: {}", if (bgMode == 1) "texture" else "procedural")
        }
        if (bgMode == 1) {
            g.blit(BG, 0, 0, width, height, 0f, 0f, 1920, 1080, 1920, 1080)
        } else {
            proceduralBackground(g, width, height)
        }
    }

    /**
     * The menu is drawn over a real (local lobby) world: keep the scene visible and only stack a
     * gradient scrim behind the HUD so text stays readable.
     */
    private fun liveWorldScrim(g: GuiGraphics, w: Int, h: Int) {
        val steps = 18
        for (i in 0 until steps) {
            val a = (0x86 * (1f - i / steps.toFloat())).toInt().coerceIn(0, 0xFF)
            g.fill(0, h * i / steps, w, h * (i + 1) / steps + 1, argb(a, 0x0A, 0x0D, 0x12))
        }
        g.fill(0, 0, w, h, 0x3C0A0D12)
    }

    /** Fallback backdrop when the texture is unavailable: gradient, horizon glow, grid, accents. */
    private fun proceduralBackground(g: GuiGraphics, w: Int, h: Int) {
        val top = 0xFF11161F.toInt()
        val bot = 0xFF232C3A.toInt()
        for (i in 0 until 40) {
            val t = i / 39f
            g.fill(0, h * i / 40, w, h * (i + 1) / 40 + 1, lerpColor(top, bot, t))
        }
        // horizon glow band
        val hy = (h * 0.62).toInt()
        for (i in -30..30) {
            val a = (34 * (1 - abs(i) / 30f)).toInt().coerceAtLeast(0)
            g.fill(0, hy + i, w, hy + i + 1, argb(a, 0xFF, 0x7A, 0x1A))
        }
        // perspective floor lines
        for (k in 1..14) {
            val t = k / 14f
            val y = hy + ((h - hy) * (t * t)).toInt()
            g.fill(0, y, w, y + 1, argb(46, 0x9A, 0xC0, 0xE0))
        }
        // faint vertical grid
        for (c in 1..11) {
            val x = w * c / 12
            g.fill(x, 0, x + 1, h, argb(14, 0x9A, 0xC0, 0xE0))
        }
        // left-side readability wash
        g.fill(0, 0, (w * 0.44).toInt(), h, 0x99101014.toInt())
        // diagonal accent stripes
        for (s in 0 until 2) {
            val baseX = w - 200 - s * 170
            var x = 0
            while (x < w) {
                val y = (-x * 0.55 + baseX).toInt()
                g.fill(x, y, x + 8, y + 420, argb(0x16, 0xFF, 0x7A, 0x1A))
                x += 8
            }
        }
        // edge accents
        g.fill(0, 0, w, 3, ORANGE)
        g.fill(0, h - 3, w, h, argb(0x66, 0xFF, 0x7A, 0x1A))
        g.fill(32, 0, 35, h, ORANGE)
    }

    private fun argb(a: Int, r: Int, g: Int, b: Int): Int =
        ((a and 0xFF) shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    private fun lerpColor(a: Int, b: Int, t: Float): Int {
        val ar = (a shr 16) and 0xFF; val ag = (a shr 8) and 0xFF; val ab = a and 0xFF; val aa = (a ushr 24) and 0xFF
        val br = (b shr 16) and 0xFF; val bg = (b shr 8) and 0xFF; val bb = b and 0xFF; val ba = (b ushr 24) and 0xFF
        fun l(x: Int, y: Int) = (x + (y - x) * t).toInt().coerceIn(0, 255)
        return (l(aa, ba) shl 24) or (l(ar, br) shl 16) or (l(ag, bg) shl 8) or l(ab, bb)
    }

    fun panel(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, accent: Boolean = true) {
        g.fill(x, y, x + w, y + h, PANEL)
        if (accent) g.fill(x, y, x + w, y + 3, ORANGE)
        g.fill(x, y + h - 1, x + w, y + h, 0x33FFFFFF)
    }

    fun bigText(g: GuiGraphics, font: Font, text: String, x: Int, y: Int, scale: Float, color: Int) {
        val pose = g.pose()
        pose.pushPose()
        pose.scale(scale, scale, 1.0f)
        g.drawString(font, text, (x / scale).toInt(), (y / scale).toInt(), color, false)
        pose.popPose()
    }

    fun smallLabel(g: GuiGraphics, font: Font, text: String, x: Int, y: Int, color: Int) {
        g.drawString(font, text, x, y, color, false)
    }

    fun accentUnderline(g: GuiGraphics, x: Int, y: Int, w: Int) {
        g.fill(x, y, x + w, y + 2, ORANGE)
    }

    fun hoverFill(g: GuiGraphics, x: Int, y: Int, w: Int, h: Int, hovered: Boolean, base: Int = 0x00FFFFFF, hover: Int = 0x1AFFFFFF) {
        g.fill(x, y, x + w, y + h, if (hovered) hover else base)
    }

    /** Billboard character built from the skin texture (64x64 layout). */
    fun character(g: GuiGraphics, cx: Int, top: Int, scale: Float) {
        val skin = DefaultPlayerSkin.getDefaultTexture()
        val head = (8f * scale).toInt()
        val bodyW = (8f * scale).toInt()
        val bodyH = (12f * scale).toInt()
        val armW = (4f * scale).toInt()
        val armH = (12f * scale).toInt()

        fun part(u: Int, v: Int, uw: Int, vh: Int, x: Int, y: Int) {
            g.blit(skin, x, y, (uw * scale).toInt(), (vh * scale).toInt(), u.toFloat(), v.toFloat(), uw, vh, 64, 64)
        }

        part(8, 8, 8, 8, cx - head / 2, top)
        part(20, 20, 8, 12, cx - bodyW / 2, top + head)
        part(44, 20, 4, 12, cx - bodyW / 2 - armW, top + head)
        part(36, 52, 4, 12, cx + bodyW / 2, top + head)
        part(4, 20, 4, 12, cx - bodyW / 2, top + head + bodyH)
        part(20, 52, 4, 12, cx, top + head + bodyH)
    }

    /** Stylized rifle silhouette (AK-ish), drawn with rects. */
    fun rifle(g: GuiGraphics, x: Int, y: Int, scale: Float) {
        fun r(dx: Int, dy: Int, w: Int, h: Int, c: Int) {
            g.fill(x + (dx * scale).toInt(), y + (dy * scale).toInt(), x + ((dx + w) * scale).toInt(), y + ((dy + h) * scale).toInt(), c)
        }
        val body = 0xFF3A414B.toInt()
        val light = 0xFF56606C.toInt()
        val accent = 0xFFC86A22.toInt()
        r(0, 10, 46, 7, body)        // receiver
        r(46, 12, 24, 3, light)      // barrel
        r(66, 11, 6, 4, body)        // muzzle
        r(-12, 12, 12, 6, body)      // stock
        r(10, 17, 6, 14, body)       // magazine
        r(20, 4, 8, 6, light)        // sight
        r(4, 0, 10, 2, accent)       // rail accent
        r(28, 2, 2, 2, light)        // detail
        g.fill(x, y + (17 * scale).toInt(), x + (66 * scale).toInt(), y + (18 * scale).toInt(), 0x22000000)
    }

    /** Vertical stat bar with label. */
    fun statBar(g: GuiGraphics, font: Font, x: Int, y: Int, w: Int, label: String, frac: Float, color: Int = ORANGE) {
        g.drawString(font, label, x, y, DIM, false)
        val barX = x + 70
        val barW = w - 70
        g.fill(barX, y + 1, barX + barW, y + 7, 0x33FFFFFF)
        g.fill(barX, y + 1, barX + (barW * frac.coerceIn(0f, 1f)).toInt(), y + 7, color)
    }

    /** Bottom status pill (queue / online). */
    fun pill(g: GuiGraphics, x: Int, y: Int, text: String, font: Font, dotColor: Int = 0xFF4CD964.toInt()) {
        val w = font.width(text) + 34
        g.fill(x, y, x + w, y + 20, 0x55101418)
        g.fill(x + 8, y + 7, x + 14, y + 13, dotColor)
        g.drawString(font, text, x + 20, y + 6, WHITE, false)
    }

    fun click() {
        runCatching {
            Minecraft.getInstance().soundManager.play(
                net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0f),
            )
        }
    }

    fun playerName(): String = Minecraft.getInstance().user.name
}
