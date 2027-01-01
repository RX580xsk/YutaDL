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
import android.os.Build
import android.os.PowerManager
import android.util.AttributeSet
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import androidx.annotation.RequiresApi

/**
 * Corpo da barra: vidro escuro e discreto (blur leve do que está atrás + borda
 * fina de luz). O "líquido" fica na GlassLens, que passeia por cima.
 * Sem blur (Android 10/11 ou economia de bateria): vidro escuro translúcido.
 * O fundo só é redesenhado quando o conteúdo atrás muda.
 */
class GlassNavBar @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var backdrop: View? = null

    private val density = resources.displayMetrics.density
    private val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 28, 28, 30) }
    private val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val rimRect = RectF()
    private val sheenRect = RectF()
    private var node: RenderNode? = null
    private var blurActive = false
    private val loc = IntArray(2)
    private val srcLoc = IntArray(2)
    private val blurPx = 24f * density

    init {
        setWillNotDraw(false)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, view.height / 2f)
            }
        }
        clipToOutline = true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refreshPowerState()
    }

    fun refreshPowerState() {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val active = Build.VERSION.SDK_INT >= 31 && !pm.isPowerSaveMode
        if (active != blurActive) {
            blurActive = active
            rebuildShaders()
            invalidate()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildShaders()
    }

    private fun rebuildShaders() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val white = { a: Int -> Color.argb(a, 255, 255, 255) }

        tintPaint.shader = if (blurActive) {
            LinearGradient(0f, 0f, 0f, h, intArrayOf(Palette.alpha(Palette.surfaceContainer, 0xBF), Palette.alpha(Palette.surfaceContainer, 0xBF)), null, Shader.TileMode.CLAMP)
        } else {
            LinearGradient(
                0f, 0f, 0f, h,
                intArrayOf(Palette.alpha(Palette.surfaceContainer, 238), Palette.alpha(Palette.surfaceContainer, 238)),
                null, Shader.TileMode.CLAMP
            )
        }

        val sInset = 6f * density
        sheenRect.set(sInset, 2f * density, w - sInset, h * 0.42f)
        sheenPaint.shader = LinearGradient(
            0f, 0f, 0f, sheenRect.bottom,
            intArrayOf(white(34), white(0)), null, Shader.TileMode.CLAMP
        )

        rimPaint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(androidx.core.graphics.ColorUtils.compositeColors(white(20), Palette.outlineVariant), Palette.outlineVariant, Palette.outlineVariant),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        val inset = rimPaint.strokeWidth / 2f
        rimRect.set(inset, inset, w - inset, h - inset)
    }

    override fun onDraw(canvas: Canvas) {
        if (blurActive && Build.VERSION.SDK_INT >= 31) {
            try {
                drawBackdrop(canvas)
            } catch (e: Throwable) {
                blurActive = false
                rebuildShaders()
            }
        }
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawRect(0f, 0f, w, h, tintPaint)
        val corner = h / 2f
        canvas.drawRoundRect(rimRect, corner, corner, rimPaint)
    }

    @RequiresApi(31)
    private fun drawBackdrop(canvas: Canvas) {
        val src = backdrop ?: return
        if (!canvas.isHardwareAccelerated || width == 0 || height == 0) return

        val n = node ?: RenderNode("glassBackdrop").also {
            val blur = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
            val sat = RenderEffect.createColorFilterEffect(
                ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.8f) })
            )
            it.setRenderEffect(RenderEffect.createChainEffect(sat, blur))
            node = it
        }

        getLocationInWindow(loc)
        src.getLocationInWindow(srcLoc)

        n.setPosition(0, 0, width, height)
        val rc = n.beginRecording(width, height)
        try {
            rc.translate((srcLoc[0] - loc[0]).toFloat(), (srcLoc[1] - loc[1]).toFloat())
            src.draw(rc)
        } finally {
            n.endRecording()
        }
        canvas.drawRenderNode(n)
    }
}
