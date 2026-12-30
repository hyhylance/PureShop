package io.github.huyang.pureshop.core;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.TextView;
import io.github.huyang.pureshop.ui.SettingsDialogs;
import io.github.huyang.pureshop.ui.UiStyle;

import java.util.WeakHashMap;

/**
 * In-app draggable floating pill attached to Activity decorView (no overlay permission needed).
 * Supports PureDuPan-style frosted liquid-glass pill look and opens SettingsDialogs.showMain().
 */
public final class FloatingEntry {
    private static final WeakHashMap<Activity, View> ATTACHED = new WeakHashMap<>();
    private static final String TAG_VIEW = "pureshop_float_pill";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private FloatingEntry() {}

    public static void attach(Activity act) {
        if (act == null || act.isFinishing()) return;
        if (!PrefsStore.getBool(act, State.KEY_FLOAT_ENABLED, true)) {
            detach(act);
            return;
        }
        MAIN.post(() -> {
            try {
                if (act.isFinishing()) return;
                View decor = act.getWindow() != null ? act.getWindow().getDecorView() : null;
                if (!(decor instanceof ViewGroup)) return;
                ViewGroup root = (ViewGroup) decor;
                View existing = root.findViewWithTag(TAG_VIEW);
                if (existing instanceof TextView) {
                    TextView tv = (TextView) existing;
                    applyPillStyle(act, tv);
                    tv.setVisibility(View.VISIBLE);
                    tv.setAlpha(1f);
                    tv.setScaleX(1f);
                    tv.setScaleY(1f);
                    tv.setTranslationZ(dp(act, 60));
                    tv.bringToFront();
                    ATTACHED.put(act, tv);
                    positionView(act, root, tv);
                    return;
                }
                TextView pill = buildPill(act);
                pill.setTranslationZ(dp(act, 60));
                int sizePx = dp(act, 44);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(sizePx, sizePx);
                lp.gravity = Gravity.TOP | Gravity.START;
                root.addView(pill, lp);
                pill.bringToFront();
                ATTACHED.put(act, pill);
                positionView(act, root, pill);
            } catch (Throwable ignored) {
            }
        });
    }

    public static void detach(Activity act) {
        if (act == null) return;
        MAIN.post(() -> {
            try {
                View v = ATTACHED.remove(act);
                if (v != null && v.getParent() instanceof ViewGroup) {
                    ((ViewGroup) v.getParent()).removeView(v);
                }
            } catch (Throwable ignored) {
            }
        });
    }

    public static void refreshStyle(Activity act) {
        if (act == null) return;
        MAIN.post(() -> {
            try {
                View v = ATTACHED.get(act);
                if (v instanceof TextView) applyPillStyle(act, (TextView) v);
            } catch (Throwable ignored) {
            }
        });
    }

    private static void applyPillStyle(Activity act, TextView tv) {
        boolean debugOn = State.captureEnabled.get();
        boolean glass = PrefsStore.getBool(act, State.KEY_FLOAT_GLASS, true);
        boolean night = UiStyle.isNight(act);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        if (glass) {
            if (debugOn) {
                bg.setColors(new int[]{0xD064B5F6, 0xCC1976D2});
                bg.setStroke(dp(act, 1), 0xCCFFFFFF);
                tv.setTextColor(Color.WHITE);
            } else if (night) {
                bg.setColors(new int[]{0xB82C303A, 0xA81E2129});
                bg.setStroke(dp(act, 1), 0x66FFFFFF);
                tv.setTextColor(0xFF7FB0FF);
            } else {
                bg.setColors(new int[]{0xCCF8FAFF, 0xB8E6EEFF});
                bg.setStroke(dp(act, 1), 0xE6FFFFFF);
                tv.setTextColor(0xFF2B6EF2);
            }
            tv.setElevation(dp(act, 8));
        } else {
            if (debugOn) {
                bg.setColors(new int[]{0xFF64B5F6, 0xFF1976D2});
                tv.setTextColor(Color.WHITE);
            } else {
                bg.setColors(new int[]{0xFF7BA7FA, 0xFF4C87F7});
                tv.setTextColor(Color.WHITE);
            }
            bg.setStroke(dp(act, 2), Color.WHITE);
            tv.setElevation(dp(act, 6));
        }
        tv.setBackground(bg);
    }

    private static void positionView(Activity act, ViewGroup root, View v) {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int maxW = root != null && root.getWidth() > 0 ? root.getWidth() : dm.widthPixels;
        int maxH = root != null && root.getHeight() > 0 ? root.getHeight() : dm.heightPixels;
        if (maxW <= 0 || maxH <= 0) return;
        float rx = PrefsStore.getFloat(act, State.KEY_FLOAT_X, 0.86f);
        float ry = PrefsStore.getFloat(act, State.KEY_FLOAT_Y, 0.36f);
        if (Float.isNaN(rx) || Float.isInfinite(rx)) rx = 0.86f;
        if (Float.isNaN(ry) || Float.isInfinite(ry)) ry = 0.36f;
        int size = dp(act, 44);
        float x = Math.max(0f, Math.min(maxW - size, rx * maxW));
        float y = Math.max(dp(act, 40), Math.min(maxH - size - dp(act, 40), ry * maxH));
        v.setX(x);
        v.setY(y);
    }

    private static TextView buildPill(Activity act) {
        TextView tv = new TextView(act);
        tv.setTag(TAG_VIEW);
        tv.setText(State.currentHost.pillText);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        applyPillStyle(act, tv);

        final float[] down = new float[4];
        final boolean[] moved = new boolean[1];
        tv.setOnTouchListener((v, ev) -> {
            DisplayMetrics dm = act.getResources().getDisplayMetrics();
            int size = v.getWidth() > 0 ? v.getWidth() : dp(act, 44);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    down[0] = ev.getRawX();
                    down[1] = ev.getRawY();
                    down[2] = v.getX();
                    down[3] = v.getY();
                    moved[0] = false;
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = ev.getRawX() - down[0];
                    float dy = ev.getRawY() - down[1];
                    if (Math.abs(dx) > dp(act, 6) || Math.abs(dy) > dp(act, 6)) moved[0] = true;
                    float nx = Math.max(0f, Math.min(dm.widthPixels - size, down[2] + dx));
                    float ny = Math.max(dp(act, 30), Math.min(dm.heightPixels - size - dp(act, 30), down[3] + dy));
                    v.setX(nx);
                    v.setY(ny);
                    return true;
                case MotionEvent.ACTION_UP:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                    if (moved[0]) {
                        PrefsStore.putFloat(act, State.KEY_FLOAT_X, v.getX() / Math.max(1f, dm.widthPixels));
                        PrefsStore.putFloat(act, State.KEY_FLOAT_Y, v.getY() / Math.max(1f, dm.heightPixels));
                    } else {
                        showPanel(act);
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                    return true;
                default:
                    return false;
            }
        });
        return tv;
    }

    public static void showPanel(Activity act) {
        SettingsDialogs.showMain(act);
    }

    private static int dp(Context ctx, int dp) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp, ctx.getResources().getDisplayMetrics()));
    }
}
