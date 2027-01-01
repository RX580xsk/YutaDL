package com.videodl.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.PowerManager
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.LinearLayout
import android.widget.RadioGroup
import androidx.annotation.RequiresApi

/**
 * Pintura de "vidro" para um card. Em vez de um retângulo escuro opaco, o card
 * recorta o fundo Aurora exatamente da região que está atrás dele (então, ao
 * rolar a tela, o card mostra cores diferentes), realça a saturação, escurece
 * de leve para manter o texto legível e ganha brilho de vidro (reflexo no topo
 * e borda de luz), no mesmo estilo da barra de navegação.
 *
 * Não há blur de propósito: o fundo Aurora já é feito só de degradês suaves,
 * então desfocá-lo não muda nada na tela e só gastaria GPU.
 *
 * Sem RenderEffect (Android 10) ou com economia de bateria: card escuro
 * translúcido, como era antes, só que com a borda de vidro.
 */
class GlassSurface(private val view: ViewGroup, cornerPx: Float = 0f) {

    /** View dona do fundo (o "content") e o fundo animado que fica nela. */
    var host: View? = null
    var backdrop: Drawable? = null

    private val density = view.resources.displayMetrics.density
    private val radius = if (cornerPx > 0f) cornerPx else 20f * density
    private val sheenInset = 5f * density

    private val cardColor get() =
        if (view.id == R.id.howCard) Palette.surfaceContainer else Palette.surfaceContainerHigh

    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = cardColor
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val rimRect = RectF()
    private val sheenRect = RectF()

    // realce de "selecionado" (verde-água), animado de 0 a 1
    private val accentFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val accentRim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
    }
    private val accentRect = RectF()
    private var selProgress = 0f
    private var selTarget = 0f
    private var selAnim: ValueAnimator? = null
    private val visibleRect = Rect()

    private var node: RenderNode? = null
    private var blurActive = false
    private val loc = IntArray(2)
    private val hostLoc = IntArray(2)

    private var observer: ViewTreeObserver? = null
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { invalidate() }

    init {
        view.setWillNotDraw(false)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }
        view.clipToOutline = true
    }

    fun onAttached() {
        refreshPowerState()
        observer = view.viewTreeObserver.also { it.addOnScrollChangedListener(scrollListener) }
    }

    fun onDetached() {
        observer?.takeIf { it.isAlive }?.removeOnScrollChangedListener(scrollListener)
        observer = null
    }

    fun refreshPowerState() {
        val pm = view.context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val active = Build.VERSION.SDK_INT >= 31 && !pm.isPowerSaveMode
        if (active != blurActive) {
            blurActive = active
            view.invalidate()
        }
    }

    /** Chamado quando o fundo animado muda; só redesenha se o card está visível na tela. */
    fun invalidate() {
        if (view.isShown && view.getLocalVisibleRect(visibleRect)) view.invalidate()
    }

    /** Liga/desliga o realce de seleção (com animação suave). */
    fun setSelected(selected: Boolean, animate: Boolean) {
        val to = if (selected) 1f else 0f
        if (to == selTarget) return
        selTarget = to
        selAnim?.cancel()
        if (!animate) {
            selProgress = to
            view.invalidate()
            return
        }
        selAnim = ValueAnimator.ofFloat(selProgress, to).apply {
            duration = 200
            addUpdateListener {
                selProgress = it.animatedValue as Float
                view.invalidate()
            }
            start()
        }
    }

    fun onSizeChanged(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val wf = w.toFloat()
        val hf = h.toFloat()
        val white = { a: Int -> Color.argb(a, 255, 255, 255) }

        // escurecimento leve, um pouco mais forte embaixo (dá peso ao card)
        tintPaint.shader = LinearGradient(
            0f, 0f, 0f, hf,
            Palette.alpha(cardColor, 220), Palette.alpha(cardColor, 220),
            Shader.TileMode.CLAMP
        )

        // reflexo de vidro no terço de cima
        sheenRect.set(sheenInset, sheenInset, wf - sheenInset, hf * 0.38f)
        sheenPaint.shader = LinearGradient(
            0f, sheenRect.top, 0f, sheenRect.bottom,
            white(8), white(0), Shader.TileMode.CLAMP
        )

        // borda de luz: forte no canto superior esquerdo, fraca no meio, média embaixo à direita
        rimPaint.shader = LinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(white(24), Palette.alpha(Palette.outlineVariant, 51), Palette.alpha(Palette.outlineVariant, 51)), // brilho só no topo
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        val inset = rimPaint.strokeWidth / 2f
        rimRect.set(inset, inset, wf - inset, hf - inset)
        val aInset = accentRim.strokeWidth / 2f
        accentRect.set(aInset, aInset, wf - aInset, hf - aInset)
    }

    fun draw(canvas: Canvas) {
        val w = view.width.toFloat()
        val h = view.height.toFloat()
        if (w <= 0f || h <= 0f) return

        var sampled = false
        if (blurActive && Build.VERSION.SDK_INT >= 31) {
            try {
                sampled = drawBackdrop(canvas)
            } catch (e: Throwable) {
                blurActive = false
            }
        }
        canvas.drawRect(0f, 0f, w, h, if (sampled) tintPaint else fallbackPaint)

        if (selProgress > 0f) {
            accentFill.color = Palette.alpha(Palette.primary, (72 * selProgress).toInt())
            canvas.drawRect(0f, 0f, w, h, accentFill)
        }

        val sr = radius - sheenInset
        canvas.drawRoundRect(sheenRect, sr, sr, sheenPaint)
        val rr = radius - rimPaint.strokeWidth / 2f
        canvas.drawRoundRect(rimRect, rr, rr, rimPaint)

        if (selProgress > 0f) {
            accentRim.color = Palette.alpha(Palette.primary, (235 * selProgress).toInt())
            val ar = radius - accentRim.strokeWidth / 2f
            canvas.drawRoundRect(accentRect, ar, ar, accentRim)
        }
    }

    @RequiresApi(31)
    private fun drawBackdrop(canvas: Canvas): Boolean {
        val src = backdrop ?: return false
        val hostView = host ?: return false
        if (!canvas.isHardwareAccelerated || view.width == 0 || view.height == 0) return false

        val n = node ?: RenderNode("glassCardBackdrop").also {
            val sat = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.3f) })
            it.setRenderEffect(RenderEffect.createColorFilterEffect(sat))
            node = it
        }

        view.getLocationInWindow(loc)
        hostView.getLocationInWindow(hostLoc)

        n.setPosition(0, 0, view.width, view.height)
        val rc = n.beginRecording(view.width, view.height)
        try {
            // leva o desenho do fundo para as coordenadas do card
            rc.translate((hostLoc[0] - loc[0]).toFloat(), (hostLoc[1] - loc[1]).toFloat())
            src.draw(rc)
        } finally {
            n.endRecording()
        }
        canvas.drawRenderNode(n)
        return true
    }
}

/** Lê app:glassCornerRadius; sem o atributo, o padrão é 24dp. */
private fun readGlassCorner(context: Context, attrs: AttributeSet?): Float {
    val def = 24f * context.resources.displayMetrics.density
    if (attrs == null) return def
    val ta = context.obtainStyledAttributes(attrs, R.styleable.GlassCard)
    return try {
        ta.getDimension(R.styleable.GlassCard_glassCornerRadius, def)
    } finally {
        ta.recycle()
    }
}

class GlassCard @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    val glass = GlassSurface(this, readGlassCorner(context, attrs))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass.onAttached()
    }

    override fun onDetachedFromWindow() {
        glass.onDetached()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glass.onSizeChanged(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        glass.draw(canvas)
        super.onDraw(canvas)
    }
}

/** Mesmo vidro, para o card de formatos (que é um RadioGroup). */
class GlassRadioGroup @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : RadioGroup(context, attrs) {

    val glass = GlassSurface(this, readGlassCorner(context, attrs))

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass.onAttached()
    }

    override fun onDetachedFromWindow() {
        glass.onDetached()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        glass.onSizeChanged(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        glass.draw(canvas)
        super.onDraw(canvas)
    }
}
