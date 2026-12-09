package com.louij2.s1dash

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.min

/**
 * A small "S1" button drawn over other apps while S1 Dash is in the background, so one tap
 * brings it back from CarPlay (#1060). Draggable; remembers where it was left. Needs the
 * "draw over other apps" permission, which Settings in the UI offers to open.
 */
object ReturnBubble {
    private var view: View? = null

    fun allowed(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    @SuppressLint("ClickableViewAccessibility")
    fun show(ctx: Context) {
        if (view != null || !allowed(ctx)) return
        val app = ctx.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = app.resources.displayMetrics.density
        val prefs = DataHub.prefs
        val lp = WindowManager.LayoutParams(
            (W_DP * density).toInt(), (H_DP * density).toInt(),
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, (16 * density).toInt())
            y = prefs.getInt(KEY_Y, (120 * density).toInt())
        }
        val v = BadgeView(app).apply {
            elevation = 6 * density
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) { o.setRoundRect(0, 0, view.width, view.height, view.height / 2f) }
            }
            contentDescription = "Back to S1 Dash"
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var dragged = false
        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; dragged = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > SLOP * density || abs(dy) > SLOP * density) dragged = true
                    if (dragged) { lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt(); wm.updateViewLayout(v, lp) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragged) prefs.edit().putInt(KEY_X, lp.x).putInt(KEY_Y, lp.y).apply()
                    else backToDash(app)
                    true
                }
                else -> false
            }
        }
        try { wm.addView(v, lp); view = v } catch (_: Exception) { view = null }
    }

    fun hide(ctx: Context) {
        val v = view ?: return
        view = null
        try { (ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
    }

    private fun backToDash(ctx: Context) {
        ctx.startActivity(Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    private const val W_DP = 60f
    private const val H_DP = 32f
    private const val KEY_X = "bubbleX"
    private const val KEY_Y = "bubbleY"
    private const val SLOP = 10 // dp before a touch counts as a drag
}

/**
 * The S1 badge as on the start-up screen (red panel, chrome S and 1 with a black edge, all leaning
 * like the real badge) on a small dark pill. Same shapes as s1Badge() in app.js.
 */
private class BadgeView(ctx: Context) : View(ctx) {
    private val skew = Matrix().apply { setSkew(-0.3057f, 0f) }   // skewX(-17°)
    private val panel = Path().apply { addRect(0f, 0f, 36f, 34f, Path.Direction.CW); transform(skew) }
    private val s = Path().apply {
        moveTo(37f, 3.3f); lineTo(8.4f, 3.3f); quadTo(3.3f, 3.3f, 3.3f, 6.8f); quadTo(3.3f, 10.25f, 8.4f, 10.25f)
        lineTo(28.6f, 10.25f); quadTo(33.7f, 10.25f, 33.7f, 13.7f); quadTo(33.7f, 17.2f, 28.6f, 17.2f); lineTo(0f, 17.2f)
        offset(23f, 8.5f); transform(skew)
    }
    private val one = Path().apply {
        moveTo(0f, 5.4f); lineTo(8.6f, 0f); lineTo(14f, 0f); lineTo(14f, 20.5f); lineTo(8.4f, 20.5f); lineTo(8.4f, 7.4f); lineTo(1.6f, 11f); close()
        offset(66f, 8.5f); transform(skew)
    }
    private val bounds = RectF(-11.5f, -1f, 82f, 35f)
    private val chrome = LinearGradient(0f, 8.5f, 0f, 29f, intArrayOf(0xFFFFFFFF.toInt(), 0xFFE9EBEE.toInt(), 0xFFB9BDC2.toInt(), 0xFFDFE2E5.toInt()),
        floatArrayOf(0f, .48f, .52f, 1f), Shader.TileMode.CLAMP)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0xFF55585C.toInt() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val d = resources.displayMetrics.density
        val r = RectF(0.5f * d, 0.5f * d, w - 0.5f * d, h - 0.5f * d)
        bg.shader = LinearGradient(0f, 0f, 0f, h, 0xF22C2E32.toInt(), 0xF20E0F10.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(r, h / 2, h / 2, bg)
        rim.strokeWidth = d
        c.drawRoundRect(r, h / 2, h / 2, rim)
        // The badge, fitted inside the pill with a margin.
        val k = min((w - h * 0.5f) / bounds.width(), (h * 0.62f) / bounds.height())
        c.save()
        c.translate(w / 2 - bounds.centerX() * k, h / 2 - bounds.centerY() * k)
        c.scale(k, k)
        fill.shader = null; fill.color = 0xFFE1182E.toInt(); c.drawPath(panel, fill)
        line.shader = null; line.color = 0xFFFDFDFD.toInt(); line.strokeWidth = 1.4f; c.drawPath(panel, line)
        line.color = 0xFF0B0B0C.toInt(); line.strokeWidth = 9.6f; c.drawPath(s, line)
        line.shader = chrome; line.strokeWidth = 6.2f; c.drawPath(s, line)
        line.shader = null; line.color = 0xFF0B0B0C.toInt(); line.strokeWidth = 3.2f; c.drawPath(one, line)
        fill.shader = chrome; c.drawPath(one, fill)
        c.restore()
    }
}

