package com.videodl.app

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ScrollView
import kotlin.math.abs

/**
 * ScrollView que SEMPRE deixa o dedo "esticar" a tela (efeito de overscroll do Android 12+),
 * mesmo quando o conteúdo cabe inteiro na tela e mesmo quando o arrasto começa em cima de um
 * item clicável (botão, rádio, linha de lista).
 *
 * O ScrollView padrão desiste de interceptar o toque quando não há o que rolar
 * (`getScrollY() == 0 && !canScrollVertically(1)`), então o arrasto nunca começa.
 * Aqui, se o dedo anda na vertical além do "touch slop", assumimos o gesto e entregamos
 * ao ScrollView um ACTION_DOWN sintético, para ele iniciar o arrasto e puxar o EdgeEffect.
 */
class StretchScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.scrollViewStyle
) : ScrollView(context, attrs, defStyleAttr) {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var forced = false

    init {
        overScrollMode = OVER_SCROLL_ALWAYS
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (super.onInterceptTouchEvent(ev)) return true

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                forced = false
            }
            MotionEvent.ACTION_MOVE -> if (!forced) {
                val dy = ev.y - downY
                val dx = ev.x - downX
                if (abs(dy) > slop && abs(dy) > abs(dx)) {
                    forced = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    // O super não viu o DOWN (ele só trata quando há o que rolar):
                    // simulamos um DOWN no ponto atual para o arrasto começar direito.
                    val down = MotionEvent.obtain(ev)
                    down.action = MotionEvent.ACTION_DOWN
                    super.onTouchEvent(down)
                    down.recycle()
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> forced = false
        }
        return false
    }
}
