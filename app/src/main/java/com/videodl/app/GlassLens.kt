package com.videodl.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.PowerManager
import android.util.AttributeSet
import android.util.Log
import android.view.View
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Indicador em forma de lente de vidro. Parada: pílula translúcida discreta
 * (custo zero). Na troca de aba: cresce, salta para fora da barra e funciona
 * como uma lupa de vidro: amplia o que está atrás (ícones e textos da barra),
 * entorta só a beirada, escurece de leve o miolo da borda e ganha brilho
 * especular de cima-esquerda, via AGSL (Android 13+). Em versões antigas
 * continua só a pílula de vidro.
 */
class GlassLens @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    var backdrop: View? = null

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rect = RectF()
    private val rimRect = RectF()
    private val loc = IntArray(2)
    private val srcLoc = IntArray(2)

    private var restW = 0f
    private var restH = 0f
    private var strength = 0f
    private var anim: ValueAnimator? = null
    private var refractionOk = true

    private var node: RenderNode? = null
    private var shader: RuntimeShader? = null

    fun setRest(w: Float, h: Float, @Suppress("UNUSED_PARAMETER") ext: Int) {
        restW = w
        restH = h
        invalidate()
    }

    fun snapTo(x: Float) {
        anim?.removeAllListeners()
        anim?.cancel()
        strength = 0f
        translationX = x
        invalidate()
    }

    fun animateTo(x: Float) {
        anim?.removeAllListeners()
        anim?.cancel()
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        refractionOk = Build.VERSION.SDK_INT >= 33 && !pm.isPowerSaveMode
        val from = translationX
        val overshoot = OvershootInterpolator(1.1f)
        anim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 560
            interpolator = LinearInterpolator()
            addUpdateListener {
                val p = it.animatedValue as Float
                translationX = from + (x - from) * overshoot.getInterpolation(p)
                // sobe rápido, mantém, desce no final
                strength = min(1f, sin(PI * p).toFloat() * 1.7f)
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    strength = 0f
                    translationX = x
                    invalidate()
                }
            })
            start()
        }
    }

    /** Chamado quando o conteúdo atrás muda; só redesenha se a lente estiver ativa. */
    fun onBackdropChanged() {
        if (strength > 0.02f) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || restW <= 0f) return

        val s = strength
        val halfW = restW / 2f * (1f + 0.30f * s)
        val halfH = restH / 2f * (1f + 0.36f * s)
        val cx = w / 2f
        val cy = h / 2f
        rect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        val r = min(halfW, halfH)

        var refracted = false
        if (s > 0.02f && refractionOk && Build.VERSION.SDK_INT >= 33) {
            try {
                refracted = drawRefraction(canvas, cx, cy, halfW, halfH, r, s)
            } catch (e: Throwable) {
                refractionOk = false
                Log.e("GlassLens", "refraction unavailable", e)
            }
        }

        val white = { a: Int -> Color.argb(a, 255, 255, 255) }
        fillPaint.shader = LinearGradient(
            0f, rect.top, 0f, rect.bottom,
            intArrayOf(white(if (refracted) 12 else 46), white(if (refracted) 3 else 20)),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, r, r, fillPaint)

        val sw = (1.1f + 0.5f * s) * density
        rimPaint.strokeWidth = sw
        rimPaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(white((100 + 95 * s).toInt()), white((18 + 14 * s).toInt()), white((72 + 85 * s).toInt())),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP
        )
        rimRect.set(rect.left + sw / 2f, rect.top + sw / 2f, rect.right - sw / 2f, rect.bottom - sw / 2f)
        canvas.drawRoundRect(rimRect, r - sw / 2f, r - sw / 2f, rimPaint)
    }

    @RequiresApi(33)
    private fun drawRefraction(
        canvas: Canvas, cx: Float, cy: Float, halfW: Float, halfH: Float, r: Float, s: Float
    ): Boolean {
        val src = backdrop ?: return false
        if (!canvas.isHardwareAccelerated) return false

        val n = node ?: RenderNode("lensBackdrop").also { node = it }
        val sh = shader ?: RuntimeShader(AGSL).also { shader = it }

        getLocationInWindow(loc)
        src.getLocationInWindow(srcLoc)

        sh.setFloatUniform("uCenter", cx, cy)
        sh.setFloatUniform("uHalf", halfW, halfH)
        sh.setFloatUniform("uRadius", r)
        sh.setFloatUniform("uStrength", s)
        sh.setFloatUniform("uDisp", 0.03f * s)
        sh.setFloatUniform("uMag", 1f + 0.22f * s)
        n.setRenderEffect(RenderEffect.createRuntimeShaderEffect(sh, "content"))

        n.setPosition(0, 0, width, height)
        val rc = n.beginRecording(width, height)
        try {
            rc.translate((srcLoc[0] - loc[0]).toFloat(), (srcLoc[1] - loc[1]).toFloat())
            src.draw(rc)
        } finally {
            n.endRecording()
        }
        canvas.drawRenderNode(n)
        return true
    }

    private companion object {
        const val AGSL = """
uniform shader content;
uniform float2 uCenter;
uniform float2 uHalf;
uniform float uRadius;
uniform float uStrength;
uniform float uDisp;
uniform float uMag;

float sdRR(float2 p, float2 b, float r) {
    float2 q = abs(p) - (b - float2(r, r));
    return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 fc) {
    float2 p = fc - uCenter;
    float d = sdRR(p, uHalf, uRadius);
    float aa = clamp(0.5 - d, 0.0, 1.0);
    if (aa <= 0.0) {
        return half4(0.0, 0.0, 0.0, 0.0);
    }

    float2 g = float2(
        sdRR(p + float2(1.0, 0.0), uHalf, uRadius) - sdRR(p - float2(1.0, 0.0), uHalf, uRadius),
        sdRR(p + float2(0.0, 1.0), uHalf, uRadius) - sdRR(p - float2(0.0, 1.0), uHalf, uRadius));
    float gl = length(g);
    float2 n = float2(0.0, 0.0);
    if (gl > 0.0001) {
        n = g / gl;
    }

    // faixa estreita na beirada: só ali o fundo entorta; o miolo é lupa limpa
    float band = min(uHalf.x, uHalf.y) * 0.45;
    float t = clamp(-d / band, 0.0, 1.0);
    float k = pow(1.0 - t, 3.6);

    float2 base = uCenter + p / uMag;
    float2 off = n * (k * band * 0.30 * uStrength);

    half cr = content.eval(base + off * (1.0 + uDisp)).r;
    half cg = content.eval(base + off).g;
    half cb = content.eval(base + off * (1.0 - uDisp)).b;
    half3 col = half3(cr, cg, cb);

    // espessura do vidro: borda interna levemente mais escura
    col = col * half(1.0 - 0.22 * k);

    // brilho especular: luz vinda de cima-esquerda, reflexo fraco no lado oposto
    float2 L = float2(0.55, 0.83);
    float nl = dot(n, L);
    float lit = clamp(0.35 - 0.65 * nl, 0.0, 1.0);
    float lit2 = clamp(nl, 0.0, 1.0) * 0.55;
    float spec = pow(1.0 - t, 5.0) * (lit + lit2) * 0.55 * uStrength;
    col = col + half3(half(spec + 0.045 * uStrength));
    col = saturate(col);

    half a = half(aa);
    return half4(col * a, a);
}
"""
    }
}
