package com.videodl.app

import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.CircularProgressIndicatorSpec
import com.google.android.material.progressindicator.IndeterminateDrawable

private class Idle(val text: CharSequence, val icon: android.graphics.drawable.Drawable?)

/** Troca o texto e o ícone por um spinner enquanto a ação roda; depois restaura. */
fun MaterialButton.setBusy(busy: Boolean, label: Int = 0) {
    val saved = tag as? Idle
    if (busy) {
        if (saved == null) tag = Idle(text, icon)
        val spec = CircularProgressIndicatorSpec(context, null).apply {
            indicatorSize = (18 * resources.displayMetrics.density).toInt()
            indicatorInset = 0
            trackThickness = (2 * resources.displayMetrics.density).toInt()
        }
        icon = IndeterminateDrawable.createCircularDrawable(context, spec)
        setText(label)
    } else if (saved != null) {
        text = saved.text
        icon = saved.icon
        tag = null
    }
    isEnabled = !busy
}

/** Mostra um texto de confirmação por 2 segundos. */
fun MaterialButton.flash(label: Int) {
    val before = text
    setText(label)
    postDelayed({ if (tag == null) text = before }, 2000)
}
