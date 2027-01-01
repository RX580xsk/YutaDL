package com.videodl.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.os.PowerManager
import android.os.SystemClock
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Fundo "Aurora" animado: os mesmos brilhos do bg_app.xml, mas flutuando devagar
 * (como no exemplo, bem visível), para o vidro da barra e da lupa desfocarem e refratarem
 * algo que se move.
 *
 * - Cada brilho oscila em volta de uma posição "casa" (sempre dentro da tela,
 *   sem deixar áreas vazias). No instante 0, na aba 0, as posições são
 *   idênticas ao bg_app.xml (fundo da janela), então não há "pulo" na abertura.
 * - Ao trocar de aba os brilhos deslizam de lado (parallax), junto com a lupa.
 * - O ciclo fecha sozinho (frequências inteiras), sem emenda.
 * - Atualiza a ~30 fps: o movimento é lento e a barra de vidro redesenha o
 *   fundo a cada quadro, então 30 fps poupa bateria sem diferença visível.
 * - Pausa quando o app sai da tela e fica estático no modo economia de bateria
 *   ou com animações desligadas.
 */
class AuroraDrawable(private val context: Context) : Drawable(), Animatable {

    /**
     * Um brilho. Posição e raio em fração da tela. O movimento é uma senoide
     * simétrica em volta da posição "casa" (assim ele nunca foge do quadro) e
     * [tabDepth] é o quanto ele desliza de lado ao trocar de aba (parallax).
     */
    private class Blob(
        val cx: Float, val cy: Float, val radius: Float,
        val rgb: Int, val alpha: Int,
        val ampX: Float, val ampY: Float,
        val freqX: Int, val freqY: Int,
        val tabDepth: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    }

    // As posições "casa" também estão no bg_app.xml (fundo da janela na abertura).
    // visual neutro: sem brilhos coloridos (e, sem eles, nada para animar)
    private val blobs = emptyList<Blob>()

    /** Aba atual (0..3), animada. Em 0 o fundo é idêntico ao do bg_app.xml. */
    private var tabPos = 0f
    private var tabAnim: ValueAnimator? = null

    private val basePaint = Paint()
    private var phase = 0f
    private var lastTick = 0L

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = CYCLE_MS
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { onTick(it.animatedFraction) }
    }

    private fun onTick(fraction: Float) {
        // sem View segurando o drawable (tela destruída): para de vez
        if (callback == null) {
            animator.cancel()
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now - lastTick < FRAME_MS) return
        lastTick = now
        phase = fraction
        invalidateSelf()
    }

    private fun canAnimate(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        return ValueAnimator.areAnimatorsEnabled() && !pm.isPowerSaveMode
    }

    // ---- ciclo de vida ----

    override fun start() {
        if (blobs.isEmpty()) return
        if (!canAnimate()) {
            if (animator.isStarted && !animator.isPaused) animator.pause()
            phase = 0f
            invalidateSelf()
            return
        }
        when {
            !animator.isStarted -> animator.start()
            animator.isPaused -> animator.resume()
        }
    }

    override fun stop() {
        if (animator.isStarted && !animator.isPaused) animator.pause()
    }

    override fun isRunning(): Boolean = animator.isStarted && !animator.isPaused

    /** A View chama isto quando a janela aparece/some: é o que pausa em segundo plano. */
    override fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        val changed = super.setVisible(visible, restart)
        if (visible) start() else stop()
        return changed
    }

    /**
     * Troca de aba: os brilhos deslizam de lado, cada um num ritmo (parallax),
     * junto com a lupa da barra. Com animações desligadas, só muda de posição.
     */
    fun setTab(index: Int, animate: Boolean) {
        tabAnim?.cancel()
        val to = index.toFloat()
        if (!animate || !canAnimate()) {
            tabPos = to
            invalidateSelf()
            return
        }
        tabAnim = ValueAnimator.ofFloat(tabPos, to).apply {
            duration = 750
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener {
                tabPos = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
    }

    /** Chame no onDestroy da Activity. */
    fun release() {
        tabAnim?.cancel()
        animator.cancel()
    }

    // ---- desenho ----

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return

        // base azul-petróleo quase preta (de cima para baixo), igual ao bg_app.xml
        basePaint.shader = RadialGradient(
            w / 2f, bounds.top.toFloat(), h * 0.6f,
            Palette.surface, Palette.surface,
            Shader.TileMode.CLAMP
        )

        // shaders centrados na origem; o movimento é só um translate no desenho
        val base = min(w, h)
        for (b in blobs) {
            val start = (b.alpha shl 24) or b.rgb
            val end = b.rgb // mesma cor com alpha 0 (evita borda cinzenta)
            b.paint.shader = RadialGradient(
                0f, 0f, b.radius * base, start, end, Shader.TileMode.CLAMP
            )
        }
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return

        canvas.drawRect(bounds, basePaint)

        val base = min(w, h)
        val twoPi = (2.0 * PI).toFloat()
        val tabShift = tabPos / 2f
        for (b in blobs) {
            val dx = b.ampX * sin(twoPi * b.freqX * phase) - b.tabDepth * tabShift
            val dy = b.ampY * sin(twoPi * b.freqY * phase)
            val x = bounds.left + (b.cx + dx) * w
            val y = bounds.top + (b.cy + dy) * h
            canvas.save()
            canvas.translate(x, y)
            canvas.drawCircle(0f, 0f, b.radius * base, b.paint)
            canvas.restore()
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Suppress("OVERRIDE_DEPRECATION")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    private companion object {
        /** Duração do ciclo completo; os brilhos dão 1, 2 ou 3 voltas nesse tempo. */
        const val CYCLE_MS = 26_000L
        const val FRAME_MS = 33L
    }
}
