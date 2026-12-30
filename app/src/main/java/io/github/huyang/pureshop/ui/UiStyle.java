package io.github.huyang.pureshop.ui;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.TextView;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * PureDuPan-inspired visual design tokens, vector icons, animations, and optional liquid-glass
 * dialog window styling (API 31+ cross-window blur + translucent luminous card border).
 */
public final class UiStyle {
    private static final float CARD_CORNER_DP = 22f;
    private static final float CARD_INSET_DP = 14f;

    public enum ActionIcon {
        SETTINGS,
        DELETE,
        REFRESH,
        RESET,
        EXPORT,
        IMAGE,
        COIN,
        INFO,
        SHIELD
    }

    public static final class Tokens {
        public final int dialogInsetPx;
        public final float cardCornerPx;
        public final boolean night;
        public final int surface;
        public final int surfaceAlt;
        public final int surfaceRaised;
        public final int textPrimary;
        public final int textSecondary;
        public final int textMuted;
        public final int divider;
        public final int accent;
        public final int accentSoft;
        public final int accentTrackOn;
        public final int accentTrackOff;
        public final int accentThumbOff;
        public final int danger;
        public final int warning;
        public final int success;
        public final int inputFill;
        public final int inputStroke;
        public final int glassSurface;
        public final int glassStroke;

        Tokens(
            int dialogInsetPx, float cardCornerPx, boolean night,
            int surface, int surfaceAlt, int surfaceRaised,
            int textPrimary, int textSecondary, int textMuted,
            int divider, int accent, int accentSoft,
            int accentTrackOn, int accentTrackOff, int accentThumbOff,
            int danger, int warning, int success,
            int inputFill, int inputStroke,
            int glassSurface, int glassStroke
        ) {
            this.dialogInsetPx = dialogInsetPx;
            this.cardCornerPx = cardCornerPx;
            this.night = night;
            this.surface = surface;
            this.surfaceAlt = surfaceAlt;
            this.surfaceRaised = surfaceRaised;
            this.textPrimary = textPrimary;
            this.textSecondary = textSecondary;
            this.textMuted = textMuted;
            this.divider = divider;
            this.accent = accent;
            this.accentSoft = accentSoft;
            this.accentTrackOn = accentTrackOn;
            this.accentTrackOff = accentTrackOff;
            this.accentThumbOff = accentThumbOff;
            this.danger = danger;
            this.warning = warning;
            this.success = success;
            this.inputFill = inputFill;
            this.inputStroke = inputStroke;
            this.glassSurface = glassSurface;
            this.glassStroke = glassStroke;
        }
    }

    private static final WeakHashMap<ValueAnimator, Boolean> VALUE_ANIMATORS = new WeakHashMap<>();
    private static final WeakHashMap<View, Boolean> ANIMATED_VIEWS = new WeakHashMap<>();

    private UiStyle() {}

    public static boolean isNight(Context ctx) {
        String mode = PrefsStore.getString(ctx, State.KEY_THEME_MODE, "system");
        if ("dark".equals(mode)) return true;
        if ("light".equals(mode)) return false;
        int mask = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mask == Configuration.UI_MODE_NIGHT_YES;
    }

    public static Tokens tokens(Context ctx) {
        float d = ctx.getResources().getDisplayMetrics().density;
        int inset = Math.round(CARD_INSET_DP * d);
        float corner = CARD_CORNER_DP * d;
        if (isNight(ctx)) {
            return new Tokens(
                inset, corner, true,
                0xFF17181B, 0xFF1D1F23, 0xFF22252A,
                0xFFECEDF0, 0xB8ECEDF0, 0x80ECEDF0,
                0x1FFFFFFF, 0xFF7FB0FF, 0x332D5BB3,
                0x807FB0FF, 0x55FFFFFF, 0xFFD8DBE1,
                0xFFFF6B6F, 0xFFF2B06B, 0xFF4FC38B,
                0xFF1D1F23, 0x557FB0FF,
                0xC81A1C21, 0x45FFFFFF
            );
        }
        return new Tokens(
            inset, corner, false,
            0xFFF5F6F8, 0xFFF4F6FA, 0xFFFAFBFD,
            0xFF14171C, 0xB3161A22, 0x73161A22,
            0x14000000, 0xFF4C87F7, 0xFFEAF2FF,
            0x704C87F7, 0x33000000, 0xFFFAFAFA,
            0xFFD53F43, 0xFFE08A3C, 0xFF2E9E6B,
            0xFFF7F9FC, 0x334C87F7,
            0xD6F7F8FC, 0xA8FFFFFF
        );
    }

    public static int dialogTheme(Context ctx) {
        return isNight(ctx)
            ? android.R.style.Theme_DeviceDefault_Dialog_Alert
            : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
    }

    public static boolean isDialogGlassEnabled(Context ctx) {
        return PrefsStore.getBool(ctx, State.KEY_DIALOG_GLASS, true);
    }

    public static void applyDialogCard(Window window, Tokens tokens) {
        if (window == null) return;
        Context ctx = window.getContext();
        float d = ctx.getResources().getDisplayMetrics().density;
        boolean useGlass = isDialogGlassEnabled(ctx);
        boolean blurSupported = false;
        if (useGlass && Build.VERSION.SDK_INT >= 31) {
            try {
                WindowManager wm = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
                blurSupported = wm != null && wm.isCrossWindowBlurEnabled();
            } catch (Throwable ignored) {
            }
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(tokens.cardCornerPx);
        if (useGlass) {
            bg.setColor(blurSupported ? tokens.glassSurface : withAlpha(tokens.surface, tokens.night ? 236 : 242));
            bg.setStroke(Math.max(1, Math.round(1.1f * d)), tokens.glassStroke);
            if (Build.VERSION.SDK_INT >= 31 && blurSupported) {
                try {
                    window.setBackgroundBlurRadius(Math.round(34 * d));
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    WindowManager.LayoutParams attrs = window.getAttributes();
                    attrs.setBlurBehindRadius(Math.round(18 * d));
                    window.setAttributes(attrs);
                } catch (Throwable ignored) {
                }
            }
        } else {
            bg.setColor(tokens.surface);
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    window.setBackgroundBlurRadius(0);
                    window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                } catch (Throwable ignored) {
                }
            }
        }
        window.setBackgroundDrawable(new InsetDrawable(bg, tokens.dialogInsetPx));
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)),
            Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int dp(Context ctx, float value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, ctx.getResources().getDisplayMetrics()));
    }

    public static void paintStatusBadge(TextView view, float density, Tokens tokens, boolean enabled) {
        view.setTextSize(12f);
        view.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        view.setIncludeFontPadding(false);
        view.setMinHeight(Math.round(28 * density));
        view.setGravity(android.view.Gravity.CENTER);
        view.setTextColor(enabled ? tokens.textPrimary : tokens.textMuted);
        int hp = Math.round(10 * density);
        int vp = Math.round(4 * density);
        view.setPadding(hp, vp, hp, vp);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(14f * density);
        bg.setColor(enabled ? tokens.surfaceAlt : tokens.surfaceRaised);
        bg.setStroke(Math.max(1, Math.round(density)), tokens.divider);
        view.setBackground(bg);
    }

    public static void paintActionButton(Button btn, float density, Tokens tokens, boolean enabled) {
        btn.setTextSize(13f);
        btn.setAllCaps(false);
        btn.setTextColor(enabled ? tokens.accent : tokens.textMuted);
        int hp = Math.round(10 * density);
        int vp = Math.round(4 * density);
        btn.setPadding(hp, vp, hp, vp);
        btn.setMinWidth(0);
        btn.setMinHeight(0);
        btn.setMinimumWidth(0);
        btn.setMinimumHeight(0);
        btn.setBackgroundColor(Color.TRANSPARENT);
    }

    public static void paintIconButton(ImageButton btn, float density, Tokens tokens, ActionIcon icon, boolean enabled, String desc) {
        int size = Math.round(42 * density);
        int pad = Math.round(10 * density);
        btn.setContentDescription(desc);
        if (Build.VERSION.SDK_INT >= 26) btn.setTooltipText(desc);
        btn.setEnabled(enabled);
        btn.setAlpha(enabled ? 1f : 0.42f);
        btn.setImageDrawable(new MaterialActionDrawable(icon, enabled ? tokens.accent : tokens.textMuted, density));
        btn.setBackgroundColor(Color.TRANSPARENT);
        btn.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        btn.setAdjustViewBounds(false);
        btn.setPadding(pad, pad, pad, pad);
        btn.setMinimumWidth(size);
        btn.setMinimumHeight(size);
    }

    public static void animateDialogEntry(View root, float density) {
        root.setAlpha(0f);
        root.setTranslationY(10f * density);
        ANIMATED_VIEWS.put(root, true);
        root.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220)
            .setInterpolator(new DecelerateInterpolator(1.2f))
            .start();
    }

    public static void animateBrandTagShimmer(View view) {
        view.setAlpha(0f);
        ANIMATED_VIEWS.put(view, true);
        view.animate()
            .alpha(1f)
            .setStartDelay(280)
            .setDuration(420)
            .setInterpolator(new DecelerateInterpolator())
            .start();
    }

    public static void animateSwitchPulse(View row, Tokens tokens) {
        ValueAnimator anim = ValueAnimator.ofArgb(Color.TRANSPARENT, tokens.accentSoft, Color.TRANSPARENT);
        anim.setDuration(360);
        anim.setInterpolator(new DecelerateInterpolator(1.5f));
        anim.addUpdateListener(v -> row.setBackgroundColor((Integer) v.getAnimatedValue()));
        VALUE_ANIMATORS.put(anim, true);
        anim.start();
    }

    public static void animateActionPress(View view) {
        view.animate().cancel();
        view.setScaleX(0.84f);
        view.setScaleY(0.84f);
        ANIMATED_VIEWS.put(view, true);
        view.animate()
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(180)
            .setInterpolator(new OvershootInterpolator(3.0f))
            .start();
    }

    public static void animateListItemsStagger(List<View> items, float density) {
        if (items == null || items.isEmpty()) return;
        PathInterpolator interp = new PathInterpolator(0.2f, 0f, 0f, 1f);
        for (int i = 0; i < items.size(); i++) {
            View v = items.get(i);
            v.setAlpha(0f);
            v.setTranslationY(8f * density);
            ANIMATED_VIEWS.put(v, true);
            v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(28L + i * 26L)
                .setDuration(180)
                .setInterpolator(interp)
                .start();
        }
    }

    public static void cancelAnimations() {
        List<ValueAnimator> anims = new ArrayList<>(VALUE_ANIMATORS.keySet());
        for (ValueAnimator a : anims) {
            if (a != null) {
                a.removeAllUpdateListeners();
                a.removeAllListeners();
                a.cancel();
            }
        }
        VALUE_ANIMATORS.clear();
        List<View> views = new ArrayList<>(ANIMATED_VIEWS.keySet());
        for (View v : views) {
            if (v != null) {
                v.animate().withStartAction(null).withEndAction(null)
                    .setListener(null).setUpdateListener(null).cancel();
            }
        }
        ANIMATED_VIEWS.clear();
    }

    public static final class MaterialActionDrawable extends Drawable {
        private final ActionIcon icon;
        private final int color;
        private final int sizePx;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path cogPath = createCogPath();
        private final RectF arcBounds = new RectF(4.7f, 4.7f, 19.3f, 19.3f);

        public MaterialActionDrawable(ActionIcon icon, int color, float density) {
            this.icon = icon;
            this.color = color;
            this.sizePx = Math.max(24, Math.round(22f * density));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        private void stroke(float w) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(w);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            int w = getBounds().width() > 0 ? getBounds().width() : getIntrinsicWidth();
            int h = getBounds().height() > 0 ? getBounds().height() : getIntrinsicHeight();
            float scale = Math.min(w, h) / 24f;
            float dx = getBounds().left + (w - 24f * scale) / 2f;
            float dy = getBounds().top + (h - 24f * scale) / 2f;

            canvas.save();
            canvas.translate(dx, dy);
            canvas.scale(scale, scale);
            paint.setColor(color);
            switch (icon) {
                case SETTINGS:
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(2f);
                    paint.setStrokeCap(Paint.Cap.SQUARE);
                    paint.setStrokeJoin(Paint.Join.MITER);
                    canvas.save();
                    canvas.scale(0.9f, 0.9f, 12f, 12f);
                    canvas.drawPath(cogPath, paint);
                    canvas.drawCircle(12f, 12f, 4f, paint);
                    canvas.restore();
                    break;
                case DELETE:
                    stroke(1.9f);
                    canvas.drawLine(4.8f, 6f, 19.2f, 6f, paint);
                    canvas.drawLine(9f, 3.9f, 15f, 3.9f, paint);
                    canvas.drawLine(7f, 8f, 7f, 19f, paint);
                    canvas.drawLine(17f, 8f, 17f, 19f, paint);
                    canvas.drawLine(7f, 19f, 17f, 19f, paint);
                    canvas.drawLine(10f, 9.6f, 10f, 17f, paint);
                    canvas.drawLine(14f, 9.6f, 14f, 17f, paint);
                    break;
                case REFRESH:
                    stroke(1.9f);
                    canvas.drawArc(arcBounds, 35f, 292f, false, paint);
                    Path arrow = new Path();
                    arrow.moveTo(18.2f, 4.2f);
                    arrow.lineTo(19.7f, 8.6f);
                    arrow.lineTo(15.1f, 8.2f);
                    canvas.drawPath(arrow, paint);
                    break;
                case RESET:
                    canvas.save();
                    canvas.scale(-1f, 1f, 12f, 12f);
                    stroke(1.9f);
                    canvas.drawArc(arcBounds, 35f, 292f, false, paint);
                    Path ar = new Path();
                    ar.moveTo(18.2f, 4.2f);
                    ar.lineTo(19.7f, 8.6f);
                    ar.lineTo(15.1f, 8.2f);
                    canvas.drawPath(ar, paint);
                    canvas.restore();
                    break;
                case EXPORT:
                    stroke(1.9f);
                    canvas.drawLine(12f, 3.9f, 12f, 14.5f, paint);
                    canvas.drawLine(7.5f, 10f, 12f, 14.5f, paint);
                    canvas.drawLine(16.5f, 10f, 12f, 14.5f, paint);
                    canvas.drawLine(4.8f, 15f, 4.8f, 19f, paint);
                    canvas.drawLine(4.8f, 19f, 19.2f, 19f, paint);
                    canvas.drawLine(19.2f, 19f, 19.2f, 15f, paint);
                    break;
                case IMAGE:
                    stroke(1.9f);
                    canvas.drawRoundRect(new RectF(3f, 4f, 21f, 20f), 2f, 2f, paint);
                    canvas.drawCircle(8f, 9f, 1.4f, paint);
                    Path p = new Path();
                    p.moveTo(4f, 18f);
                    p.lineTo(10f, 12f);
                    p.lineTo(14f, 16f);
                    p.lineTo(17f, 13f);
                    p.lineTo(20f, 16f);
                    canvas.drawPath(p, paint);
                    break;
                case COIN:
                    stroke(1.9f);
                    canvas.drawCircle(12f, 12f, 8.5f, paint);
                    canvas.drawRect(new RectF(9.3f, 9.3f, 14.7f, 14.7f), paint);
                    break;
                case SHIELD:
                    stroke(1.9f);
                    Path sh = new Path();
                    sh.moveTo(12f, 3f);
                    sh.lineTo(19f, 6f);
                    sh.lineTo(19f, 12f);
                    sh.quadTo(19f, 17.5f, 12f, 21f);
                    sh.quadTo(5f, 17.5f, 5f, 12f);
                    sh.lineTo(5f, 6f);
                    sh.close();
                    canvas.drawPath(sh, paint);
                    break;
                case INFO:
                default:
                    stroke(1.9f);
                    canvas.drawCircle(12f, 12f, 8.5f, paint);
                    canvas.drawLine(12f, 10.5f, 12f, 16f, paint);
                    canvas.drawCircle(12f, 7.6f, 0.7f, paint);
                    break;
            }
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); invalidateSelf(); }
        @SuppressWarnings("deprecation")
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }

        private static Path createCogPath() {
            Path p = new Path();
            double cx = 12.0, cy = 12.0;
            double inner = 8.4, outer = 11.4;
            int teeth = 8;
            for (int i = 0; i < teeth; i++) {
                double base = Math.PI * 2.0 * i / teeth;
                double[] angles = {base - 0.19, base - 0.10, base + 0.10, base + 0.19};
                double[] radii = {inner, outer, outer, inner};
                for (int j = 0; j < 4; j++) {
                    float x = (float) (cx + Math.cos(angles[j]) * radii[j]);
                    float y = (float) (cy + Math.sin(angles[j]) * radii[j]);
                    if (i == 0 && j == 0) p.moveTo(x, y);
                    else p.lineTo(x, y);
                }
            }
            p.close();
            return p;
        }
    }
}
