package com.videodl.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Miniaturas da interface usadas no tutorial, desenhadas no próprio app. */
class TutorialArt(private val context: Context) {

    private val accent = Color.parseColor("#8FD3DC")
    private val muted = Color.parseColor("#B9C9D0")
    private fun dp(v: Int) = (v * context.resources.displayMetrics.density).toInt()

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun text(value: CharSequence, size: Float = 13f, color: Int = Color.WHITE, bold: Boolean = false) =
        TextView(context).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun column(vararg views: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun card(vararg views: View) = column(*views).apply {
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = shape(0x22FFFFFF, 16)
    }

    private fun gap(view: View, top: Int = 8) = view.apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) }
    }

    private fun pill(value: CharSequence, selected: Boolean) =
        text(value, 13f, if (selected) Color.parseColor("#06232B") else Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = shape(if (selected) accent else 0x2493D3DF, 20)
        }

    fun welcome(): View {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER }
        // mesmos logos e fundos da linha "Funciona com"
        listOf(
            R.drawable.ic_g_instagram to R.drawable.bg_plat_ig,
            R.drawable.ic_g_tiktok to R.drawable.bg_plat_tt,
            R.drawable.ic_g_youtube to R.drawable.bg_plat_yt,
            R.drawable.ic_g_facebook to R.drawable.bg_plat_fb
        ).forEach { (logo, back) ->
            row.addView(ImageView(context).apply {
                setImageResource(logo)
                setBackgroundResource(back)
                setPadding(dp(9), dp(9), dp(9), dp(9))
            }, LinearLayout.LayoutParams(dp(38), dp(38)).apply { setMargins(dp(5), 0, dp(5), 0) })
        }
        val name = text("YutaDL", 30f, bold = true).apply { gravity = Gravity.CENTER }
        return column(gap(name, 0), gap(row, 12))
    }

    fun link(): View {
        val line = View(context).apply {
            setBackgroundColor(accent)
            layoutParams = LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(6) }
        }
        return card(
            text("https://vt.tiktok.com/…", 15f),
            line,
            gap(text(context.getString(R.string.preview_loading_short), 12f, muted))
        )
    }

    fun format(): View = card(
        gap(pill(context.getString(R.string.fmt_best), true), 0),
        gap(pill(context.getString(R.string.fmt_720), false), 6),
        gap(pill(context.getString(R.string.fmt_mp3), false), 6),
        gap(text("☐ " + context.getString(R.string.format_default), 12f, muted))
    )

    fun notification(): View {
        val track = FrameLayout(context).apply { background = shape(0xFF33454F.toInt(), 3) }
        val bar = LinearLayout(context).apply { weightSum = 100f }
        bar.addView(View(context).apply { background = shape(accent, 3) }, LinearLayout.LayoutParams(0, -1, 42f))
        track.addView(bar, FrameLayout.LayoutParams(-1, -1))
        track.layoutParams = LinearLayout.LayoutParams(-1, dp(5)).apply { topMargin = dp(8) }
        val row = LinearLayout(context)
        row.addView(text(context.getString(R.string.progress_eta_s, 42, 8), 12f, muted), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(text(context.getString(R.string.btn_cancel), 13f, accent, true))
        return card(
            text("YutaDL · " + context.getString(R.string.notif_downloading), 13f, bold = true),
            track,
            gap(row)
        )
    }

    fun history(): View {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(text("▶", 16f).apply {
            gravity = Gravity.CENTER
            background = shape(Color.parseColor("#7A3B2C"), 10)
        }, LinearLayout.LayoutParams(dp(64), dp(46)).apply { marginEnd = dp(10) })
        row.addView(
            column(text("#sunset #scenery"), text("MP4 · 1,8 MB", 12f, muted)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        row.addView(text("⋮", 22f))
        return card(row)
    }
}
