package io.github.pureshop.ui

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.WeakHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reusable PureDuPan-style layout builders: section headers, dividers, switch rows with gear/badge
 * slots, highlight selector strips, slider rows, and stable card-styled AlertDialog presentation.
 */
object SettingsWidgets {
    fun interface BoolListener { fun onChanged(value: Boolean) }
    fun interface IntListener { fun onChanged(value: Int) }
    fun interface ValueFormatter { fun format(value: Int): String }
    fun interface OptionListener<T> { fun onSelected(value: T) }

    private val trackedWindows = WeakHashMap<Window, Boolean>()

    class SliderHandle internal constructor(
        @JvmField val row: LinearLayout,
        @JvmField val seekBar: SeekBar,
        private val min: Int,
        private val max: Int,
        initial: Int,
        private val valueText: TextView,
        private val formatter: ValueFormatter
    ) {
        private var value: Int = initial
        private var previewListener: IntListener? = null
        private var commitListener: IntListener? = null
        private var dirty: Boolean = false

        fun getValue(): Int = value

        fun setPreview(l: IntListener?) { previewListener = l }
        fun setOnCommit(l: IntListener?) { commitListener = l }

        fun setValue(v: Int) {
            val clamped = v.coerceIn(min, max)
            value = clamped
            valueText.text = formatter.format(clamped)
            seekBar.progress = clamped - min
            dirty = false
        }

        internal fun onProgress(rawProgress: Int, fromUser: Boolean) {
            val v = (min + rawProgress).coerceIn(min, max)
            val changed = v != value
            value = v
            val formatted = formatter.format(v)
            valueText.text = formatted
            seekBar.contentDescription = formatted
            if (fromUser && changed) {
                dirty = true
                previewListener?.onChanged(v)
            }
        }

        fun flush() {
            if (dirty) {
                dirty = false
                commitListener?.onChanged(value)
            }
        }
    }

    class SwitchRowHandle internal constructor(
        @JvmField val row: LinearLayout,
        @JvmField val sw: PureToggleView?,
        @JvmField val badge: TextView?
    ) {
        private var syncing: Boolean = false

        fun setCheckedSilent(checked: Boolean) {
            val toggle = sw ?: return
            syncing = true
            try {
                toggle.setCheckedSilent(checked)
            } finally {
                syncing = false
            }
        }

        internal fun isSyncing(): Boolean = syncing
    }

    class SelectorOption<T>(
        @JvmField val label: String,
        @JvmField val value: T
    )

    @JvmStatic
    fun scrollWrap(ctx: Context, content: View): ScrollView {
        return ScrollView(ctx).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            clipToPadding = false
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
    }

    @JvmStatic
    fun sectionTitle(ctx: Context, padding: Int, title: String): TextView {
        val t = UiStyle.tokens(ctx)
        return TextView(ctx).apply {
            text = title
            textSize = 12.5f
            letterSpacing = 0.04f
            setTextColor(t.accent)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setPadding(0, (padding * 0.55f).roundToInt(), 0, (padding * 0.28f).roundToInt())
        }
    }

    @JvmStatic
    fun divider(ctx: Context, padding: Int): View {
        val t = UiStyle.tokens(ctx)
        val d = ctx.resources.displayMetrics.density
        return View(ctx).apply {
            setBackgroundColor(t.divider)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                max(1, (0.8f * d).roundToInt())
            )
            val m = (padding * 0.35f).roundToInt()
            lp.setMargins(0, m, 0, m)
            layoutParams = lp
        }
    }

    @JvmStatic
    fun gap(ctx: Context, dpHeight: Float): View {
        return View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                UiStyle.dp(ctx, dpHeight)
            )
        }
    }

    @JvmStatic
    fun switchRow(
        ctx: Context,
        padding: Int,
        label: String,
        description: String?,
        showSwitch: Boolean,
        initialChecked: Boolean,
        enabled: Boolean,
        actionIcon: UiStyle.ActionIcon?,
        onAction: Runnable?,
        actionBtnText: String?,
        badgeText: String?,
        onBadgeClick: Runnable?,
        onChanged: BoolListener?
    ): SwitchRowHandle {
        val tokens = UiStyle.tokens(ctx)
        val d = ctx.resources.displayMetrics.density

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val vp = (padding * 0.5f).roundToInt()
            setPadding(0, vp, 0, vp)
        }

        val textCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
        }

        val titleLine = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvLabel = TextView(ctx).apply {
            text = label
            textSize = 14.5f
            setTextColor(if (enabled) tokens.textPrimary else tokens.textMuted)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
            setLineSpacing(1.5f * d, 1f)
        }
        titleLine.addView(tvLabel)

        var badge: TextView? = null
        if (!badgeText.isNullOrEmpty()) {
            val badgeView = TextView(ctx).apply {
                text = badgeText
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                UiStyle.paintStatusBadge(this, d, tokens, enabled)
                if (onBadgeClick != null) {
                    setOnClickListener {
                        if (enabled) {
                            UiStyle.animateActionPress(this)
                            onBadgeClick.run()
                        }
                    }
                }
            }
            badge = badgeView
            val blp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                leftMargin = (8 * d).roundToInt()
            }
            titleLine.addView(badgeView, blp)
        }
        textCol.addView(titleLine)

        if (!description.isNullOrEmpty()) {
            val tvDesc = TextView(ctx).apply {
                text = description
                textSize = 11.5f
                setTextColor(if (enabled) tokens.textSecondary else tokens.textMuted)
                setPadding(0, (3 * d).roundToInt(), (12 * d).roundToInt(), 0)
                includeFontPadding = false
                setLineSpacing(1.2f * d, 1f)
            }
            textCol.addView(tvDesc)
        }

        row.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (actionBtnText != null && onAction != null) {
            val btn = Button(ctx).apply {
                text = actionBtnText
                UiStyle.paintActionButton(this, d, tokens, enabled)
                setOnClickListener {
                    if (enabled) {
                        UiStyle.animateActionPress(this)
                        onAction.run()
                    }
                }
            }
            row.addView(btn)
        } else if (actionIcon != null && onAction != null) {
            val ib = ImageButton(ctx).apply {
                UiStyle.paintIconButton(this, d, tokens, actionIcon, enabled, label)
                setOnClickListener {
                    if (enabled) {
                        UiStyle.animateActionPress(this)
                        onAction.run()
                    }
                }
            }
            row.addView(ib, LinearLayout.LayoutParams((42 * d).roundToInt(), (42 * d).roundToInt()))
        }

        val handle: SwitchRowHandle
        if (showSwitch) {
            val sw = PureToggleView(ctx).apply {
                contentDescription = label
                applyTokens(tokens)
                setCheckedSilent(initialChecked)
                isEnabled = enabled
            }
            handle = SwitchRowHandle(row, sw, badge)
            sw.setOnCheckedChangeListener { _, checked ->
                if (enabled && !handle.isSyncing()) {
                    UiStyle.animateSwitchPulse(row, tokens)
                    onChanged?.onChanged(checked)
                }
            }
            val slp = LinearLayout.LayoutParams((46 * d).roundToInt(), (28 * d).roundToInt()).apply {
                leftMargin = (6 * d).roundToInt()
            }
            row.addView(sw, slp)
            // Allow tapping text area to toggle switch cleanly
            if (onAction == null) {
                row.setOnClickListener {
                    if (enabled && sw.isEnabled) sw.toggle()
                }
            } else {
                // Keep gear/button separate, tapping label opens action if desired
                textCol.setOnClickListener {
                    if (enabled) {
                        UiStyle.animateActionPress(textCol)
                        onAction.run()
                    }
                }
            }
        } else {
            handle = SwitchRowHandle(row, null, badge)
            if (onAction != null) {
                row.setOnClickListener {
                    if (enabled) onAction.run()
                }
            }
        }
        return handle
    }

    @JvmStatic
    fun <T> highlightSelectorRow(
        ctx: Context,
        padding: Int,
        options: List<SelectorOption<T>>,
        initialValue: T,
        onSelected: OptionListener<T>?
    ): LinearLayout {
        val tokens = UiStyle.tokens(ctx)
        val d = ctx.resources.displayMetrics.density
        val inset = (4 * d).roundToInt()
        var current: T = initialValue
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, (padding * 0.1f).roundToInt(), 0, (padding * 0.15f).roundToInt())
        }

        val btns = ArrayList<TextView>()
        val repaint = {
            for (i in options.indices) {
                val tv = btns[i]
                val selected = options[i].value == current
                tv.isSelected = selected
                val bg = GradientDrawable().apply {
                    cornerRadius = 8f * d
                    setColor(if (selected) tokens.accentSoft else tokens.surfaceAlt)
                    setStroke(
                        max(1, ((if (selected) 1.1f else 0.75f) * d).roundToInt()),
                        if (selected) tokens.accent else tokens.divider
                    )
                }
                tv.background = InsetDrawable(bg, 0, inset, 0, inset)
                tv.setTextColor(if (selected) tokens.accent else tokens.textSecondary)
                tv.typeface = if (selected) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        }

        for (i in options.indices) {
            val opt = options[i]
            val tv = TextView(ctx).apply {
                text = opt.label
                textSize = 13f
                minimumHeight = (42 * d).roundToInt()
                gravity = Gravity.CENTER
                includeFontPadding = false
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (opt.value != current) {
                        current = opt.value
                        repaint()
                        UiStyle.animateActionPress(this)
                        onSelected?.onSelected(opt.value)
                    }
                }
            }
            btns.add(tv)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) leftMargin = (8 * d).roundToInt()
            }
            row.addView(tv, lp)
        }
        repaint()
        return row
    }

    @JvmStatic
    fun sliderRow(
        ctx: Context,
        padding: Int,
        label: String,
        min: Int,
        max: Int,
        initial: Int,
        formatter: ValueFormatter
    ): SliderHandle {
        val tokens = UiStyle.tokens(ctx)
        val d = ctx.resources.displayMetrics.density
        val clamped = initial.coerceIn(min, max)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            clipToPadding = false
            setPadding(0, (padding * 0.4f).roundToInt(), 0, (padding * 0.35f).roundToInt())
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvLabel = TextView(ctx).apply {
            text = label
            textSize = 14f
            setTextColor(tokens.textPrimary)
            typeface = Typeface.DEFAULT_BOLD
            includeFontPadding = false
        }
        header.addView(tvLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val tvVal = TextView(ctx).apply {
            text = formatter.format(clamped)
            textSize = 13f
            setTextColor(tokens.accent)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.END
            includeFontPadding = false
        }
        header.addView(tvVal, LinearLayout.LayoutParams((68 * d).roundToInt(), ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(header)

        val sb = SeekBar(ctx).apply {
            this.max = max(0, max - min)
            progress = clamped - min
            splitTrack = false
            val hp = (10 * d).roundToInt()
            setPadding(hp, (4 * d).roundToInt(), hp, 0)
            applySeekBarTint(this, tokens)
        }

        val handle = SliderHandle(row, sb, min, max, clamped, tvVal, formatter)
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                handle.onProgress(progress, fromUser)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) { handle.flush() }
        })
        row.addView(sb)
        return handle
    }

    @JvmStatic
    fun applySeekBarTint(sb: SeekBar, tokens: UiStyle.Tokens) {
        val states = arrayOf(
            intArrayOf(-android.R.attr.state_enabled),
            intArrayOf(android.R.attr.state_enabled)
        )
        sb.progressTintList = ColorStateList(states, intArrayOf(tokens.textMuted, tokens.accent))
        sb.thumbTintList = ColorStateList(states, intArrayOf(tokens.textMuted, tokens.accent))
        sb.progressBackgroundTintList = ColorStateList(states, intArrayOf(tokens.divider, tokens.inputStroke))
        sb.secondaryProgressTintList = ColorStateList(states, intArrayOf(tokens.divider, tokens.inputStroke))
    }

    @JvmStatic
    fun applyCardStyle(window: Window?, density: Float, bindParentShade: Boolean) {
        if (window == null) return
        val ctx = window.context
        val tokens = UiStyle.tokens(ctx)
        if (bindParentShade) {
            for (parent in ArrayList(trackedWindows.keys)) {
                if (parent != null && parent !== window
                    && parent.decorView.isShown
                    && parent.decorView.hasWindowFocus()
                ) {
                    SettingsDialogShade.bind(parent, window)
                    break
                }
            }
        }
        trackedWindows[window] = true
        UiStyle.applyDialogCard(window, tokens)

        // Clear default custom panel padding
        window.decorView.findViewById<View>(android.R.id.custom)?.setPadding(0, 0, 0, 0)

        // Style title and buttons cleanly
        val titleTemplateId = ctx.resources.getIdentifier("title_template", "id", "android")
        val titleTemplate = window.findViewById<View>(titleTemplateId)
        if (titleTemplate != null && titleTemplate.visibility == View.VISIBLE) {
            titleTemplate.setPadding(
                titleTemplate.paddingLeft, (20 * density).roundToInt(),
                titleTemplate.paddingRight, (8 * density).roundToInt()
            )
            val alertTitleId = ctx.resources.getIdentifier("alertTitle", "id", "android")
            window.findViewById<TextView>(alertTitleId)?.apply {
                textSize = 19.5f
                setTextColor(tokens.textPrimary)
                typeface = Typeface.DEFAULT_BOLD
            }
        }
        window.findViewById<TextView>(android.R.id.message)?.setTextColor(tokens.textPrimary)

        val btnColors = ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(tokens.textMuted, tokens.accent)
        )
        var firstBtn: Button? = null
        for (id in intArrayOf(android.R.id.button1, android.R.id.button2, android.R.id.button3)) {
            val b = window.findViewById<Button>(id)
            if (b != null) {
                b.setTextColor(btnColors)
                b.isAllCaps = false
                b.minHeight = (46 * density).roundToInt()
                b.minimumHeight = (46 * density).roundToInt()
                if (firstBtn == null) firstBtn = b
            }
        }
        val parentBar = firstBtn?.parent
        if (parentBar is LinearLayout) {
            parentBar.setPadding(
                parentBar.paddingLeft, (2 * density).roundToInt(),
                parentBar.paddingRight, (4 * density).roundToInt()
            )
            parentBar.minimumHeight = 0
        }

        // Stable card width & center gravity
        val screenW = ctx.resources.displayMetrics.widthPixels
        val margin = max(1, (12 * density).roundToInt())
        val avail = screenW - margin * 2
        if (avail > 0) {
            val maxW = max(1, (560 * density).roundToInt())
            val minW = min(avail, (280 * density).roundToInt())
            val targetW = max(minW, min(maxW, avail))
            window.setGravity(Gravity.CENTER)
            val attrs = window.attributes
            attrs.gravity = Gravity.CENTER
            attrs.width = targetW
            attrs.height = ViewGroup.LayoutParams.WRAP_CONTENT
            window.attributes = attrs
            window.setLayout(targetW, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
    }

    @JvmStatic
    fun addFooterHint(dialog: AlertDialog, density: Float, hint: String) {
        val pos = dialog.getButton(AlertDialog.BUTTON_POSITIVE) ?: return
        val oldBar = pos.parent as? ViewGroup ?: return
        val panel = oldBar.parent as? ViewGroup ?: return
        val idx = panel.indexOfChild(oldBar)
        val ctx = dialog.context
        val tokens = UiStyle.tokens(ctx)

        val footer = object : LinearLayout(ctx) {
            override fun getMinimumHeight(): Int = measuredHeight
        }.apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                (14 * density).roundToInt(), (2 * density).roundToInt(),
                (12 * density).roundToInt(), (4 * density).roundToInt()
            )
        }

        val tvHint = TextView(ctx).apply {
            text = hint
            textSize = 11f
            includeFontPadding = false
            setTextColor(tokens.textMuted)
            setPadding((6 * density).roundToInt(), 0, (8 * density).roundToInt(), 0)
        }
        footer.addView(tvHint, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        oldBar.removeView(pos)
        footer.addView(
            pos,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        panel.removeView(oldBar)
        panel.addView(footer, idx, oldBar.layoutParams)
    }

    @JvmStatic
    fun showSubDialog(dialog: AlertDialog, density: Float, animate: Boolean) {
        dialog.create()
        val w = dialog.window
        if (w != null) {
            w.setWindowAnimations(android.R.style.Animation_Dialog)
            applyCardStyle(w, density, true)
        }
        dialog.show()
        if (animate && w != null) {
            UiStyle.animateDialogEntry(w.decorView, density)
        }
    }
}
