package com.videodl.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/** Cápsula do item ativo da barra: tamanho e preenchimento constantes, só a posição anima. */
class GlassLens @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var backdrop: View? = null

    private val density = resources.displayMetrics.density
    // SCREEN: fica por cima dos itens, mas não cobre o ícone nem o texto
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = Color.argb(38, 255, 255, 255)
    }
    private val rect = RectF()

    private var restW = 0f
    private var restH = 0f
    private var anim: ValueAnimator? = null

    fun onBackdropChanged() {}

    fun setRest(w: Float, h: Float, @Suppress("UNUSED_PARAMETER") ext: Int) {
        restW = w
        restH = h
        invalidate()
    }

    fun snapTo(x: Float) {
        anim?.cancel()
        translationX = x
        invalidate()
    }

    // sem mexer em alpha: com alpha < 1 o modo SCREEN se perde e a cápsula cobre o texto
    fun animateTo(x: Float) {
        anim?.cancel()
        anim = ValueAnimator.ofFloat(translationX, x).apply {
            duration = 360
            interpolator = android.view.animation.PathInterpolator(0.4f, 0f, 0.2f, 1f)
            addUpdateListener { translationX = it.animatedValue as Float }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || restW <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        rect.set(cx - restW / 2f, cy - restH / 2f, cx + restW / 2f, cy + restH / 2f)
        val r = restH / 2f
        fillPaint.color = Palette.alpha(Palette.secondaryContainer, 190)
        canvas.drawRoundRect(rect, r, r, fillPaint)
        val inset = density / 2f
        rect.inset(inset, inset)
        canvas.drawRoundRect(rect, r - inset, r - inset, rimPaint)
    }
}
