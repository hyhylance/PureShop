package io.github.huyang.taocoinx.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import io.github.huyang.taocoinx.ui.glass.GlassBackdropView;
import io.github.huyang.taocoinx.ui.glass.GlassBarMotion;

/**
 * Interactive preview card inside Bottom Bar Settings dialog (PureDuPan style).
 * Renders a real GlassBackdropView (AGSL refraction + blur + rim highlight on API 33+) over
 * colorful simulated product cards; tapping or dragging the selected capsule switches tabs live.
 */
public final class FloatingBarPreview extends FrameLayout {
    private final float density;
    private final int previewHeight;
    private final int sideRoom;
    private final Rect visibleArea = new Rect();
    private final SampleFeed sample;
    private final FrameLayout bar;
    private final LinearLayout tabs;
    private final GlassBackdropView glass;
    private final FloatingTabGesture gesture;

    private FloatingBarStyle style;
    private boolean pending = false;
    private boolean handlingTouch = false;
    private View selected;
    private final Runnable redraw = this::renderStyle;

    public FloatingBarPreview(Context ctx, FloatingBarStyle initial) {
        super(ctx);
        this.density = getResources().getDisplayMetrics().density;
        this.style = initial;
        this.previewHeight = dp(104);
        this.sideRoom = dp(10);

        UiStyle.Tokens tokens = UiStyle.tokens(ctx);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(tokens.surfaceRaised);
        bg.setCornerRadius(12f * density);
        bg.setStroke(Math.max(1, dp(1)), tokens.divider);
        setBackground(bg);
        setClipChildren(false);
        setClipToPadding(false);
        setClipToOutline(true);

        LinearLayout.LayoutParams selfLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, previewHeight);
        selfLp.topMargin = dp(4);
        selfLp.bottomMargin = dp(4);
        setLayoutParams(selfLp);

        sample = new SampleFeed(ctx, tokens);
        addView(sample, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        bar = new FrameLayout(ctx);
        bar.setClipChildren(false);
        bar.setClipToPadding(false);
        addView(bar, new LayoutParams(LayoutParams.MATCH_PARENT, scaledDp(initial.heightDp),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));

        tabs = new LinearLayout(ctx);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        tabs.setClipChildren(false);
        tabs.setClipToPadding(false);
        bar.addView(tabs, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        addTab("首页", tokens);
        addTab("消息", tokens);
        addTab("购物车", tokens);
        addTab("我的淘宝", tokens);

        glass = new GlassBackdropView(ctx, tabs);
        bar.addView(glass, 0, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        gesture = new FloatingTabGesture(tabs, glass);
        gesture.setHapticsEnabled(initial.haptics);
        bar.addView(gesture, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        glass.setSource(sample);

        tabs.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> configureGlass());
        selectTab(tabs.getChildAt(0));
    }

    private void addTab(String label, UiStyle.Tokens tokens) {
        TextView tv = new TextView(getContext());
        tv.setText(label);
        tv.setTextSize(11f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setIncludeFontPadding(false);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setTextColor(tokens.textPrimary);
        tv.setOnClickListener(this::selectTab);
        tabs.addView(tv, new LinearLayout.LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));
    }

    private void selectTab(View v) {
        if (v == null) return;
        selected = v;
        UiStyle.Tokens tokens = UiStyle.tokens(getContext());
        for (int i = 0; i < tabs.getChildCount(); i++) {
            View c = tabs.getChildAt(i);
            boolean sel = c == v;
            c.setSelected(sel);
            if (c instanceof TextView) {
                ((TextView) c).setTextColor(sel ? tokens.accent : tokens.textPrimary);
            }
        }
        gesture.select(v);
    }

    private void configureGlass() {
        if (tabs.getWidth() <= 0 || tabs.getHeight() <= 0) return;
        UiStyle.Tokens tokens = UiStyle.tokens(getContext());
        glass.configure(tabs.getWidth(), tabs.getHeight(), style, tokens.night);
        float edge = 4f * density;
        glass.motion.setSelectionViewport(-bar.getLeft() + edge, getWidth() - bar.getLeft() - edge);
        LayoutParams lp = (LayoutParams) glass.getLayoutParams();
        int m = -glass.getHalo();
        if (lp.leftMargin != m) {
            lp.setMargins(m, m, m, m);
            glass.setLayoutParams(lp);
        }
        gesture.select(selected);
    }

    public void update(FloatingBarStyle next) {
        this.style = next;
        gesture.setHapticsEnabled(next.haptics);
        if (pending) return;
        pending = true;
        postOnAnimation(redraw);
    }

    private void renderStyle() {
        pending = false;
        sizeBar();
        configureGlass();
    }

    private void sizeBar() {
        if (getWidth() <= 0) return;
        int targetW = Math.max(1, (getWidth() - 2 * sideRoom)) * style.widthPct / 100;
        int targetH = scaledDp(style.heightDp);
        float inset = FloatingBarStyle.capsuleInset(targetH, density, style.capsuleScale());
        float lifted = (targetH - 2f * inset) * GlassBarMotion.MAX_SCALE_Y;
        int room = Math.max(dp(8), Math.round((lifted - targetH) * 0.5f) + dp(1));
        int travel = Math.max(0, previewHeight - targetH - 2 * room);
        int gap = room + Math.round(travel * style.gapDp / (float) FloatingBarStyle.Slider.GAP.max);
        LayoutParams lp = (LayoutParams) bar.getLayoutParams();
        if (lp.width != targetW || lp.height != targetH || lp.bottomMargin != gap) {
            lp.width = targetW;
            lp.height = targetH;
            lp.bottomMargin = gap;
            bar.setLayoutParams(lp);
        }
    }

    public void updateViewport() {
        glass.setActive(bar.getLocalVisibleRect(visibleArea));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sizeBar();
        configureGlass();
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        updateViewport();
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        boolean handled = super.dispatchTouchEvent(ev);
        int act = ev.getActionMasked();
        if (act == MotionEvent.ACTION_DOWN && handled) {
            handlingTouch = true;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
            if (handlingTouch) {
                handlingTouch = false;
                if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        return handled;
    }

    public void close() {
        removeCallbacks(redraw);
        gesture.close();
        glass.close();
    }

    private int dp(int v) { return Math.round(v * density); }
    private int scaledDp(int v) { return Math.round(v * density * 0.78f); }

    private static final class SampleFeed extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float d;
        private final int titleColor;
        private final int subColor;

        SampleFeed(Context ctx, UiStyle.Tokens tokens) {
            super(ctx);
            this.d = getResources().getDisplayMetrics().density;
            this.titleColor = tokens.textMuted;
            this.subColor = tokens.divider;
            setBackgroundColor(tokens.surfaceRaised);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            float pad = 12f * d;
            float gap = 8f * d;
            float cardW = (w - pad * 2f - gap * 2f) / 3f;
            int[] swatches = {0xFFFFA726, 0xFF42A5F5, 0xFF26A69A};
            int[] accents = {0xFFFFE082, 0xFFBBDEFB, 0xFFB2DFDB};
            for (int row = 0; row < 2; row++) {
                float y = 8f * d + row * 50f * d;
                for (int col = 0; col < 3; col++) {
                    float x = pad + col * (cardW + gap);
                    paint.setColor(row == 0 ? swatches[col] : accents[col]);
                    canvas.drawRoundRect(x, y, x + cardW, y + 28f * d, 7f * d, 7f * d, paint);
                    paint.setColor(titleColor);
                    canvas.drawRoundRect(x, y + 32f * d, x + cardW * 0.78f, y + 38f * d, 3f * d, 3f * d, paint);
                    paint.setColor(subColor);
                    canvas.drawRoundRect(x, y + 41f * d, x + cardW * 0.52f, y + 46f * d, 3f * d, 3f * d, paint);
                }
            }
        }
    }
}
