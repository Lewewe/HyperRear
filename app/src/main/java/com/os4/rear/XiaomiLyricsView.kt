// SPDX-License-Identifier: AGPL-3.0-only
// Copyright (C) 2026 Lewewe (HyperRear, https://github.com/Lewewe/HyperRear)
package com.os4.rear

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.view.View
import kotlin.math.*

/** Independent rendering of Xiaomi-style line motion, tint and edge masking over HMC-E lyric data. */
internal class XiaomiLyricsView(context: Context) : View(context) {
    private val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        typeface = runCatching { Typeface.create(Typeface.createFromFile("/product/fonts/MiSansVF.ttf"), 520, false) }
            .getOrElse { Typeface.create(Typeface.DEFAULT, 520, false) }
    }
    private val mask = Paint().apply { blendMode = BlendMode.DST_IN }
    private var layouts = emptyList<StaticLayout>()
    private var tops = FloatArray(0)
    private var offsets = FloatArray(0)
    private var emphasis = FloatArray(0)
    private var fromEmphasis = FloatArray(0)
    private val blurFilters = Array(9) { r -> if (r == 0) null else BlurMaskFilter(r.toFloat(), BlurMaskFilter.Blur.NORMAL) }
    private var version = -1
    private var layoutWidth = 0
    private var layoutSize = 0f
    private var track = ""
    private var focus = -2
    private var shiftedAt = 0L
    private var left = 0f
    private var sizeScale = 1f
    private var idle = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = INVISIBLE
    }

    private val textMask = RenderEffect.createOffsetEffect(0f, 0f)
    // On the 17 Pro, dodge clips channels above 28/255. Map the brighter HMC-E
    // midtones (~40) to Xiaomi's L*4 neutral (~11) only in the reflected copy.
    private val exposure = ColorMatrixColorFilter(ColorMatrix().apply {
        val scale = 11f / 40f
        setScale(scale, scale, scale, 1f)
    })
    private val dodge = BlendModeColorFilter(0xcce3e3e3.toInt(), BlendMode.COLOR_DODGE)
    private val white = BlendModeColorFilter(0x80ffffff.toInt(), BlendMode.SRC_OVER)
    private var reflectedScene: RenderEffect? = null
    private var materialEffect: RenderEffect? = null

    fun present(opacity: Float, cameraLeft: Float, size: Float, idle: Boolean, scene: RenderEffect?) {
        this.left = cameraLeft + min(width.toFloat(), 950f) / 334f * 20f
        this.sizeScale = size
        this.idle = idle
        val showing = opacity > .001f && HmcLyrics.matches(RearMedia.key.substringBefore('|'), RearMedia.title)
        if (showing && visibility != VISIBLE) focus = -2 // Native enterLyricPage resynchronises before fading in.
        visibility = if (showing) VISIBLE else INVISIBLE
        alpha = opacity
        scaleX = .95f + .05f * opacity
        scaleY = scaleX
        if (showing) {
            if (scene !== reflectedScene) {
                reflectedScene = scene
                materialEffect = scene?.let {
                    // Xiaomi's lyric_layer preset: blur 110, colour-dodge CCE3E3E3, then source-over 80FFFFFF.
                    // View blur mode 3 clips that material by the glyph alpha, not its RGB tint.
                    // A 110px MIUI step edge measures about 50px sigma vs 64px for Android.
                    val blurred = RenderEffect.createBlurEffect(86f, 86f, it, Shader.TileMode.CLAMP)
                    val sample = RenderEffect.createColorFilterEffect(exposure, blurred)
                    val bright = RenderEffect.createColorFilterEffect(dodge, sample)
                    val material = RenderEffect.createColorFilterEffect(white, bright)
                    RenderEffect.createBlendModeEffect(textMask, material, BlendMode.SRC_IN)
                }
                setRenderEffect(materialEffect)
            }
            invalidate()
        }
    }

    override fun onDraw(c: Canvas) {
        val lines = HmcLyrics.lines
        val sr = min(width.toFloat(), 950f) / 334f
        val rootScale = width / 1080f
        val sy = if (height / rootScale < 500) height / 150f else 440f / 150f * rootScale
        val contentRight = width - height * (RearPlayer.MARGIN + RearPlayer.VIS_W * 1.4f)
        val w = min(193f * sr, contentRight - left).toInt().coerceAtLeast(1)
        val size = 22f * sr * sizeScale
        val now = SystemClock.uptimeMillis()
        if (version != HmcLyrics.version || layoutWidth != w || layoutSize != size || track != RearMedia.key) {
            val sameTrack = track == RearMedia.key && layouts.size == lines.size
            version = HmcLyrics.version; layoutWidth = w; layoutSize = size; track = RearMedia.key
            text.textSize = size
            layouts = lines.map { StaticLayout.Builder.obtain(it.text, 0, it.text.length, text, w)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build() }
            tops = FloatArray(lines.size)
            for (i in 1 until lines.size) tops[i] = tops[i - 1] + layouts[i - 1].height + 10f * sr
            if (!sameTrack) {
                offsets = FloatArray(lines.size); emphasis = FloatArray(lines.size); fromEmphasis = FloatArray(lines.size)
                focus = -2
            }
        }
        if (lines.isEmpty()) return
        val next = HmcLyrics.indexAt(RearMedia.positionNow() + 100)
        val anchor = 58f * sy
        if (next != focus) {
            val shift = tops[next.coerceAtLeast(0)] - tops[focus.coerceIn(0, tops.lastIndex)]
            for (i in offsets.indices) {
                offsets[i] = if (focus == -2 || idle) 0f else offsetAt(i, now) + shift
                fromEmphasis[i] = if (focus == -2) (if (i == next) 1f else 0f) else emphasis[i]
            }
            focus = next; shiftedAt = now
        }
        val intro = focus < 0
        val centre = focus.coerceAtLeast(0)
        val elapsed = (now - shiftedAt).coerceAtLeast(0)
        val fx = if (idle) 1f else XiaomiLyricsStyle.spring(elapsed, 1.0, .3)
        val layer = c.saveLayer(0f, 0f, width.toFloat(), height.toFloat(), null)
        text.color = Color.WHITE
        var moving = false
        var filling = false
        val pos = RearMedia.positionNow()
        // A second previous row and two following rows are the template's five display slots.
        for (i in max(0, centre - 2)..min(lines.lastIndex, centre + 2)) {
            val offset = if (idle) 0f else offsetAt(i, now)
            val target = if (!intro && i == focus) 1f else 0f
            emphasis[i] = fromEmphasis[i] + (target - fromEmphasis[i]) * fx
            val y = anchor + tops[i] - tops[centre] + offset
            val layout = layouts[i]
            if (y > height || y + layout.height < 0) continue
            val e = emphasis[i].coerceIn(0f, 1f)
            val blur = 8f * (1f - e)
            text.alpha = (102 + 153 * e).toInt()
            // Keep the template's direct glyph mask blur, including its integer blur radii.
            text.maskFilter = blurFilters[blur.toInt().coerceIn(0, 8)]
            c.save(); c.translate(left, y)
            // Word-timed: sung as on HMC-E's lock screen, and settling as the line lets go; whole at rest.
            if ((target > 0f || e > .01f) && !idle && lines[i].timed) {
                drawSung(c, layout, lines[i], pos, e, size)
                if (RearMedia.running && target > 0f && pos < lines[i].sylEnd!!.last() + GLOW_TAIL_MS) filling = true
            } else layout.draw(c)
            c.restore()
            if (abs(offset) > .1f || abs(e - target) > .002f) moving = true
        }
        mask.shader = edgeMask ?: LinearGradient(0f, 0f, 0f, height.toFloat(),
            intArrayOf(0x00ffffff, Color.WHITE, Color.WHITE, 0x00ffffff, 0x00ffffff),
            floatArrayOf(0f, .2075f, .7131f, .9586f, 1f), Shader.TileMode.CLAMP).also { edgeMask = it }
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
        c.restoreToCount(layer)
        if ((moving || filling) && !idle) postInvalidateOnAnimation()
        else postInvalidateDelayed(if (idle) 1000L else 200L)
    }

    /** [line] lit up to where it is sung through a soft edge, its syllables rising and held notes glowing. */
    private fun drawSung(c: Canvas, layout: StaticLayout, line: HmcLyrics.Line, pos: Long, e: Float, size: Float) {
        val lit = Color.argb(102 + (153 * e).toInt(), 255, 255, 255)
        val dim = Color.argb(102, 255, 255, 255)
        val feather = .45f * size
        val chars = line.fillAt(pos)
        val ci = chars.toInt().coerceIn(0, layout.text.length)
        val row = layout.getLineForOffset(ci)
        val alpha = text.alpha
        for (r in 0 until layout.lineCount) {
            text.color = if (r < row) lit else dim
            if (r == row) {
                val x0 = layout.getPrimaryHorizontal(ci)
                // A row's last character fills toward the row's end: the next offset is on the row below.
                val x1 = if (ci + 1 < layout.getLineEnd(r)) layout.getPrimaryHorizontal(ci + 1) else layout.getLineRight(r)
                val x = x0 + (x1 - x0) * (chars - ci)
                text.color = Color.WHITE
                text.shader = LinearGradient(x - feather, 0f, x + feather, 0f, lit, dim, Shader.TileMode.CLAMP)
            }
            LyricsFlow.drawSyllables(c, text, resources.displayMetrics.density, layout, line, r, pos, e, 1f)
            text.shader = null
        }
        text.color = Color.WHITE
        text.alpha = alpha
    }

    private var edgeMask: Shader? = null
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) { edgeMask = null }

    private fun offsetAt(i: Int, now: Long): Float {
        val delay = ((i - focus).coerceIn(0, 2) * 30).toLong()
        return offsets[i] * (1f - XiaomiLyricsStyle.spring(now - shiftedAt - delay, .8, .45))
    }



}

/** How long a held note's glow takes to fade, as HMC-E has it. */
private const val GLOW_TAIL_MS = 380

/** The template's Folme response/damping, independent of Android drawing. */
internal object XiaomiLyricsStyle {
    fun spring(ms: Long, damping: Double, response: Double): Float {
        if (ms <= 0) return 0f
        val t = ms / 1000.0
        val omega = 2 * PI / response
        val residual = if (damping >= 1) (1 + omega * t) * exp(-omega * t) else {
            val wd = omega * sqrt(1 - damping * damping)
            exp(-damping * omega * t) * (cos(wd * t) + damping * omega / wd * sin(wd * t))
        }
        return if (abs(residual) < .0005) 1f else (1 - residual).toFloat()
    }
}
