package com.videodl.app

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout

/** Conteúdo que fica "atrás" do vidro. Avisa a barra só quando algo nele muda. */
class BackdropFrame @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : FrameLayout(context, attrs) {

    var onContentChanged: (() -> Unit)? = null

    /** Só o fundo (AuroraDrawable) mudou; os cards de vidro se redesenham por aqui. */
    var onBackgroundChanged: (() -> Unit)? = null

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        onContentChanged?.invoke()
    }

    /** O fundo animado (AuroraDrawable) não é um filho, então avisa por aqui. */
    override fun invalidateDrawable(drawable: Drawable) {
        super.invalidateDrawable(drawable)
        onContentChanged?.invoke()
        onBackgroundChanged?.invoke()
    }
}
