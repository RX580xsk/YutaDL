package com.videodl.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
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
class GlassSurface(private val view: ViewGroup) {

    /** View dona do fundo (o "content") e o fundo animado que fica nela. */
    var host: View? = null
    var backdrop: Drawable? = null

    private val density = view.resources.displayMetrics.density
    private val radius = 24f * density
    private val sheenInset = 5f * density

    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(0xB3, 0x12, 0x1C, 0x24)
    }
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
    }
    private val rimRect = RectF()
    private val sheenRect = RectF()

    private var node: RenderNode? = null
    private var blurActive = false
    private val loc = IntArray(2)
    private val hostLoc = IntArray(2)

    private var observer: ViewTreeObserver? = null
    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { view.invalidate() }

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

    /** Chamado quando o fundo animado muda; só redesenha se o card está na tela. */
    fun invalidate() {
        if (view.isShown) view.invalidate()
    }

    fun onSizeChanged(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val wf = w.toFloat()
        val hf = h.toFloat()
        val white = { a: Int -> Color.argb(a, 255, 255, 255) }

        // escurecimento leve, um pouco mais forte embaixo (dá peso ao card)
        tintPaint.shader = LinearGradient(
            0f, 0f, 0f, hf,
            Color.argb(88, 6, 12, 18), Color.argb(122, 4, 9, 14),
            Shader.TileMode.CLAMP
        )

        // reflexo de vidro no terço de cima
        sheenRect.set(sheenInset, sheenInset, wf - sheenInset, hf * 0.38f)
        sheenPaint.shader = LinearGradient(
            0f, sheenRect.top, 0f, sheenRect.bottom,
            white(30), white(0), Shader.TileMode.CLAMP
        )

        // borda de luz: forte no canto superior esquerdo, fraca no meio, média embaixo à direita
        rimPaint.shader = LinearGradient(
            0f, 0f, wf, hf,
            intArrayOf(white(150), white(22), white(95)),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        val inset = rimPaint.strokeWidth / 2f
        rimRect.set(inset, inset, wf - inset, hf - inset)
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

        val sr = radius - sheenInset
        canvas.drawRoundRect(sheenRect, sr, sr, sheenPaint)
        val rr = radius - rimPaint.strokeWidth / 2f
        canvas.drawRoundRect(rimRect, rr, rr, rimPaint)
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

class GlassCard @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : LinearLayout(context, attrs) {

    val glass = GlassSurface(this)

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

    val glass = GlassSurface(this)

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
