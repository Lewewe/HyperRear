package com.os4.rear

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.view.View
import android.view.animation.DecelerateInterpolator

/**
 * A new notification while the card is up, in place of the rear launcher's full-screen panel: a
 * pill that grows leftwards out of the card's top right corner (fading in and sharpening from a
 * blur, as the camera rings do), holds, then shrinks back into the corner.
 */
class NotificationPill(private val view: View) {
    private val dens = view.resources.displayMetrics.density
    private val node = RenderNode("notification")
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 18, 18, 18) }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; typeface = Typeface.create(Typeface.DEFAULT, 600, false)
    }
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(170, 255, 255, 255) }

    private var title = ""
    private var text = ""
    private var icon: Bitmap? = null
    private var shown = 0f
    private var anim: ValueAnimator? = null
    private val hide = Runnable { animate(0f, OUT_MS) }
    /** Where it is drawn, for a tap to dismiss it. */
    val bounds = RectF()

    fun show(title: String, text: String, icon: Bitmap?) {
        this.title = title
        this.text = text
        this.icon = icon
        view.removeCallbacks(hide)
        if (shown < 1f) animate(1f, IN_MS) else view.invalidate()
        view.postDelayed(hide, HOLD_MS)
    }

    fun dismiss() {
        view.removeCallbacks(hide)
        if (shown > 0f) animate(0f, OUT_MS)
    }

    fun detach() {
        view.removeCallbacks(hide)
        anim?.cancel()
        shown = 0f
        bounds.setEmpty()
    }

    private fun animate(to: Float, ms: Long) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(shown, to).apply {
            duration = ms
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener { shown = it.animatedValue as Float; view.invalidate() }
            start()
        }
    }

    /** [w] x [h] is the whole rear screen; [left] and [right] the player's edges on it. */
    fun draw(c: Canvas, w: Float, h: Float, left: Float, right: Float) {
        if (shown <= 0f || !c.isHardwareAccelerated) { bounds.setEmpty(); return }
        val ph = h * HEIGHT
        val top = h * TOP
        val pad = ph * 0.18f
        val iconD = ph - 2f * pad
        titlePaint.textSize = h * 0.042f
        textPaint.textSize = h * 0.042f
        val gap = ph * 0.22f
        // Its full width: the icon and the line of text, no wider than the player.
        val maxText = right - left - ph - gap
        val want = titlePaint.measureText(title) + (if (text.isEmpty()) 0f else gap + textPaint.measureText(text))
        val full = ph + gap + minOf(want, maxText)
        val pw = ph + (full - ph) * shown
        bounds.set(right - pw, top, right, top + ph)

        val blur = LensRing.BLUR_DP * dens * (1f - shown)
        node.setPosition(0, 0, w.toInt(), h.toInt())
        node.setRenderEffect(if (blur > 0.5f) RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL) else null)
        node.alpha = shown
        val rc = node.beginRecording()
        try {
            rc.drawRoundRect(bounds, ph / 2f, ph / 2f, back)
            rc.save()
            rc.clipRect(bounds)
            val ix = bounds.left + pad
            val iy = top + pad
            icon?.let { drawIcon(rc, it, ix, iy, iconD) }
            // The text comes in as the pill opens, left-aligned after the icon.
            val tx = ix + iconD + gap
            val room = bounds.right - pad - tx
            if (room > 0f) {
                val base = top + ph / 2f - (titlePaint.descent() + titlePaint.ascent()) / 2f
                val a = ((shown - 0.4f) / 0.6f).coerceIn(0f, 1f)
                titlePaint.alpha = (255 * a).toInt()
                textPaint.alpha = (170 * a).toInt()
                val t = TextUtils.ellipsize(title, titlePaint, room, TextUtils.TruncateAt.END).toString()
                rc.drawText(t, tx, base, titlePaint)
                val after = titlePaint.measureText(t) + gap
                if (text.isNotEmpty() && room - after > ph) rc.drawText(
                    TextUtils.ellipsize(text, textPaint, room - after, TextUtils.TruncateAt.END).toString(),
                    tx + after, base, textPaint)
            }
            rc.restore()
        } finally { node.endRecording() }
        c.drawRenderNode(node)
    }

    private fun drawIcon(c: Canvas, b: Bitmap, x: Float, y: Float, d: Float) {
        val s = d / minOf(b.width, b.height)
        iconPaint.shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply {
                setScale(s, s)
                postTranslate(x - (b.width * s - d) / 2f, y - (b.height * s - d) / 2f)
            })
        }
        c.drawCircle(x + d / 2f, y + d / 2f, d / 2f, iconPaint)
        iconPaint.shader = null
    }

    companion object {
        /** Its top and height, of the screen's height: in the strip above the cover. */
        private const val TOP = 0.05f
        private const val HEIGHT = 0.12f
        private const val IN_MS = 450L
        private const val OUT_MS = 420L
        private const val HOLD_MS = 4_000L
    }
}
