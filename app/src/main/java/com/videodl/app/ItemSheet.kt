package com.videodl.app

import android.app.Activity
import android.app.Dialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** Folha inferior com as ações de um item do histórico. */
object ItemSheet {

    class Action(val icon: Int, val label: Int, val danger: Boolean = false, val run: () -> Unit)

    fun show(
        activity: Activity,
        thumb: Bitmap?,
        title: String,
        chip: View,
        detail: String,
        actions: List<Action>
    ) {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(20))
            val r = dp(24).toFloat()
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(Palette.alpha(Palette.surfaceContainerHigh, 0xF5), Palette.alpha(Palette.surfaceContainerHigh, 0xF5))
            ).apply {
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setStroke(dp(1), 0x40FFFFFF)
            }
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            @Suppress("DEPRECATION")
            v.setPadding(dp(22), dp(10), dp(22), dp(20) + insets.systemWindowInsetBottom)
            insets
        }

        // alça + cabeçalho: arrastar para baixo fecha
        val head = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        head.addView(View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(3).toFloat()
                setColor(0xFF8A93A8.toInt())
            }
        }, LinearLayout.LayoutParams(dp(44), dp(5)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(16)
        })
        val info = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (thumb != null) {
            info.addView(ImageView(activity).apply {
                setImageBitmap(thumb)
                scaleType = ImageView.ScaleType.CENTER_CROP
            }, LinearLayout.LayoutParams(dp(64), dp(52)).apply { marginEnd = dp(14) })
        }
        val texts = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(activity).apply {
            text = title
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Palette.onSurface)
            textSize = 15f
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        })
        val line = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        line.addView(chip)
        line.addView(TextView(activity).apply {
            text = detail
            textSize = 12f
            setTextColor(Palette.secondaryText)
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        texts.addView(line, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })
        info.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(info)
        var startY = 0f
        head.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> startY = event.rawY
                MotionEvent.ACTION_MOVE -> root.translationY = (event.rawY - startY).coerceAtLeast(0f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    if (root.translationY > dp(80)) dialog.dismiss()
                    else root.animate().translationY(0f).start()
            }
            true
        }
        root.addView(head, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        actions.forEach { action ->
            if (action.danger) {
                root.addView(View(activity).apply { setBackgroundColor(0x33FFFFFF) },
                    LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(0, dp(6), 0, dp(6)) })
            }
            val color = if (action.danger) 0xFFFF8A80.toInt() else Color.WHITE
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, ColorDrawable(Color.WHITE))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    action.run()
                }
            }
            row.addView(ImageView(activity).apply {
                setImageResource(action.icon)
                setColorFilter(color)
            }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(16) })
            row.addView(TextView(activity).apply {
                setText(action.label)
                setTextColor(color)
                textSize = 16f
            })
            root.addView(row, LinearLayout.LayoutParams(-1, -2))
        }

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            decorView.setPadding(0, 0, 0, 0)
            setGravity(Gravity.BOTTOM)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.55f)
            setWindowAnimations(android.R.style.Animation_InputMethod)
        }
        dialog.show()
    }
}
