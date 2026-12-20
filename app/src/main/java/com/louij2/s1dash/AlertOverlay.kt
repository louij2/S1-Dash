package com.louij2.s1dash

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A red banner across the top of CarPlay (or whatever is in front) for a critical alert nobody has
 * dismissed (#1508). Tap the text to open S1 Dash, Dismiss to hide it; it goes by itself when the alert
 * ends. Needs "Display over other apps", like the floating S1 button. Main thread only.
 */
object AlertOverlay {
    @Volatile var inFront = false
    private var view: LinearLayout? = null
    private var title: TextView? = null
    private var shownN = 0L
    private var last: List<AlertRules.Entry> = emptyList()

    fun setInFront(ctx: Context, front: Boolean) { inFront = front; update(ctx, last) }

    fun update(ctx: Context, current: List<AlertRules.Entry>) {
        last = current
        val top = current.firstOrNull { it.level == AlertRules.Level.CRIT && it.dismissedAt == 0L }
        if (top == null || inFront || DataHub.setting("alertOverlay") != "1" || !Settings.canDrawOverlays(ctx)) { hide(ctx); return }
        if (view == null) show(ctx)
        shownN = top.n
        val more = current.count { it.level == AlertRules.Level.CRIT && it.dismissedAt == 0L } - 1
        title?.text = top.title + (if (more > 0) "  (+$more)" else "") + "\n" + top.detail
    }

    private fun show(ctx: Context) {
        val app = ctx.applicationContext
        val wm = app.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val d = app.resources.displayMetrics.density
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP; y = (8 * d).toInt() }
        val bar = LinearLayout(app).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * d).toInt(), (10 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            background = GradientDrawable().apply { setColor(0xF2B0101E.toInt()); cornerRadius = 12 * d; setStroke((1 * d).toInt(), 0xFFFF5A64.toInt()) }
            elevation = 8 * d
        }
        val t = TextView(app).apply {
            setTextColor(0xFFFFFFFF.toInt()); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
            maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            setOnClickListener { open(app) }
        }
        val dismiss = TextView(app).apply {
            text = "Dismiss"; setTextColor(0xFFFFFFFF.toInt()); textSize = 18f
            setPadding((18 * d).toInt(), (12 * d).toInt(), (18 * d).toInt(), (12 * d).toInt())
            background = GradientDrawable().apply { setColor(0x33FFFFFF); cornerRadius = 10 * d }
            setOnClickListener { val n = shownN; Thread { Alerts.dismiss(n) }.start() }
        }
        bar.addView(t, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(dismiss, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { leftMargin = (12 * d).toInt() })
        val wrap = LinearLayout(app).apply { setPadding((12 * d).toInt(), 0, (12 * d).toInt(), 0); addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
        try { wm.addView(wrap, lp); view = wrap; title = t } catch (_: Exception) { view = null; title = null }
    }

    private fun hide(ctx: Context) {
        val v: View = view ?: return
        view = null; title = null
        try { (ctx.applicationContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) } catch (_: Exception) {}
    }

    private fun open(ctx: Context) {
        ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }
}
