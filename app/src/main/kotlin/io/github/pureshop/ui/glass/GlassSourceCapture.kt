package io.github.pureshop.ui.glass

import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup

/**
 * Records a sibling View's display list via ViewGroup.drawChild so scroll/display-list bookkeeping
 * stays intact without reparenting or reading back bitmaps.
 */
class GlassSourceCapture(context: Context) : ViewGroup(context) {
    fun record(canvas: Canvas, source: View) {
        val save = canvas.save()
        try {
            canvas.translate(-source.x, -source.y)
            drawChild(canvas, source, source.drawingTime)
        } finally {
            canvas.restoreToCount(save)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {}
}
