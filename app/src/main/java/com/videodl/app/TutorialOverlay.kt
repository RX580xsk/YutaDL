package com.videodl.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

/** Um passo do tutorial. [tab] é a aba que aparece (desfocada) atrás do painel. */
data class TutorialStep(val art: () -> View, val title: String, val body: String, val tab: Int, val extra: (() -> View)? = null)

/**
 * Tutorial de primeira abertura: um painel de vidro escuro sobre a tela, com passos,
 * pontinhos de progresso e botões Pular / Próximo. Montado em código, sem XML.
 */
class TutorialOverlay(
    context: Context,
    private val steps: List<TutorialStep>,
    private val onStepShown: (Int) -> Unit,
    private val onFinished: () -> Unit
) : FrameLayout(context) {

    private val accent = Palette.secondaryContainer
    private val density = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).toInt()

    private val panel = LinearLayout(context)
    private val artView = FrameLayout(context)
    private val extraView = FrameLayout(context)
    private val titleView = TextView(context)
    private val bodyView = TextView(context)
    private val dotsRow = LinearLayout(context)
    private val counter = TextView(context)
    private val skipBtn = TextView(context)
    private val nextBtn = MaterialButton(context)
    private val dots = mutableListOf<View>()
    private var index = 0
    private var closing = false

    init {
        isClickable = true   // engole os toques: nada por trás reage
        isFocusable = true
        setBackgroundColor(Color.argb(179, 0, 0, 0))
        translationZ = 200f

        panel.orientation = LinearLayout.VERTICAL
        panel.gravity = Gravity.CENTER_HORIZONTAL
        panel.setPadding(dp(24), dp(28), dp(24), dp(20))
        panel.background = GradientDrawable().apply {
            setColor(Palette.alpha(Palette.surfaceContainerHigh, 0xF2))
            setStroke(dp(1), Palette.outlineVariant)
            cornerRadius = dp(24).toFloat()
        }
        addView(panel, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            marginStart = dp(24); marginEnd = dp(24)
        })

        // um pedaço da interface para cada passo
        artView.minimumHeight = dp(116)
        artView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        panel.addView(artView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        titleView.setTextColor(Palette.onSurface)
        titleView.textSize = 22f
        titleView.setTypeface(titleView.typeface, android.graphics.Typeface.BOLD)
        titleView.gravity = Gravity.CENTER
        panel.addView(titleView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(24) })

        bodyView.setTextColor(Palette.secondaryText)
        bodyView.textSize = 15f
        bodyView.gravity = Gravity.CENTER
        bodyView.setLineSpacing(dp(3).toFloat(), 1f)
        panel.addView(bodyView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(10) })

        extraView.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        panel.addView(extraView, LinearLayout.LayoutParams(-1, -2))

        dotsRow.orientation = LinearLayout.HORIZONTAL
        dotsRow.gravity = Gravity.CENTER
        steps.indices.forEach { _ ->
            val d = View(context)
            dots += d
            dotsRow.addView(d, LinearLayout.LayoutParams(dp(8), dp(8)).apply {
                marginStart = dp(4); marginEnd = dp(4)
            })
        }
        counter.textSize = 12f
        counter.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL))
        counter.setTextColor(Palette.onSurfaceVariant)
        dotsRow.addView(counter, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(12) })
        panel.addView(dotsRow, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) })

        val buttons = LinearLayout(context)
        buttons.orientation = LinearLayout.HORIZONTAL
        buttons.gravity = Gravity.CENTER_VERTICAL

        skipBtn.setText(R.string.tut_skip)
        skipBtn.setTextColor(Palette.secondaryText)
        skipBtn.textSize = 14f
        skipBtn.gravity = Gravity.CENTER_VERTICAL
        skipBtn.includeFontPadding = false
        skipBtn.translationY = density
        skipBtn.minHeight = dp(52)
        skipBtn.setPadding(dp(8), 0, dp(16), 0)
        skipBtn.setOnClickListener { finish() }
        buttons.addView(skipBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        nextBtn.backgroundTintList = ColorStateList.valueOf(accent)
        nextBtn.setTextColor(context.getColor(R.color.md_on_secondary_container))
        nextBtn.textSize = 16f
        nextBtn.cornerRadius = dp(999)
        nextBtn.isAllCaps = false
        nextBtn.minimumWidth = dp(150)
        nextBtn.setOnClickListener { next() }
        buttons.addView(nextBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(52)
        ))
        panel.addView(buttons, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) })
    }

    /** Aparece com fade e o painel "sobe" um pouco. */
    fun show() {
        alpha = 0f
        panel.translationY = dp(24).toFloat()
        bind(0)
        animate().alpha(1f).setDuration(240).start()
        panel.animate().translationY(0f).setDuration(320)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.6f)).start()
    }

    /** Volta um passo; no primeiro passo fecha. Usado pelo botão Voltar do sistema. */
    fun back() {
        if (index > 0) go(index - 1, -1) else finish()
    }

    private fun next() {
        if (index < steps.lastIndex) go(index + 1, 1) else finish()
    }

    private fun go(to: Int, dir: Int) {
        if (closing) return
        val group = listOf<View>(artView, titleView, bodyView, extraView)
        group.forEach {
            it.animate().alpha(0f).translationX(-dir * dp(22).toFloat()).setDuration(110).start()
        }
        postDelayed({
            bind(to)
            group.forEach {
                it.alpha = 0f
                it.translationX = dir * dp(22).toFloat()
                it.animate().alpha(1f).translationX(0f).setDuration(170).start()
            }
        }, 115)
    }

    private fun bind(i: Int) {
        index = i
        val s = steps[i]
        artView.removeAllViews()
        artView.addView(s.art(), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        extraView.removeAllViews()
        s.extra?.let { extraView.addView(it()) }
        // altura estável entre os passos de texto
        bodyView.minLines = if (s.extra == null) 3 else 0
        titleView.text = s.title
        bodyView.text = s.body
        val last = i == steps.lastIndex
        nextBtn.setText(if (last) R.string.tut_start else R.string.tut_next)
        skipBtn.visibility = if (last) View.INVISIBLE else View.VISIBLE
        counter.text = context.getString(R.string.tut_counter, i + 1, steps.size)
        counter.contentDescription = context.getString(R.string.tut_counter_cd, i + 1, steps.size)
        dots.forEachIndexed { n, d ->
            val on = n == i
            val target = if (on) dp(22) else dp(8)
            val from = d.layoutParams.width
            if (from != target) android.animation.ValueAnimator.ofInt(from, target).apply {
                duration = 200
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener {
                    d.layoutParams = d.layoutParams.apply { width = it.animatedValue as Int }
                }
                start()
            }
            d.background = GradientDrawable().apply {
                cornerRadius = dp(4).toFloat()
                setColor(if (on) context.getColor(R.color.md_primary_container) else Color.parseColor("#66FFFFFF"))
            }
        }
        onStepShown(s.tab)
    }

    private fun finish() {
        if (closing) return
        closing = true
        animate().alpha(0f).setDuration(200).withEndAction {
            (parent as? ViewGroup)?.removeView(this)
            onFinished()
        }.start()
    }
}
