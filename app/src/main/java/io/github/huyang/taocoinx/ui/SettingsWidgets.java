package io.github.huyang.taocoinx.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Reusable PureDuPan-style layout builders: section headers, dividers, switch rows with gear/badge
 * slots, highlight selector strips, slider rows, and stable card-styled AlertDialog presentation.
 */
public final class SettingsWidgets {
    public interface BoolListener { void onChanged(boolean value); }
    public interface IntListener { void onChanged(int value); }
    public interface ValueFormatter { String format(int value); }
    public interface OptionListener<T> { void onSelected(T value); }

    private static final WeakHashMap<Window, Boolean> TRACKED_WINDOWS = new WeakHashMap<>();

    private SettingsWidgets() {}

    public static final class SliderHandle {
        public final LinearLayout row;
        public final SeekBar seekBar;
        private final int min;
        private final int max;
        private final TextView valueText;
        private final ValueFormatter formatter;
        private int value;
        private IntListener previewListener;
        private IntListener commitListener;
        private boolean dirty = false;

        SliderHandle(LinearLayout row, SeekBar seekBar, int min, int max, int initial, TextView valueText, ValueFormatter formatter) {
            this.row = row;
            this.seekBar = seekBar;
            this.min = min;
            this.max = max;
            this.value = initial;
            this.valueText = valueText;
            this.formatter = formatter;
        }

        public int getValue() { return value; }

        public void setPreview(IntListener l) { this.previewListener = l; }
        public void setOnCommit(IntListener l) { this.commitListener = l; }

        public void setValue(int v) {
            int clamped = Math.max(min, Math.min(max, v));
            this.value = clamped;
            this.valueText.setText(formatter.format(clamped));
            this.seekBar.setProgress(clamped - min);
            this.dirty = false;
        }

        void onProgress(int rawProgress, boolean fromUser) {
            int v = Math.max(min, Math.min(max, min + rawProgress));
            boolean changed = v != value;
            value = v;
            valueText.setText(formatter.format(v));
            seekBar.setContentDescription(formatter.format(v));
            if (fromUser && changed) {
                dirty = true;
                if (previewListener != null) previewListener.onChanged(v);
            }
        }

        public void flush() {
            if (dirty) {
                dirty = false;
                if (commitListener != null) commitListener.onChanged(value);
            }
        }
    }

    public static final class SwitchRowHandle {
        public final LinearLayout row;
        public final Switch sw;
        public final TextView badge;
        private boolean syncing = false;

        SwitchRowHandle(LinearLayout row, Switch sw, TextView badge) {
            this.row = row;
            this.sw = sw;
            this.badge = badge;
        }

        public void setCheckedSilent(boolean checked) {
            if (sw == null) return;
            syncing = true;
            try {
                sw.setChecked(checked);
            } finally {
                syncing = false;
            }
        }

        boolean isSyncing() { return syncing; }
    }

    public static final class SelectorOption<T> {
        public final String label;
        public final T value;
        public SelectorOption(String label, T value) {
            this.label = label;
            this.value = value;
        }
    }

    public static ScrollView scrollWrap(Context ctx, View content) {
        ScrollView sv = new ScrollView(ctx);
        sv.setFillViewport(false);
        sv.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sv.setClipToPadding(false);
        sv.addView(content, new ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return sv;
    }

    public static TextView sectionTitle(Context ctx, int padding, String title) {
        UiStyle.Tokens t = UiStyle.tokens(ctx);
        TextView tv = new TextView(ctx);
        tv.setText(title);
        tv.setTextSize(12.5f);
        tv.setLetterSpacing(0.04f);
        tv.setTextColor(t.accent);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setIncludeFontPadding(false);
        tv.setPadding(0, Math.round(padding * 0.55f), 0, Math.round(padding * 0.28f));
        return tv;
    }

    public static View divider(Context ctx, int padding) {
        UiStyle.Tokens t = UiStyle.tokens(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        View v = new View(ctx);
        v.setBackgroundColor(t.divider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Math.round(0.8f * d)));
        int m = Math.round(padding * 0.35f);
        lp.setMargins(0, m, 0, m);
        v.setLayoutParams(lp);
        return v;
    }

    public static View gap(Context ctx, float dpHeight) {
        View v = new View(ctx);
        v.setLayoutParams(new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, UiStyle.dp(ctx, dpHeight)));
        return v;
    }

    public static SwitchRowHandle switchRow(
        Context ctx,
        int padding,
        String label,
        String description,
        boolean showSwitch,
        boolean initialChecked,
        boolean enabled,
        UiStyle.ActionIcon actionIcon,
        Runnable onAction,
        String actionBtnText,
        String badgeText,
        Runnable onBadgeClick,
        BoolListener onChanged
    ) {
        UiStyle.Tokens tokens = UiStyle.tokens(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int vp = Math.round(padding * 0.5f);
        row.setPadding(0, vp, 0, vp);

        LinearLayout textCol = new LinearLayout(ctx);
        textCol.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleLine = new LinearLayout(ctx);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextSize(14.5f);
        tvLabel.setTextColor(enabled ? tokens.textPrimary : tokens.textMuted);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvLabel.setIncludeFontPadding(false);
        tvLabel.setLineSpacing(1.5f * d, 1f);
        titleLine.addView(tvLabel);

        TextView badge = null;
        if (badgeText != null && !badgeText.isEmpty()) {
            badge = new TextView(ctx);
            badge.setText(badgeText);
            badge.setMaxLines(1);
            badge.setEllipsize(TextUtils.TruncateAt.END);
            UiStyle.paintStatusBadge(badge, d, tokens, enabled);
            if (onBadgeClick != null) {
                TextView finalBadge = badge;
                badge.setOnClickListener(v -> {
                    if (enabled) {
                        UiStyle.animateActionPress(finalBadge);
                        onBadgeClick.run();
                    }
                });
            }
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.leftMargin = Math.round(8 * d);
            titleLine.addView(badge, blp);
        }
        textCol.addView(titleLine);

        if (description != null && !description.isEmpty()) {
            TextView tvDesc = new TextView(ctx);
            tvDesc.setText(description);
            tvDesc.setTextSize(11.5f);
            tvDesc.setTextColor(enabled ? tokens.textSecondary : tokens.textMuted);
            tvDesc.setPadding(0, Math.round(3 * d), Math.round(12 * d), 0);
            tvDesc.setIncludeFontPadding(false);
            tvDesc.setLineSpacing(1.2f * d, 1f);
            textCol.addView(tvDesc);
        }

        row.addView(textCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (actionBtnText != null && onAction != null) {
            Button btn = new Button(ctx);
            btn.setText(actionBtnText);
            UiStyle.paintActionButton(btn, d, tokens, enabled);
            btn.setOnClickListener(v -> {
                if (enabled) {
                    UiStyle.animateActionPress(btn);
                    onAction.run();
                }
            });
            row.addView(btn);
        } else if (actionIcon != null && onAction != null) {
            ImageButton ib = new ImageButton(ctx);
            UiStyle.paintIconButton(ib, d, tokens, actionIcon, enabled, label);
            ib.setOnClickListener(v -> {
                if (enabled) {
                    UiStyle.animateActionPress(ib);
                    onAction.run();
                }
            });
            row.addView(ib, new LinearLayout.LayoutParams(Math.round(42 * d), Math.round(42 * d)));
        }

        Switch sw = null;
        final SwitchRowHandle handle;
        if (showSwitch) {
            sw = new Switch(ctx);
            sw.setContentDescription(label);
            sw.setChecked(initialChecked);
            sw.setEnabled(enabled);
            applySwitchTint(sw, tokens);
            handle = new SwitchRowHandle(row, sw, badge);
            sw.setOnCheckedChangeListener((btn, checked) -> {
                if (enabled && !handle.isSyncing()) {
                    UiStyle.animateSwitchPulse(row, tokens);
                    if (onChanged != null) onChanged.onChanged(checked);
                }
            });
            row.addView(sw);
            // Allow tapping text area to toggle switch cleanly
            if (onAction == null) {
                Switch finalSw = sw;
                row.setOnClickListener(v -> {
                    if (enabled && finalSw.isEnabled()) finalSw.toggle();
                });
            } else {
                // Keep gear/button separate, tapping label opens action if desired
                textCol.setOnClickListener(v -> {
                    if (enabled) {
                        UiStyle.animateActionPress(textCol);
                        onAction.run();
                    }
                });
            }
        } else {
            handle = new SwitchRowHandle(row, null, badge);
            if (onAction != null) {
                row.setOnClickListener(v -> {
                    if (enabled) onAction.run();
                });
            }
        }
        return handle;
    }

    public static <T> LinearLayout highlightSelectorRow(
        Context ctx,
        int padding,
        List<SelectorOption<T>> options,
        T initialValue,
        OptionListener<T> onSelected
    ) {
        UiStyle.Tokens tokens = UiStyle.tokens(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        int inset = Math.round(4 * d);
        @SuppressWarnings("unchecked")
        final Object[] cur = new Object[]{initialValue};
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Math.round(padding * 0.1f), 0, Math.round(padding * 0.15f));

        List<TextView> btns = new ArrayList<>();
        Runnable repaint = () -> {
            for (int i = 0; i < options.size(); i++) {
                TextView tv = btns.get(i);
                boolean selected = options.get(i).value.equals(cur[0]);
                tv.setSelected(selected);
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(8f * d);
                bg.setColor(selected ? tokens.accentSoft : tokens.surfaceAlt);
                bg.setStroke(Math.max(1, Math.round((selected ? 1.1f : 0.75f) * d)),
                    selected ? tokens.accent : tokens.divider);
                tv.setBackground(new InsetDrawable(bg, 0, inset, 0, inset));
                tv.setTextColor(selected ? tokens.accent : tokens.textSecondary);
                tv.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            }
        };

        for (int i = 0; i < options.size(); i++) {
            SelectorOption<T> opt = options.get(i);
            TextView tv = new TextView(ctx);
            tv.setText(opt.label);
            tv.setTextSize(13f);
            tv.setMinimumHeight(Math.round(42 * d));
            tv.setGravity(Gravity.CENTER);
            tv.setIncludeFontPadding(false);
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setOnClickListener(v -> {
                if (!opt.value.equals(cur[0])) {
                    cur[0] = opt.value;
                    repaint.run();
                    UiStyle.animateActionPress(tv);
                    if (onSelected != null) onSelected.onSelected(opt.value);
                }
            });
            btns.add(tv);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i > 0) lp.leftMargin = Math.round(8 * d);
            row.addView(tv, lp);
        }
        repaint.run();
        return row;
    }

    public static SliderHandle sliderRow(
        Context ctx,
        int padding,
        String label,
        int min,
        int max,
        int initial,
        ValueFormatter formatter
    ) {
        UiStyle.Tokens tokens = UiStyle.tokens(ctx);
        float d = ctx.getResources().getDisplayMetrics().density;
        int clamped = Math.max(min, Math.min(max, initial));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setClipToPadding(false);
        row.setPadding(0, Math.round(padding * 0.4f), 0, Math.round(padding * 0.35f));

        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView tvLabel = new TextView(ctx);
        tvLabel.setText(label);
        tvLabel.setTextSize(14f);
        tvLabel.setTextColor(tokens.textPrimary);
        tvLabel.setTypeface(Typeface.DEFAULT_BOLD);
        tvLabel.setIncludeFontPadding(false);
        header.addView(tvLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView tvVal = new TextView(ctx);
        tvVal.setText(formatter.format(clamped));
        tvVal.setTextSize(13f);
        tvVal.setTextColor(tokens.accent);
        tvVal.setTypeface(Typeface.DEFAULT_BOLD);
        tvVal.setGravity(Gravity.END);
        tvVal.setIncludeFontPadding(false);
        header.addView(tvVal, new LinearLayout.LayoutParams(Math.round(68 * d), ViewGroup.LayoutParams.WRAP_CONTENT));
        row.addView(header);

        SeekBar sb = new SeekBar(ctx);
        sb.setMax(Math.max(0, max - min));
        sb.setProgress(clamped - min);
        sb.setSplitTrack(false);
        int hp = Math.round(10 * d);
        sb.setPadding(hp, Math.round(4 * d), hp, 0);
        applySeekBarTint(sb, tokens);

        SliderHandle handle = new SliderHandle(row, sb, min, max, clamped, tvVal, formatter);
        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                handle.onProgress(progress, fromUser);
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) { handle.flush(); }
        });
        row.addView(sb);
        return handle;
    }

    public static void applySwitchTint(Switch sw, UiStyle.Tokens tokens) {
        int[][] states = {
            new int[]{android.R.attr.state_checked},
            new int[]{-android.R.attr.state_checked}
        };
        sw.setThumbTintList(new ColorStateList(states, new int[]{tokens.accent, tokens.accentThumbOff}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{tokens.accentTrackOn, tokens.accentTrackOff}));
    }

    public static void applySeekBarTint(SeekBar sb, UiStyle.Tokens tokens) {
        int[][] states = {
            new int[]{-android.R.attr.state_enabled},
            new int[]{android.R.attr.state_enabled}
        };
        sb.setProgressTintList(new ColorStateList(states, new int[]{tokens.textMuted, tokens.accent}));
        sb.setThumbTintList(new ColorStateList(states, new int[]{tokens.textMuted, tokens.accent}));
        sb.setProgressBackgroundTintList(new ColorStateList(states, new int[]{tokens.divider, tokens.inputStroke}));
        sb.setSecondaryProgressTintList(new ColorStateList(states, new int[]{tokens.divider, tokens.inputStroke}));
    }

    public static void applyCardStyle(Window window, float density, boolean bindParentShade) {
        if (window == null) return;
        Context ctx = window.getContext();
        UiStyle.Tokens tokens = UiStyle.tokens(ctx);
        if (bindParentShade) {
            for (Window parent : new ArrayList<>(TRACKED_WINDOWS.keySet())) {
                if (parent != null && parent != window
                    && parent.getDecorView().isShown()
                    && parent.getDecorView().hasWindowFocus()) {
                    SettingsDialogShade.bind(parent, window);
                    break;
                }
            }
        }
        TRACKED_WINDOWS.put(window, Boolean.TRUE);
        UiStyle.applyDialogCard(window, tokens);

        // Clear default custom panel padding
        View custom = window.getDecorView().findViewById(android.R.id.custom);
        if (custom != null) custom.setPadding(0, 0, 0, 0);

        // Style title and buttons cleanly
        int titleTemplateId = ctx.getResources().getIdentifier("title_template", "id", "android");
        View titleTemplate = window.findViewById(titleTemplateId);
        if (titleTemplate != null && titleTemplate.getVisibility() == View.VISIBLE) {
            titleTemplate.setPadding(
                titleTemplate.getPaddingLeft(), Math.round(20 * density),
                titleTemplate.getPaddingRight(), Math.round(8 * density));
            int alertTitleId = ctx.getResources().getIdentifier("alertTitle", "id", "android");
            TextView tvTitle = window.findViewById(alertTitleId);
            if (tvTitle != null) {
                tvTitle.setTextSize(19.5f);
                tvTitle.setTextColor(tokens.textPrimary);
                tvTitle.setTypeface(Typeface.DEFAULT_BOLD);
            }
        }
        TextView msg = window.findViewById(android.R.id.message);
        if (msg != null) msg.setTextColor(tokens.textPrimary);

        ColorStateList btnColors = new ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[]{tokens.textMuted, tokens.accent});
        Button firstBtn = null;
        for (int id : new int[]{android.R.id.button1, android.R.id.button2, android.R.id.button3}) {
            Button b = window.findViewById(id);
            if (b != null) {
                b.setTextColor(btnColors);
                b.setAllCaps(false);
                b.setMinHeight(Math.round(46 * density));
                b.setMinimumHeight(Math.round(46 * density));
                if (firstBtn == null) firstBtn = b;
            }
        }
        if (firstBtn != null && firstBtn.getParent() instanceof LinearLayout) {
            LinearLayout bar = (LinearLayout) firstBtn.getParent();
            bar.setPadding(bar.getPaddingLeft(), Math.round(2 * density), bar.getPaddingRight(), Math.round(4 * density));
            bar.setMinimumHeight(0);
        }

        // Stable card width & center gravity
        int screenW = ctx.getResources().getDisplayMetrics().widthPixels;
        int margin = Math.max(1, Math.round(12 * density));
        int avail = screenW - margin * 2;
        if (avail > 0) {
            int maxW = Math.max(1, Math.round(560 * density));
            int minW = Math.min(avail, Math.round(280 * density));
            int targetW = Math.max(minW, Math.min(maxW, avail));
            window.setGravity(Gravity.CENTER);
            android.view.WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.gravity = Gravity.CENTER;
            attrs.width = targetW;
            attrs.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            window.setAttributes(attrs);
            window.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    public static void addFooterHint(AlertDialog dialog, float density, String hint) {
        Button pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (pos == null || !(pos.getParent() instanceof ViewGroup)) return;
        ViewGroup oldBar = (ViewGroup) pos.getParent();
        if (!(oldBar.getParent() instanceof ViewGroup)) return;
        ViewGroup panel = (ViewGroup) oldBar.getParent();
        int idx = panel.indexOfChild(oldBar);
        Context ctx = dialog.getContext();
        UiStyle.Tokens tokens = UiStyle.tokens(ctx);

        LinearLayout footer = new LinearLayout(ctx) {
            @Override
            public int getMinimumHeight() {
                return getMeasuredHeight();
            }
        };
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(Math.round(14 * density), Math.round(2 * density), Math.round(12 * density), Math.round(4 * density));

        TextView tvHint = new TextView(ctx);
        tvHint.setText(hint);
        tvHint.setTextSize(11f);
        tvHint.setIncludeFontPadding(false);
        tvHint.setTextColor(tokens.textMuted);
        tvHint.setPadding(Math.round(6 * density), 0, Math.round(8 * density), 0);
        footer.addView(tvHint, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        oldBar.removeView(pos);
        footer.addView(pos, new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panel.removeView(oldBar);
        panel.addView(footer, idx, oldBar.getLayoutParams());
    }

    public static void showSubDialog(AlertDialog dialog, float density, boolean animate) {
        dialog.create();
        Window w = dialog.getWindow();
        if (w != null) {
            w.setWindowAnimations(android.R.style.Animation_Dialog);
            applyCardStyle(w, density, true);
        }
        dialog.show();
        if (animate && w != null) {
            UiStyle.animateDialogEntry(w.getDecorView(), density);
        }
    }
}
