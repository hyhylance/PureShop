package io.github.huyang.taocoinx.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * Smoothly dims the parent dialog card when a nested sub-dialog opens (PureDuPan style).
 */
public final class SettingsDialogShade {
    private static final long DURATION_MS = 280L;
    private static final float DIM_STRENGTH = 0.48f;
    private static final Map<View, Shade> SHADES = new HashMap<>();

    private SettingsDialogShade() {}

    public static void disposeForReload() {
        for (Shade s : new ArrayList<>(SHADES.values())) {
            s.dispose();
        }
        SHADES.clear();
    }

    public static void bind(Window parent, Window child) {
        if (parent == null || child == null || parent == child) return;
        final int targetAlpha = Math.max(0, Math.min(255,
            Math.round(child.getAttributes().dimAmount * DIM_STRENGTH * 255f)));
        child.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        child.getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            private Shade shade;

            @Override
            public void onViewAttachedToWindow(View view) {
                View root = parent.getDecorView();
                shade = SHADES.get(root);
                if (shade == null) {
                    shade = new Shade(root);
                    SHADES.put(root, shade);
                }
                shade.coverWith(view, targetAlpha);
            }

            @Override
            public void onViewDetachedFromWindow(View view) {
                if (shade != null) shade.uncover(view);
                view.removeOnAttachStateChangeListener(this);
            }
        });
    }

    private static final class Shade implements View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
        private final View root;
        private final InsetDrawable drawable;
        private View child;
        private int dimAlpha = 0;
        private Integer requestedAlpha = null;
        private ValueAnimator animator;

        Shade(View root) {
            this.root = root;
            UiStyle.Tokens tokens = UiStyle.tokens(root.getContext());
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(Color.BLACK);
            shape.setCornerRadius(tokens.cardCornerPx);
            this.drawable = new InsetDrawable(shape, tokens.dialogInsetPx);
            this.drawable.setAlpha(0);
            updateBounds();
            root.getOverlay().add(drawable);
            root.addOnAttachStateChangeListener(this);
            root.addOnLayoutChangeListener(this);
        }

        void coverWith(View view, int targetAlpha) {
            stopAnimation();
            if (child != null) child.removeOnLayoutChangeListener(this);
            child = view;
            dimAlpha = targetAlpha;
            requestedAlpha = null;
            view.addOnLayoutChangeListener(this);
            updateBounds();
        }

        void uncover(View view) {
            if (child != view) return;
            view.removeOnLayoutChangeListener(this);
            child = null;
            fadeTo(0, true);
        }

        private void updateBounds() {
            drawable.setBounds(0, 0, root.getWidth(), root.getHeight());
            if (child != null && child.getWidth() > 0 && child.getHeight() > 0) {
                int alpha = (child.getWidth() == root.getWidth() && child.getHeight() == root.getHeight())
                    ? 0 : dimAlpha;
                if (requestedAlpha == null || requestedAlpha != alpha) {
                    requestedAlpha = alpha;
                    fadeTo(alpha, false);
                }
            }
        }

        private void fadeTo(int alpha, boolean removeWhenDone) {
            stopAnimation();
            if (!root.isAttachedToWindow()) {
                remove();
                return;
            }
            if (drawable.getAlpha() == alpha) {
                if (removeWhenDone) remove();
                return;
            }
            animator = ValueAnimator.ofInt(drawable.getAlpha(), alpha);
            animator.setDuration(DURATION_MS);
            animator.addUpdateListener(v -> drawable.setAlpha((Integer) v.getAnimatedValue()));
            if (removeWhenDone) {
                animator.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        remove();
                    }
                });
            }
            animator.start();
        }

        private void stopAnimation() {
            if (animator != null) {
                animator.removeAllUpdateListeners();
                animator.removeAllListeners();
                animator.cancel();
                animator = null;
            }
        }

        void dispose() { remove(); }

        private void remove() {
            stopAnimation();
            if (child != null) {
                child.removeOnLayoutChangeListener(this);
                child = null;
            }
            root.getOverlay().remove(drawable);
            root.removeOnAttachStateChangeListener(this);
            root.removeOnLayoutChangeListener(this);
            if (SHADES.get(root) == this) SHADES.remove(root);
        }

        @Override public void onViewAttachedToWindow(View v) {}
        @Override public void onViewDetachedFromWindow(View v) { remove(); }
        @Override
        public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
            updateBounds();
        }
    }
}
