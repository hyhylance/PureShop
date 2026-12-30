package io.github.huyang.pureshop.ui;

import android.content.Context;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;

/**
 * Floating liquid-glass bottom bar parameters, matching PureDuPan defaults & bounds.
 */
public final class FloatingBarStyle {
    public enum Slider {
        WIDTH(State.KEY_FLOATING_BAR_WIDTH, 70, 100, 90, "%"),
        HEIGHT(State.KEY_FLOATING_BAR_HEIGHT, 48, 68, 58, " dp"),
        GAP(State.KEY_FLOATING_BAR_GAP, 0, 56, 20, " dp"),
        CAPSULE(State.KEY_FLOATING_BAR_CAPSULE, 75, 125, 100, "%"),
        BLUR(State.KEY_FLOATING_BAR_BLUR, 0, 14, 7, " dp"),
        REFRACTION(State.KEY_FLOATING_BAR_REFRACTION, 0, 200, 100, "%"),
        TINT(State.KEY_FLOATING_BAR_TINT, 0, 100, 50, "%"),
        HIGHLIGHT(State.KEY_FLOATING_BAR_HIGHLIGHT, 0, 200, 100, "%"),
        SHADOW(State.KEY_FLOATING_BAR_SHADOW, 0, 200, 100, "%"),
        SPEED(State.KEY_FLOATING_BAR_SPEED, 25, 175, 100, "%"),
        DRAG(State.KEY_FLOATING_BAR_DRAG, 0, 200, 100, "%");

        public final String key;
        public final int min;
        public final int max;
        public final int initial;
        public final String unit;

        Slider(String key, int min, int max, int initial, String unit) {
            this.key = key;
            this.min = min;
            this.max = max;
            this.initial = initial;
            this.unit = unit;
        }

        public int clamp(int v) {
            return Math.max(min, Math.min(max, v));
        }
    }

    public enum Toggle {
        TILT(State.KEY_FLOATING_BAR_TILT, true),
        PRESS(State.KEY_FLOATING_BAR_PRESS, true),
        HAPTICS(State.KEY_FLOATING_BAR_HAPTICS, true);

        public final String key;
        public final boolean initial;

        Toggle(String key, boolean initial) {
            this.key = key;
            this.initial = initial;
        }
    }

    public final int widthPct;
    public final int heightDp;
    public final int gapDp;
    public final int capsulePct;
    public final int blurDp;
    public final int refractionPct;
    public final int tintPct;
    public final int highlightPct;
    public final int shadowPct;
    public final int speedPct;
    public final int dragPct;
    public final boolean tilt;
    public final boolean press;
    public final boolean haptics;

    public FloatingBarStyle(
        int widthPct, int heightDp, int gapDp, int capsulePct,
        int blurDp, int refractionPct, int tintPct, int highlightPct, int shadowPct,
        int speedPct, int dragPct, boolean tilt, boolean press, boolean haptics
    ) {
        this.widthPct = widthPct;
        this.heightDp = heightDp;
        this.gapDp = gapDp;
        this.capsulePct = capsulePct;
        this.blurDp = blurDp;
        this.refractionPct = refractionPct;
        this.tintPct = tintPct;
        this.highlightPct = highlightPct;
        this.shadowPct = shadowPct;
        this.speedPct = speedPct;
        this.dragPct = dragPct;
        this.tilt = tilt;
        this.press = press;
        this.haptics = haptics;
    }

    public static FloatingBarStyle defaults() {
        return new FloatingBarStyle(90, 58, 20, 100, 7, 100, 50, 100, 100, 100, 100, true, true, true);
    }

    public static FloatingBarStyle read(Context ctx) {
        return new FloatingBarStyle(
            Slider.WIDTH.clamp(PrefsStore.getInt(ctx, Slider.WIDTH.key, Slider.WIDTH.initial)),
            Slider.HEIGHT.clamp(PrefsStore.getInt(ctx, Slider.HEIGHT.key, Slider.HEIGHT.initial)),
            Slider.GAP.clamp(PrefsStore.getInt(ctx, Slider.GAP.key, Slider.GAP.initial)),
            Slider.CAPSULE.clamp(PrefsStore.getInt(ctx, Slider.CAPSULE.key, Slider.CAPSULE.initial)),
            Slider.BLUR.clamp(PrefsStore.getInt(ctx, Slider.BLUR.key, Slider.BLUR.initial)),
            Slider.REFRACTION.clamp(PrefsStore.getInt(ctx, Slider.REFRACTION.key, Slider.REFRACTION.initial)),
            Slider.TINT.clamp(PrefsStore.getInt(ctx, Slider.TINT.key, Slider.TINT.initial)),
            Slider.HIGHLIGHT.clamp(PrefsStore.getInt(ctx, Slider.HIGHLIGHT.key, Slider.HIGHLIGHT.initial)),
            Slider.SHADOW.clamp(PrefsStore.getInt(ctx, Slider.SHADOW.key, Slider.SHADOW.initial)),
            Slider.SPEED.clamp(PrefsStore.getInt(ctx, Slider.SPEED.key, Slider.SPEED.initial)),
            Slider.DRAG.clamp(PrefsStore.getInt(ctx, Slider.DRAG.key, Slider.DRAG.initial)),
            PrefsStore.getBool(ctx, Toggle.TILT.key, Toggle.TILT.initial),
            PrefsStore.getBool(ctx, Toggle.PRESS.key, Toggle.PRESS.initial),
            PrefsStore.getBool(ctx, Toggle.HAPTICS.key, Toggle.HAPTICS.initial)
        );
    }

    public int get(Slider s) {
        switch (s) {
            case WIDTH: return widthPct;
            case HEIGHT: return heightDp;
            case GAP: return gapDp;
            case CAPSULE: return capsulePct;
            case BLUR: return blurDp;
            case REFRACTION: return refractionPct;
            case TINT: return tintPct;
            case HIGHLIGHT: return highlightPct;
            case SHADOW: return shadowPct;
            case SPEED: return speedPct;
            case DRAG: return dragPct;
            default: return s.initial;
        }
    }

    public boolean get(Toggle t) {
        switch (t) {
            case TILT: return tilt;
            case PRESS: return press;
            case HAPTICS: return haptics;
            default: return t.initial;
        }
    }

    public FloatingBarStyle withSlider(Slider s, int v) {
        int c = s.clamp(v);
        return new FloatingBarStyle(
            s == Slider.WIDTH ? c : widthPct,
            s == Slider.HEIGHT ? c : heightDp,
            s == Slider.GAP ? c : gapDp,
            s == Slider.CAPSULE ? c : capsulePct,
            s == Slider.BLUR ? c : blurDp,
            s == Slider.REFRACTION ? c : refractionPct,
            s == Slider.TINT ? c : tintPct,
            s == Slider.HIGHLIGHT ? c : highlightPct,
            s == Slider.SHADOW ? c : shadowPct,
            s == Slider.SPEED ? c : speedPct,
            s == Slider.DRAG ? c : dragPct,
            tilt, press, haptics
        );
    }

    public FloatingBarStyle withToggle(Toggle t, boolean v) {
        return new FloatingBarStyle(
            widthPct, heightDp, gapDp, capsulePct,
            blurDp, refractionPct, tintPct, highlightPct, shadowPct,
            speedPct, dragPct,
            t == Toggle.TILT ? v : tilt,
            t == Toggle.PRESS ? v : press,
            t == Toggle.HAPTICS ? v : haptics
        );
    }

    public static void resetPrefs(Context ctx) {
        for (Slider s : Slider.values()) PrefsStore.remove(ctx, s.key);
        for (Toggle t : Toggle.values()) PrefsStore.remove(ctx, t.key);
    }

    public float blurRadiusDp() { return blurDp * 1.4f; }
    public float refractionScale() { return refractionPct / 100f; }
    public float surfaceOpacity() { return tintPct / 100f; }
    public float highlightOpacity() { return highlightPct / 100f * 0.75f; }
    public float shadowScale() { return shadowPct / 100f; }
    public float dragStrength() { return dragPct / 100f; }
    public float capsuleScale() { return capsulePct / 100f; }
    public float clickSpeed() { return speedPct / 100f * 0.6f; }
    public boolean hasBlur() { return blurDp > 0; }
    public boolean hasRefraction() { return refractionPct > 0; }
    public boolean hasHighlight() { return highlightPct > 0; }
    public boolean hasShadow() { return shadowPct > 0; }
    public boolean tracksLight() { return hasHighlight() && tilt; }

    public static float capsuleInset(float span, float density, float scale) {
        float s = Math.max(0.75f, Math.min(1.25f, scale));
        float normal = Math.min(2.75f * density, span / 4f);
        if (s <= 1f) return normal + (span / 2f - normal) * (1f - s);
        return normal - (normal - Math.min(normal, 2f * density)) * (s - 1f) * 4f;
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof FloatingBarStyle)) return false;
        FloatingBarStyle b = (FloatingBarStyle) o;
        return widthPct == b.widthPct && heightDp == b.heightDp && gapDp == b.gapDp
            && capsulePct == b.capsulePct && blurDp == b.blurDp && refractionPct == b.refractionPct
            && tintPct == b.tintPct && highlightPct == b.highlightPct && shadowPct == b.shadowPct
            && speedPct == b.speedPct && dragPct == b.dragPct
            && tilt == b.tilt && press == b.press && haptics == b.haptics;
    }
}
