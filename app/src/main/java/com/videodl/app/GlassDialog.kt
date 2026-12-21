package com.videodl.app

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.RequiresApi
import kotlin.math.min

/**
 * Diálogo no mesmo estilo de vidro dos cards e da barra de navegação.
 *
 * - Android 12+ (com desfoque de janelas ligado no aparelho): o app por trás
 *   fica desfocado, inclusive atrás do painel, e o painel é bem translúcido.
 * - Sem isso (Android 10/11, economia de bateria): o painel fica mais opaco
 *   para o texto continuar legível, com o mesmo visual de vidro.
 */
object GlassDialog {

    private const val ACCENT = 0xFF8FD3DC.toInt()
    private const val DANGER = 0xFFFF8A80.toInt()

    fun show(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence,
        negative: CharSequence,
        danger: Boolean = false,
        iconRes: Int = 0,
        onPositive: () -> Unit
    ): Dialog {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val blurOk = Build.VERSION.SDK_INT >= 31 && crossWindowBlurEnabled(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(16))
        }

        // ícone redondo no topo (ex.: lixeira no aviso de apagar)
        if (iconRes != 0) {
            val badge = FrameLayout(activity).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (danger) Color.argb(46, 255, 107, 107) else Color.argb(46, 143, 211, 220))
                }
            }
            badge.addView(
                ImageView(activity).apply {
                    setImageResource(iconRes)
                    imageTintList = ColorStateList.valueOf(if (danger) DANGER else ACCENT)
                },
                FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
            )
            root.addView(badge, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(16) })
        }

        root.addView(TextView(activity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })

        // mensagem com rolagem (o "detalhes do erro" pode ser longo)
        val maxScroll = (activity.resources.displayMetrics.heightPixels * 0.5f).toInt()
        val scroll = object : ScrollView(activity) {
            override fun onMeasure(widthSpec: Int, heightSpec: Int) {
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(maxScroll, MeasureSpec.AT_MOST))
            }
        }
        scroll.addView(TextView(activity).apply {
            text = message
            setTextColor(0xFFC5CDCF.toInt())
            textSize = 15f
            setLineSpacing(0f, 1.15f)
        })
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        fun button(text: CharSequence, color: Int, fill: Int, stroke: Int) = TextView(activity).apply {
            this.text = text
            setTextColor(color)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(44)
            setPadding(dp(18), dp(10), dp(18), dp(10))
            val r = dp(22).toFloat()
            val shape = GradientDrawable().apply {
                cornerRadius = r
                setColor(fill)
                if (stroke != 0) setStroke(dp(1), stroke)
            }
            val mask = GradientDrawable().apply {
                cornerRadius = r
                setColor(Color.WHITE)
            }
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
            isClickable = true
            isFocusable = true
        }

        val cancelBtn = button(negative, ACCENT, 0, 0)
        val okBtn = if (danger) {
            button(positive, DANGER, Color.argb(51, 255, 107, 107), Color.argb(120, 255, 138, 128))
        } else {
            button(positive, ACCENT, Color.argb(51, 143, 211, 220), Color.argb(102, 143, 211, 220))
        }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        buttons.addView(cancelBtn)
        buttons.addView(okBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        root.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        cancelBtn.setOnClickListener { dialog.dismiss() }
        okBtn.setOnClickListener {
            dialog.dismiss()
            onPositive()
        }

        dialog.setContentView(root)
        val w = dialog.window!!
        w.setBackgroundDrawable(GlassPanelDrawable(density, dp(28).toFloat(), if (blurOk) 150 else 238))
        val screenW = activity.resources.displayMetrics.widthPixels
        w.setLayout(min(screenW - dp(48), dp(360)), ViewGroup.LayoutParams.WRAP_CONTENT)
        w.setDimAmount(0.45f)
        w.setWindowAnimations(android.R.style.Animation_Dialog)
        if (blurOk && Build.VERSION.SDK_INT >= 31) applyBlur(w, dp(40), dp(12))

        dialog.show()
        return dialog
    }

    @RequiresApi(31)
    private fun crossWindowBlurEnabled(activity: Activity): Boolean {
        val wm = activity.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return wm.isCrossWindowBlurEnabled
    }

    /** panelRadius: desfoque atrás do painel; screenRadius: desfoque leve do app inteiro. */
    @RequiresApi(31)
    private fun applyBlur(w: android.view.Window, panelRadius: Int, screenRadius: Int) {
        w.setBackgroundBlurRadius(panelRadius)
        w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        val lp = w.attributes
        lp.blurBehindRadius = screenRadius
        w.attributes = lp
    }
}

/** Fundo de vidro do painel: tinta escura, reflexo no topo e borda de luz. */
private class GlassPanelDrawable(
    density: Float,
    private val radius: Float,
    tintAlpha: Int
) : Drawable() {

    private val inset = 5f * density
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(tintAlpha, 12, 20, 28) }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val rect = RectF()
    private val rimRect = RectF()
    private val sheenRect = RectF()

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        val white = { a: Int -> Color.argb(a, 255, 255, 255) }
        rect.set(b)
        val half = rim.strokeWidth / 2f
        rimRect.set(b.left + half, b.top + half, b.right - half, b.bottom - half)
        val sheenBottom = b.top + b.height() * 0.40f
        sheenRect.set(b.left + inset, b.top + inset, b.right - inset, sheenBottom)
        sheen.shader = LinearGradient(
            0f, b.top.toFloat(), 0f, sheenBottom, white(34), white(0), Shader.TileMode.CLAMP
        )
        rim.shader = LinearGradient(
            b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(white(150), white(22), white(95)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
    }

    override fun draw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, tint)
        val sr = radius - inset
        canvas.drawRoundRect(sheenRect, sr, sr, sheen)
        val rr = radius - rim.strokeWidth / 2f
        canvas.drawRoundRect(rimRect, rr, rr, rim)
    }

    // o contorno arredondado também recorta o desfoque da janela
    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
        outline.alpha = 1f
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
