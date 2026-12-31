package io.github.pureshop.ui

import android.content.Context
import io.github.pureshop.core.PrefsStore
import io.github.pureshop.core.State
import kotlin.math.min

/**
 * Floating liquid-glass bottom bar parameters, matching PureDuPan defaults & bounds.
 */
data class FloatingBarStyle(
    @JvmField val widthPct: Int,
    @JvmField val heightDp: Int,
    @JvmField val gapDp: Int,
    @JvmField val capsulePct: Int,
    @JvmField val blurDp: Int,
    @JvmField val refractionPct: Int,
    @JvmField val tintPct: Int,
    @JvmField val highlightPct: Int,
    @JvmField val shadowPct: Int,
    @JvmField val speedPct: Int,
    @JvmField val dragPct: Int,
    @JvmField val tilt: Boolean,
    @JvmField val press: Boolean,
    @JvmField val haptics: Boolean
) {
    enum class Slider(
        @JvmField val key: String,
        @JvmField val min: Int,
        @JvmField val max: Int,
        @JvmField val initial: Int,
        @JvmField val unit: String
    ) {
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

        fun clamp(v: Int): Int = v.coerceIn(min, max)
    }

    enum class Toggle(
        @JvmField val key: String,
        @JvmField val initial: Boolean
    ) {
        TILT(State.KEY_FLOATING_BAR_TILT, true),
        PRESS(State.KEY_FLOATING_BAR_PRESS, true),
        HAPTICS(State.KEY_FLOATING_BAR_HAPTICS, true)
    }

    fun get(s: Slider): Int = when (s) {
        Slider.WIDTH -> widthPct
        Slider.HEIGHT -> heightDp
        Slider.GAP -> gapDp
        Slider.CAPSULE -> capsulePct
        Slider.BLUR -> blurDp
        Slider.REFRACTION -> refractionPct
        Slider.TINT -> tintPct
        Slider.HIGHLIGHT -> highlightPct
        Slider.SHADOW -> shadowPct
        Slider.SPEED -> speedPct
        Slider.DRAG -> dragPct
    }

    fun get(t: Toggle): Boolean = when (t) {
        Toggle.TILT -> tilt
        Toggle.PRESS -> press
        Toggle.HAPTICS -> haptics
    }

    fun withSlider(s: Slider, v: Int): FloatingBarStyle {
        val c = s.clamp(v)
        return copy(
            widthPct = if (s == Slider.WIDTH) c else widthPct,
            heightDp = if (s == Slider.HEIGHT) c else heightDp,
            gapDp = if (s == Slider.GAP) c else gapDp,
            capsulePct = if (s == Slider.CAPSULE) c else capsulePct,
            blurDp = if (s == Slider.BLUR) c else blurDp,
            refractionPct = if (s == Slider.REFRACTION) c else refractionPct,
            tintPct = if (s == Slider.TINT) c else tintPct,
            highlightPct = if (s == Slider.HIGHLIGHT) c else highlightPct,
            shadowPct = if (s == Slider.SHADOW) c else shadowPct,
            speedPct = if (s == Slider.SPEED) c else speedPct,
            dragPct = if (s == Slider.DRAG) c else dragPct
        )
    }

    fun withToggle(t: Toggle, v: Boolean): FloatingBarStyle = copy(
        tilt = if (t == Toggle.TILT) v else tilt,
        press = if (t == Toggle.PRESS) v else press,
        haptics = if (t == Toggle.HAPTICS) v else haptics
    )

    fun blurRadiusDp(): Float = blurDp * 1.4f
    fun refractionScale(): Float = refractionPct / 100f
    fun surfaceOpacity(): Float = tintPct / 100f
    fun highlightOpacity(): Float = highlightPct / 100f * 0.75f
    fun shadowScale(): Float = shadowPct / 100f
    fun dragStrength(): Float = dragPct / 100f
    fun capsuleScale(): Float = capsulePct / 100f
    fun clickSpeed(): Float = speedPct / 100f * 0.6f
    fun hasBlur(): Boolean = blurDp > 0
    fun hasRefraction(): Boolean = refractionPct > 0
    fun hasHighlight(): Boolean = highlightPct > 0
    fun hasShadow(): Boolean = shadowPct > 0
    fun tracksLight(): Boolean = hasHighlight() && tilt

    companion object {
        @JvmStatic
        fun defaults(): FloatingBarStyle =
            FloatingBarStyle(90, 58, 20, 100, 7, 100, 50, 100, 100, 100, 100, true, true, true)

        @JvmStatic
        fun read(ctx: Context): FloatingBarStyle = FloatingBarStyle(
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
        )

        @JvmStatic
        fun resetPrefs(ctx: Context) {
            for (s in Slider.entries) PrefsStore.remove(ctx, s.key)
            for (t in Toggle.entries) PrefsStore.remove(ctx, t.key)
        }

        @JvmStatic
        fun capsuleInset(span: Float, density: Float, scale: Float): Float {
            val s = scale.coerceIn(0.75f, 1.25f)
            val normal = min(2.75f * density, span / 4f)
            if (s <= 1f) return normal + (span / 2f - normal) * (1f - s)
            return normal - (normal - min(normal, 2f * density)) * (s - 1f) * 4f
        }
    }
}
