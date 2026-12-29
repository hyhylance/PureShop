package io.github.huyang.taocoinx.ui.glass;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;

/**
 * Records a sibling View's display list via ViewGroup.drawChild so scroll/display-list bookkeeping
 * stays intact without reparenting or reading back bitmaps.
 */
public final class GlassSourceCapture extends ViewGroup {
    public GlassSourceCapture(Context context) {
        super(context);
    }

    public void record(Canvas canvas, View source) {
        int save = canvas.save();
        try {
            canvas.translate(-source.getX(), -source.getY());
            drawChild(canvas, source, source.getDrawingTime());
        } finally {
            canvas.restoreToCount(save);
        }
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {}
}
