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
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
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
    private const val ON_ACCENT = 0xFF062429.toInt()

    fun show(
        activity: Activity,
        title: CharSequence,
        message: CharSequence,
        positive: CharSequence,
        negative: CharSequence,
        danger: Boolean = false,
        iconRes: Int = 0,
        prominent: Boolean = false,
        meta: CharSequence? = null,
        extra: View? = null,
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

        // linha de informações (versões, tamanho, tipo de rede) em uma pílula discreta
        if (meta != null) {
            root.addView(TextView(activity).apply {
                text = meta
                setTextColor(0xFFDCEBEE.toInt())
                textSize = 13f
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = GradientDrawable().apply {
                    cornerRadius = dp(16).toFloat()
                    setColor(Color.argb(28, 255, 255, 255))
                    setStroke(dp(1), Color.argb(41, 255, 255, 255))
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(14) })
        }

        if (extra != null) {
            root.addView(extra, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
        }

        fun button(text: CharSequence, color: Int, fill: Int, stroke: Int) = TextView(activity).apply {
            this.text = text
            setTextColor(color)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(if (prominent) 48 else 44)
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
        } else if (prominent) {
            // ação principal em destaque: pílula cheia com texto escuro
            button(positive, ON_ACCENT, ACCENT, 0)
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
        val tint = if (prominent) (if (blurOk) 182 else 244) else (if (blurOk) 150 else 238)
        w.setBackgroundDrawable(GlassPanelDrawable(density, dp(28).toFloat(), tint, prominent))
        val screenW = activity.resources.displayMetrics.widthPixels
        w.setLayout(min(screenW - dp(48), dp(360)), ViewGroup.LayoutParams.WRAP_CONTENT)
        w.setDimAmount(if (prominent) 0.55f else 0.45f)
        w.setWindowAnimations(android.R.style.Animation_Dialog)
        if (blurOk && Build.VERSION.SDK_INT >= 31) applyBlur(w, dp(40), dp(12))

        dialog.show()
        return dialog
    }

    /** Painel de vidro com uma lista de opções (uma escolhida), colado embaixo da tela. */
    fun showChoice(
        activity: Activity,
        title: CharSequence,
        subtitle: CharSequence?,
        options: List<CharSequence>,
        selected: Int,
        checkLabel: CharSequence,
        confirmLabel: CharSequence,
        onConfirm: (Int, Boolean) -> Unit
    ): Dialog {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        val blurOk = Build.VERSION.SDK_INT >= 31 && crossWindowBlurEnabled(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }
        root.addView(TextView(activity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
        })
        if (subtitle != null) {
            root.addView(TextView(activity).apply {
                text = subtitle
                setTextColor(0xFFC5CDCF.toInt())
                textSize = 14f
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
        }

        var chosen = selected
        val paints = mutableListOf<(Boolean) -> Unit>()
        options.forEachIndexed { i, label ->
            val radio = View(activity)
            val text = TextView(activity).apply {
                this.text = label
                setTextColor(Color.WHITE)
                textSize = 16f
            }
            val shape = GradientDrawable().apply { cornerRadius = dp(20).toFloat() }
            val mask = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(Color.WHITE)
            }
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(60)
                setPadding(dp(16), dp(8), dp(16), dp(8))
                background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    chosen = i
                    paints.forEachIndexed { j, paint -> paint(j == chosen) }
                }
            }
            val paint: (Boolean) -> Unit = { on ->
                shape.setColor(if (on) Color.argb(41, 143, 211, 220) else Color.argb(15, 255, 255, 255))
                shape.setStroke(dp(1), if (on) Color.argb(115, 143, 211, 220) else Color.argb(31, 255, 255, 255))
                radio.background = GradientDrawable().apply {
                    this.shape = GradientDrawable.OVAL
                    setColor(if (on) ACCENT else Color.TRANSPARENT)
                    setStroke(dp(2), if (on) ACCENT else 0xFFA9C1C5.toInt())
                }
                text.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                row.isSelected = on
            }
            paints += paint
            paint(i == chosen)
            row.addView(radio, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) })
            row.addView(text)
            root.addView(row, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }

        val check = android.widget.CheckBox(activity).apply {
            text = checkLabel
            setTextColor(Color.WHITE)
            buttonTintList = ColorStateList.valueOf(ACCENT)
            minHeight = dp(48)
        }
        root.addView(check, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        root.addView(TextView(activity).apply {
            text = confirmLabel
            setTextColor(0xFF06232B.toInt())
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(52)
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                setColor(ACCENT)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener {
                dialog.dismiss()
                onConfirm(chosen, check.isChecked)
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })

        dialog.setContentView(root)
        val w = dialog.window!!
        w.setBackgroundDrawable(GlassPanelDrawable(density, dp(28).toFloat(), if (blurOk) 182 else 244, true))
        val screenW = activity.resources.displayMetrics.widthPixels
        w.setLayout(min(screenW - dp(32), dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT)
        w.setGravity(Gravity.BOTTOM)
        val lp = w.attributes
        lp.y = dp(24)
        w.attributes = lp
        w.setDimAmount(0.55f)
        w.setWindowAnimations(android.R.style.Animation_Dialog)
        if (blurOk && Build.VERSION.SDK_INT >= 31) applyBlur(w, dp(40), dp(12))
        dialog.show()
        return dialog
    }

    /**
     * Painel de progresso no mesmo vidro: porcentagem grande, barra, velocidade,
     * quanto já baixou e tempo restante. Também mostra estados (verificando, pronto)
     * e erro com "tentar de novo". Chame os métodos do [ProgressHandle] na thread principal.
     */
    fun showProgress(
        activity: Activity,
        title: CharSequence,
        iconRes: Int,
        cancel: CharSequence,
        speedLabel: CharSequence,
        doneLabel: CharSequence,
        leftLabel: CharSequence,
        hide: CharSequence,
        onHide: () -> Unit,
        onCancel: () -> Unit
    ): ProgressHandle {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        dialog.setCancelable(false)
        val blurOk = Build.VERSION.SDK_INT >= 31 && crossWindowBlurEnabled(activity)

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(16))
        }

        val badge = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(46, 143, 211, 220))
            }
        }
        badge.addView(
            ImageView(activity).apply {
                setImageResource(iconRes)
                imageTintList = ColorStateList.valueOf(ACCENT)
            },
            FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER)
        )
        root.addView(badge, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(16) })

        root.addView(TextView(activity).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
        })

        // linha de estado: "Verificando…", "Pronto para instalar", erro
        val statusView = TextView(activity).apply {
            textSize = 14f
            setTextColor(0xFFC5CDCF.toInt())
            visibility = View.GONE
        }
        root.addView(statusView, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(4) })

        val percentView = TextView(activity).apply {
            setTextColor(Color.WHITE)
            textSize = 48f
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        root.addView(percentView, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })

        val bar = GlassProgressBar(activity)
        root.addView(bar, LinearLayout.LayoutParams(-1, dp(16)).apply { topMargin = dp(10) })

        // telas estreitas: uma linha só ("28 de 67 MB • 6,8 MB/s • ≈ 6 s"); senão, três colunas
        val compact = activity.resources.configuration.screenWidthDp < 360
        val applyStats: (String, String, String) -> Unit
        if (compact) {
            val summary = TextView(activity).apply {
                setTextColor(Color.WHITE)
                textSize = 14f
                text = "–"
            }
            root.addView(summary, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            applyStats = { speed, done, left -> summary.text = "$done  •  $speed  •  $left" }
        } else {
            val statsRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
            root.addView(statsRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            fun stat(label: CharSequence, accent: Boolean, weight: Float): TextView {
                val value = TextView(activity).apply {
                    setTextColor(if (accent) 0xFFA6E1E9.toInt() else Color.WHITE)
                    textSize = 15f
                    typeface = if (accent) Typeface.DEFAULT_BOLD else Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    maxLines = 1
                    text = "–"
                }
                val caption = TextView(activity).apply {
                    text = label
                    setTextColor(0xFFC5CDCF.toInt())
                    textSize = 12f
                }
                val column = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
                column.addView(caption)
                column.addView(value, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2) })
                statsRow.addView(column, LinearLayout.LayoutParams(0, -2, weight))
                return value
            }
            val speedView = stat(speedLabel, true, 1.15f)
            val doneView = stat(doneLabel, false, 1.35f)
            val leftView = stat(leftLabel, false, 1.0f)
            applyStats = { speed, done, left ->
                speedView.text = speed
                doneView.text = done
                leftView.text = left
            }
        }

        fun pill(text: CharSequence, color: Int, fill: Int): TextView = TextView(activity).apply {
            this.text = text
            setTextColor(color)
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minHeight = dp(48)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            val r = dp(24).toFloat()
            val mask = GradientDrawable().apply {
                cornerRadius = r
                setColor(Color.WHITE)
            }
            val shape = if (fill != 0) GradientDrawable().apply {
                cornerRadius = r
                setColor(fill)
            } else null
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, mask)
            isClickable = true
            isFocusable = true
        }

        val cancelBtn = pill(cancel, ACCENT, 0)
        val retryBtn = pill("", ON_ACCENT, ACCENT).apply { visibility = View.GONE }
        val buttons = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        buttons.addView(cancelBtn)
        buttons.addView(retryBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        // esconde a janela sem parar o download
        val hideBtn = pill(hide, ACCENT, Color.argb(51, 143, 211, 220))
        hideBtn.setOnClickListener {
            dialog.hide()
            onHide()
        }
        buttons.addView(hideBtn, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        root.addView(buttons, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        cancelBtn.setOnClickListener {
            dialog.dismiss()
            onCancel()
        }

        val handle = ProgressHandle(dialog, percentView, bar, statusView, retryBtn, applyStats)
        handle.update(0, "–", "–", "–")

        dialog.setContentView(root)
        val w = dialog.window!!
        w.setBackgroundDrawable(
            GlassPanelDrawable(density, dp(28).toFloat(), if (blurOk) 182 else 244, true)
        )
        val screenW = activity.resources.displayMetrics.widthPixels
        w.setLayout(min(screenW - dp(48), dp(360)), ViewGroup.LayoutParams.WRAP_CONTENT)
        w.setDimAmount(0.55f)
        w.setWindowAnimations(android.R.style.Animation_Dialog)
        if (blurOk && Build.VERSION.SDK_INT >= 31) applyBlur(w, dp(40), dp(12))

        dialog.show()
        return handle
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
    tintAlpha: Int,
    private val softRim: Boolean = false
) : Drawable() {

    private val inset = 5f * density
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(tintAlpha, 12, 20, 28) }
    private val sheen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = (if (softRim) 1f else 1.2f) * density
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
            intArrayOf(white(if (softRim) 105 else 150), white(if (softRim) 16 else 22), white(if (softRim) 64 else 95)),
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

/** Controle do painel de progresso: chame tudo na thread principal. */
class ProgressHandle internal constructor(
    private val dialog: Dialog,
    private val percentView: TextView,
    private val bar: GlassProgressBar,
    private val statusView: TextView,
    private val retryBtn: TextView,
    private val applyStats: (String, String, String) -> Unit
) {
    fun update(percent: Int, speed: String, done: String, left: String) {
        val p = percent.coerceIn(0, 100)
        val text = "$p%"
        percentView.text = SpannableString(text).apply {
            setSpan(RelativeSizeSpan(0.55f), text.length - 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(ForegroundColorSpan(0xFFC5CDCF.toInt()), text.length - 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        bar.setFraction(p / 100f)
        applyStats(speed, done, left)
    }

    /** Estado em texto sob o título (ex.: "Verificando…"); null esconde. */
    fun setStatus(text: CharSequence?) {
        statusView.setTextColor(0xFFC5CDCF.toInt())
        statusView.text = text ?: ""
        statusView.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
    }

    /** Erro no próprio painel, com botão para tentar de novo. */
    fun showError(message: CharSequence, retryLabel: CharSequence, onRetry: () -> Unit) {
        statusView.setTextColor(0xFFFF8A80.toInt())
        statusView.text = message
        statusView.visibility = View.VISIBLE
        retryBtn.text = retryLabel
        retryBtn.visibility = View.VISIBLE
        retryBtn.setOnClickListener {
            dialog.dismiss()
            onRetry()
        }
    }

    /** Reabre a janela escondida por "Usar o app". */
    fun reopen() {
        dialog.show()
    }

    fun dismiss() {
        dialog.dismiss()
    }
}

/** Barra de progresso de vidro: trilho translúcido, preenchimento em degradê e brilho. */
internal class GlassProgressBar(context: Context) : View(context) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(64, 255, 255, 255) }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(50, 143, 211, 220) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var fraction = 0f

    fun setFraction(value: Float) {
        fraction = value.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val h = 12f * d
        val top = (height - h) / 2f
        val w = width.toFloat()
        rect.set(0f, top, w, top + h)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, track)
        if (fraction <= 0f) return
        val right = maxOf(h, w * fraction)
        val g = 2f * d
        rect.set(0f, top - g, minOf(w, right + g), top + h + g)
        canvas.drawRoundRect(rect, h / 2f + g, h / 2f + g, glow)
        fill.shader = LinearGradient(
            0f, 0f, right, 0f, 0xFF5FB7C6.toInt(), 0xFFA6E1E9.toInt(), Shader.TileMode.CLAMP
        )
        rect.set(0f, top, right, top + h)
        canvas.drawRoundRect(rect, h / 2f, h / 2f, fill)
    }
}
