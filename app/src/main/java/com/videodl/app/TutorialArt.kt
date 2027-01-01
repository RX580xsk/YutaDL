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

    private val accent = Palette.primary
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
            if (bold) typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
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
        text(value, 14f, if (selected) context.getColor(R.color.md_on_primary_container) else Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(8), dp(10), dp(8))
            background = shape(if (selected) context.getColor(R.color.md_primary_container) else 0x14FFFFFF, 20)
        }

    /** Ícone do app, o mesmo da Home. */
    fun welcome(): View = FrameLayout(context).apply {
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_step_download)
            imageTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.md_on_primary_container))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(22), dp(22), dp(22), dp(22))
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(context.getColor(R.color.md_primary_container))
            }
        }, FrameLayout.LayoutParams(dp(80), dp(80), Gravity.CENTER))
        minimumHeight = dp(116)
    }

    /** Selo "Funciona com", abaixo do texto de boas-vindas. */
    fun platforms(): View {
        val row = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, 0)
        }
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
        return row
    }

    fun link(): View {
        val field = text("https://vt.tiktok.com/…", 15f).apply {
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = shape(Palette.surfaceContainerHighest, 16)
        }
        val chip = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = shape(Palette.secondaryContainer, 999)
            addView(android.widget.ProgressBar(context).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(Palette.onSurface)
            }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
            addView(text(context.getString(R.string.preview_loading_short), 12f))
        }
        return column(field).apply {
            addView(chip, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(10) })
        }
    }

    fun format(): View {
        val box = card(
            gap(pill(context.getString(R.string.fmt_best), true), 0),
            gap(pill(context.getString(R.string.fmt_mp3), false), 8)
        ).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        val width = (context.resources.displayMetrics.widthPixels - dp(96)) * 8 / 10
        return FrameLayout(context).apply {
            addView(box, FrameLayout.LayoutParams(minOf(width, dp(300)), -2, Gravity.CENTER_HORIZONTAL))
        }
    }

    fun notification(): View {
        val track = FrameLayout(context).apply { background = shape(Palette.surfaceContainerHighest, 2) }
        val bar = LinearLayout(context).apply { weightSum = 100f }
        bar.addView(View(context).apply { background = shape(context.getColor(R.color.md_accent_mid), 2) }, LinearLayout.LayoutParams(0, -1, 42f))
        track.addView(bar, FrameLayout.LayoutParams(-1, -1))
        track.layoutParams = LinearLayout.LayoutParams(-1, dp(4)).apply { topMargin = dp(10) }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_step_download)
            imageTintList = android.content.res.ColorStateList.valueOf(context.getColor(R.color.md_accent_mid))
        }, LinearLayout.LayoutParams(dp(16), dp(16)).apply { marginEnd = dp(8) })
        header.addView(text("YutaDL · " + context.getString(R.string.notif_downloading), 13f, bold = true))
        val row = LinearLayout(context)
        row.addView(text(context.getString(R.string.progress_eta_s, 42, 8), 12f, muted), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(text(context.getString(R.string.btn_cancel), 13f, context.getColor(R.color.md_accent_mid), true))
        return card(header, track, gap(row)).apply { background = shape(Palette.surfaceContainer, 16) }
    }

    fun history(): View {
        val row = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        row.addView(text("▶", 20f).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.parseColor("#B0604A"), Color.parseColor("#3D2450"))
            ).apply { cornerRadius = dp(10).toFloat() }
        }, LinearLayout.LayoutParams(dp(64), dp(46)).apply { marginEnd = dp(10) })
        row.addView(
            column(text("#sunset #scenery"), text("MP4 · 1,8 MB", 12f, muted)),
            LinearLayout.LayoutParams(0, -2, 1f)
        )
        row.addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_more_dots)
            scaleType = ImageView.ScaleType.CENTER
        }, LinearLayout.LayoutParams(dp(36), dp(46)))
        return card(row)
    }
}
