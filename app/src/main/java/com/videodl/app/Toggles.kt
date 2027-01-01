package com.videodl.app

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.StateListDrawable

/** Radio e checkbox no estilo M3: aro de 2dp; miolo de 10dp ou check. */
fun toggleDrawable(density: Float, round: Boolean): Drawable = StateListDrawable().apply {
    addState(intArrayOf(android.R.attr.state_checked), Toggle(density, round, true))
    addState(intArrayOf(), Toggle(density, round, false))
    setEnterFadeDuration(150)
    setExitFadeDuration(150)
}

private class Toggle(val d: Float, val round: Boolean, val checked: Boolean) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var opacityValue = 255

    override fun getIntrinsicWidth() = (24 * d).toInt()
    override fun getIntrinsicHeight() = (24 * d).toInt()

    override fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(bounds.exactCenterX() - 12 * d, bounds.exactCenterY() - 12 * d)
        paint.color = if (checked) Palette.primary else Palette.outline
        paint.alpha = opacityValue
        paint.strokeWidth = 2 * d
        paint.style = if (checked && !round) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        if (round) canvas.drawCircle(12 * d, 12 * d, 9 * d, paint)
        else canvas.drawRoundRect(3 * d, 3 * d, 21 * d, 21 * d, 4 * d, 4 * d, paint)
        if (checked) {
            if (round) {
                paint.style = Paint.Style.FILL
                canvas.drawCircle(12 * d, 12 * d, 4 * d, paint)
            } else {
                paint.style = Paint.Style.STROKE
                paint.color = Palette.onPrimary
                paint.alpha = opacityValue
                canvas.drawPath(Path().apply {
                    moveTo(7 * d, 12 * d)
                    lineTo(10.5f * d, 15.5f * d)
                    lineTo(17 * d, 9 * d)
                }, paint)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) { opacityValue = alpha; invalidateSelf() }
    override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}
