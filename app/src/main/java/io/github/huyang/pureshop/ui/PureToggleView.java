package io.github.huyang.pureshop.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.widget.Checkable;

/**
 * Self-drawn Material 3 / iOS-style capsule toggle switch.
 * Completely independent of host app themes (fixes JD's 720dpi Switch showing tiny "开启/关闭" text).
 */
public final class PureToggleView extends View implements Checkable {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(PureToggleView view, boolean isChecked);
    }

    private final float density;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();

    private int colorTrackOn = 0xFF4C87F7;
    private int colorTrackOff = 0x33000000;
    private int colorStrokeOff = 0x22000000;
    private int colorThumbOn = Color.WHITE;
    private int colorThumbOff = Color.WHITE;

    private boolean checked = false;
    private float progress = 0f; // 0 = off, 1 = on
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public PureToggleView(Context ctx) {
        super(ctx);
        this.density = ctx.getResources().getDisplayMetrics().density;
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(Math.max(1f, 0.8f * density));
        shadowPaint.setColor(0x28000000);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> {
            if (isEnabled()) toggle();
        });
    }

    public void applyTokens(UiStyle.Tokens tokens) {
        this.colorTrackOn = tokens.accent;
        this.colorTrackOff = tokens.night ? 0x45FFFFFF : 0x2E000000;
        this.colorStrokeOff = tokens.night ? 0x33FFFFFF : 0x1A000000;
        this.colorThumbOn = Color.WHITE;
        this.colorThumbOff = tokens.night ? 0xFFEAECEF : Color.WHITE;
        invalidate();
    }

    public void setOnCheckedChangeListener(OnCheckedChangeListener l) {
        this.listener = l;
    }

    @Override
    public boolean isChecked() {
        return checked;
    }

    @Override
    public void toggle() {
        setChecked(!checked);
    }

    @Override
    public void setChecked(boolean newChecked) {
        setCheckedInternal(newChecked, true, true);
    }

    public void setCheckedSilent(boolean newChecked) {
        setCheckedInternal(newChecked, false, false);
    }

    private void setCheckedInternal(boolean newChecked, boolean animate, boolean notify) {
        boolean changed = (this.checked != newChecked);
        this.checked = newChecked;
        float target = newChecked ? 1f : 0f;
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (animate && isAttachedToWindow()) {
            animator = ValueAnimator.ofFloat(progress, target);
            animator.setDuration(190);
            animator.setInterpolator(new DecelerateInterpolator(1.6f));
            animator.addUpdateListener(a -> {
                progress = (Float) a.getAnimatedValue();
                invalidate();
            });
            animator.start();
        } else {
            progress = target;
            invalidate();
        }
        if (changed && notify && listener != null) {
            listener.onCheckedChanged(this, newChecked);
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = Math.round(46f * density);
        int h = Math.round(28f * density);
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float trackH = Math.min(h - 2f * density, 26f * density);
        float trackW = Math.min(w, 46f * density);
        float left = (w - trackW) * 0.5f;
        float top = (h - trackH) * 0.5f;
        float r = trackH * 0.5f;
        trackRect.set(left, top, left + trackW, top + trackH);

        trackPaint.setColor(blendColor(colorTrackOff, colorTrackOn, progress));
        canvas.drawRoundRect(trackRect, r, r, trackPaint);

        if (progress < 0.99f) {
            strokePaint.setColor(blendColor(colorStrokeOff, Color.TRANSPARENT, progress));
            canvas.drawRoundRect(trackRect, r, r, strokePaint);
        }

        float pad = 3f * density;
        float thumbR = r - pad;
        float cx = left + pad + thumbR + (trackW - (pad + thumbR) * 2f) * progress;
        float cy = top + r;

        canvas.drawCircle(cx, cy + 1.1f * density, thumbR + 0.2f * density, shadowPaint);
        thumbPaint.setColor(blendColor(colorThumbOff, colorThumbOn, progress));
        canvas.drawCircle(cx, cy, thumbR, thumbPaint);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        super.onDetachedFromWindow();
    }

    private static int blendColor(int c0, int c1, float t) {
        float k = Math.max(0f, Math.min(1f, t));
        int a = Math.round(Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * k);
        int r = Math.round(Color.red(c0) + (Color.red(c1) - Color.red(c0)) * k);
        int g = Math.round(Color.green(c0) + (Color.green(c1) - Color.green(c0)) * k);
        int b = Math.round(Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * k);
        return Color.argb(a, r, g, b);
    }
}
