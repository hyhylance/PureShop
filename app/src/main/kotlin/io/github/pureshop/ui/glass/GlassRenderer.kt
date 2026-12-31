package io.github.pureshop.ui.glass

import android.annotation.TargetApi
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import io.github.pureshop.core.State
import io.github.pureshop.ui.FloatingBarStyle
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Android 13+ AGSL liquid-glass renderer:
 * page -> vibrancy -> blur -> SDF lens refraction -> tinted surface -> directional specular rim
 * + raised droplet lens with 7-band chromatic dispersion + inner/outer soft shadows.
 */
@TargetApi(33)
class GlassRenderer {

    fun interface CanvasAction {
        fun run(c: Canvas)
    }

    private val page = RenderNode("PureShop.Glass.Page")
    private val base = RenderNode("PureShop.Glass.Base")
    private val embedded = RenderNode("PureShop.Glass.Droplet")
    private val clear = RenderNode("PureShop.Glass.Clear")
    private val shadow = RenderNode("PureShop.Glass.Shadow")
    private val inner = RenderNode("PureShop.Glass.Inner")

    private val srcLoc = IntArray(2)
    private val bounds = RectF()
    private val lensBounds = RectF()
    private val sampleBounds = RectF()
    private val outline = Path()
    private val droplet = Path()
    private val embeddedOutline = Path()
    private val backdropTransform = Matrix()

    private val surfacePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val washPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plusPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var lensShader: RuntimeShader? = null
    private var dropletShader: RuntimeShader? = null
    private var bloomShader: RuntimeShader? = null
    private var rimShader: RuntimeShader? = null
    private var capture: GlassSourceCapture? = null
    private var blurEffect: RenderEffect? = null
    private var saturationEffect: RenderEffect? = null
    private var shadowEffect: RenderEffect? = null
    private var innerEffect: RenderEffect? = null
    private var blurRadius = Float.NaN
    private var shadowRadius = Float.NaN
    private var innerRadius = Float.NaN

    private var width = 0
    private var height = 0
    private var margin = 0
    private var density = 1f
    private var night = false
    private var style: FloatingBarStyle = FloatingBarStyle.defaults()
    private var lightAngle = GlassTilt.REST_ANGLE
    private var pressure = 0f
    private var highlightProgress = 0f
    private var touchX = 0f
    private var touchY = 0f
    private var selectionVisible = false
    private var selScaleX = 1f
    private var selScaleY = 1f
    private var loX = 0.5f
    private var loY = 0.5f
    private var hiX = 0.5f
    private var hiY = 0.5f
    private var lastPageX = Float.NaN
    private var lastPageY = Float.NaN
    private var baseDirty = true
    private var selDirty = true
    private var ready = false
    private var broken = false
    private var webViewMode = false

    init {
        erasePaint.blendMode = BlendMode.CLEAR
        plusPaint.color = Color.WHITE
        plusPaint.blendMode = BlendMode.PLUS
        rimPaint.blendMode = BlendMode.PLUS
        bloomPaint.blendMode = BlendMode.PLUS
    }

    fun isBroken(): Boolean = broken

    fun configure(w: Int, h: Int, d: Float, s: FloatingBarStyle, n: Boolean, m: Int) {
        if (width == w && height == h && density == d && style == s && night == n && margin == m) return
        ready = false
        width = w
        height = h
        density = d
        style = s
        night = n
        margin = m
        blurEffect = null
        shadowEffect = null
        innerEffect = null
        saturationEffect = null
        baseDirty = true
        selDirty = true
    }

    fun updateMotion(m: GlassBarMotion) {
        val nextP = if (style.press) clamp(m.progress(), 0f, 1f) else 0f
        val nextH = if (style.press) clamp(m.highlight(), 0f, 1f) else 0f
        val cx = if (m.selectionVisible()) m.selectionCenterX() else m.touchX
        val cy = if (m.selectionVisible()) m.selectionRect.centerY() else m.touchY
        if (pressure != nextP || highlightProgress != nextH || touchX != cx || touchY != cy) {
            if (pressure != nextP) baseDirty = true
            pressure = nextP
            highlightProgress = nextH
            touchX = cx
            touchY = cy
            selDirty = true
        }
        val sx = if (m.scaleX().isFinite()) clamp(m.scaleX(), 0.5f, GlassBarMotion.MAX_SCALE_X) else 1f
        val sy = if (m.scaleY().isFinite()) clamp(m.scaleY(), 0.5f, GlassBarMotion.MAX_SCALE_Y) else 1f
        if (lensBounds != m.selectionRect || selectionVisible != m.selectionVisible() ||
            selScaleX != sx || selScaleY != sy
        ) {
            if (selectionVisible != m.selectionVisible()) baseDirty = true
            lensBounds.set(m.selectionRect)
            selectionVisible = m.selectionVisible()
            selScaleX = sx
            selScaleY = sy
            selDirty = true
        }
    }

    fun setLightAngle(angle: Float) {
        lightAngle = angle
    }

    fun clearSource() {
        ready = false
        page.discardDisplayList()
        invalidateMaterials()
    }

    fun invalidateMaterials() {
        baseDirty = true
        selDirty = true
    }

    fun prepare(source: View?, screenX: Int, screenY: Int): Boolean {
        if (broken || width <= 0 || height <= 0) return false
        try {
            val bg = if (night) 0xFF111111.toInt() else 0xFFF7F7F7.toInt()
            var updated = false
            if (source == null || hasVisibleWebView(source)) {
                // Avoid re-recording live Chromium/Mecox WebView display lists via drawChild on every preDraw,
                // which double-invokes the WebView HWUI functor and causes visible screen/bar flicker.
                if (!ready || !webViewMode || !page.hasDisplayList()) {
                    loX = 0.5f
                    loY = 0.5f
                    hiX = width + 2 * margin - 0.5f
                    hiY = height + 2 * margin - 0.5f
                    record(page) { c -> c.drawColor(bg) }
                    webViewMode = true
                    ready = true
                    invalidateMaterials()
                    updated = true
                }
            } else if (source.isAttachedToWindow && source.isShown && source.width > 0 && source.height > 0) {
                val leftWebView = webViewMode
                webViewMode = false
                source.getLocationOnScreen(srcLoc)
                val dx = (screenX - srcLoc[0]).toFloat()
                val dy = (screenY - srcLoc[1]).toFloat()
                val cw = width + 2 * margin
                val ch = height + 2 * margin
                val lx = min(cw - 0.5f, max(0.5f, margin - dx + 0.5f))
                val ly = min(ch - 0.5f, max(0.5f, margin - dy + 0.5f))
                val hx = max(lx, min(cw - 0.5f, margin - dx + source.width - 0.5f))
                val hy = max(ly, min(ch - 0.5f, margin - dy + source.height - 0.5f))
                if (lx != loX || ly != loY || hx != hiX || hy != hiY) {
                    ready = false
                    invalidateMaterials()
                }
                loX = lx
                loY = ly
                hiX = hx
                hiY = hy
                if (!ready || leftWebView || dx != lastPageX || dy != lastPageY || source.isDirty || !page.hasDisplayList()) {
                    lastPageX = dx
                    lastPageY = dy
                    val cap = capture ?: GlassSourceCapture(source.context.applicationContext).also { capture = it }
                    record(page) { c ->
                        c.drawColor(bg)
                        c.translate(margin - dx, margin - dy)
                        c.clipRect(0, 0, source.width, source.height)
                        cap.record(c, source)
                    }
                    updated = true
                }
                ready = true
            }
            return updated
        } catch (t: Throwable) {
            fail(t)
            return false
        }
    }

    fun draw(canvas: Canvas): Boolean {
        if (!ready || broken || !canvas.isHardwareAccelerated || !page.hasDisplayList()) return false
        try {
            ensureMaterials()
            if (style.hasShadow() && shadow.hasDisplayList()) drawNode(canvas, shadow)
            drawBase(canvas)
            if (selectionVisible) drawDroplet(canvas)
            return true
        } catch (t: Throwable) {
            fail(t)
            return false
        }
    }

    private fun ensureMaterials() {
        if (!base.hasDisplayList() || (style.hasShadow() && !shadow.hasDisplayList())) baseDirty = true
        if (selectionVisible && (style.hasRefraction() || pressure > MIN_PRESS) &&
            (!embedded.hasDisplayList() || !clear.hasDisplayList() ||
                (style.hasShadow() && pressure > MIN_PRESS && !inner.hasDisplayList()))
        ) {
            selDirty = true
        }
        if (baseDirty || selDirty) updateMaterials()
    }

    private fun updateMaterials() {
        if (baseDirty) {
            bounds.set(0f, 0f, width.toFloat(), height.toFloat())
            setPillPath(outline, bounds)
            surfacePaint.color = if (night) 0x66292A2D else 0x66F5F5FA
            surfacePaint.alpha = max(0, min(255, (255f * style.surfaceOpacity()).roundToInt()))

            val sat = saturationEffect ?: run {
                val cm = ColorMatrix()
                cm.setSaturation(if (night) 1.25f else 1.35f)
                RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(cm)).also { saturationEffect = it }
            }
            var eff: RenderEffect = sat
            if (style.hasBlur()) {
                val r = style.blurRadiusDp() * density
                if (blurEffect == null || blurRadius != r) {
                    blurRadius = r
                    blurEffect = RenderEffect.createBlurEffect(r, r, sat, Shader.TileMode.CLAMP)
                }
                eff = blurEffect!!
            }
            if (style.hasRefraction()) {
                val shader = lensShader ?: RuntimeShader(GlassShaders.LENS_AGSL).also { lensShader = it }
                val bevel = 16f * density * style.refractionScale()
                val amount = -32f * density * style.refractionScale()
                eff = RenderEffect.createChainEffect(optics(shader, bounds, bevel, amount, false, 0f), eff)
            }
            base.setRenderEffect(eff)
            record(base) { c -> c.drawRenderNode(page) }

            if (style.hasShadow()) {
                shadePaint.color = if (night) 0x33000000 else 0x1F000000
                shadePaint.alpha = max(0, min(255, (shadePaint.alpha * style.shadowScale()).roundToInt()))
                val off = 4f * density
                val blur = 20f * density
                record(shadow) { c ->
                    c.translate(margin.toFloat(), margin + off)
                    c.drawPath(outline, shadePaint)
                }
                if (shadowEffect == null || shadowRadius != blur) {
                    shadowRadius = blur
                    shadowEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL)
                }
                shadow.setRenderEffect(shadowEffect)
            } else {
                shadow.discardDisplayList()
            }
        }

        setPillPath(droplet, lensBounds)
        backdropTransform.setScale(1f / selScaleX, 1f / selScaleY, lensBounds.centerX(), lensBounds.centerY())
        outline.transform(backdropTransform, embeddedOutline)

        if (selectionVisible && (style.hasRefraction() || pressure > MIN_PRESS)) {
            recordDroplet(embedded, true)
            recordDroplet(clear, false)
            var dropEff: RenderEffect? = null
            if (style.hasRefraction()) {
                val shader = dropletShader ?: RuntimeShader(GlassShaders.LENS_AGSL).also { dropletShader = it }
                dropEff = optics(
                    shader,
                    lensBounds,
                    7f * density * style.refractionScale(),
                    -9.8f * density * style.refractionScale(),
                    true,
                    1f,
                )
            }
            embedded.setRenderEffect(dropEff)
            clear.setRenderEffect(dropEff)

            if (style.hasShadow() && pressure > MIN_PRESS) {
                val b = 8f * density * pressure
                shadePaint.color = 0x28000000
                shadePaint.alpha = max(0, min(255, (shadePaint.alpha * style.shadowScale()).roundToInt()))
                record(inner) { c ->
                    c.translate(margin.toFloat(), margin.toFloat())
                    c.clipPath(droplet)
                    c.drawPath(droplet, shadePaint)
                    c.translate(0f, b)
                    c.drawPath(droplet, erasePaint)
                }
                if (innerEffect == null || innerRadius != b) {
                    innerRadius = b
                    innerEffect = RenderEffect.createBlurEffect(b, b, Shader.TileMode.DECAL)
                }
                inner.setRenderEffect(innerEffect)
                inner.alpha = pressure
            } else {
                inner.discardDisplayList()
            }
        } else {
            embedded.setRenderEffect(null)
            embedded.discardDisplayList()
            clear.setRenderEffect(null)
            clear.discardDisplayList()
            inner.discardDisplayList()
        }
        baseDirty = false
        selDirty = false
    }

    private fun optics(
        sh: RuntimeShader,
        rect: RectF,
        bevel: Float,
        amount: Float,
        compensated: Boolean,
        disp: Float,
    ): RenderEffect {
        sh.setFloatUniform("size", max(1f, rect.width()), max(1f, rect.height()))
        sh.setFloatUniform("offset", -margin - rect.left, -margin - rect.top)
        sh.setFloatUniform("radius", min(rect.width(), rect.height()) * 0.5f)
        sh.setFloatUniform("bevel", bevel)
        sh.setFloatUniform("refraction", amount)
        sh.setFloatUniform("depth", 0f)
        sh.setFloatUniform("dispersion", disp)
        sampleBounds.set(loX - margin, loY - margin, hiX - margin, hiY - margin)
        if (compensated) backdropTransform.mapRect(sampleBounds)
        sh.setFloatUniform("sampleLo", sampleBounds.left + margin, sampleBounds.top + margin)
        sh.setFloatUniform("sampleHi", sampleBounds.right + margin, sampleBounds.bottom + margin)
        return RenderEffect.createRuntimeShaderEffect(sh, "content")
    }

    private fun recordDroplet(node: RenderNode, includePill: Boolean) {
        record(node) { c ->
            c.translate(margin.toFloat(), margin.toFloat())
            c.translate(lensBounds.centerX(), lensBounds.centerY())
            c.scale(1f / selScaleX, 1f / selScaleY)
            c.translate(-lensBounds.centerX(), -lensBounds.centerY())
            drawNode(c, page)
            if (includePill) drawBaseSurfaceOnly(c)
        }
    }

    private fun drawBaseSurfaceOnly(c: Canvas) {
        val save = c.save()
        c.clipPath(outline)
        drawNode(c, base)
        c.drawPath(outline, surfacePaint)
        c.restoreToCount(save)
    }

    private fun drawBase(c: Canvas) {
        val save = c.save()
        c.clipPath(outline)
        drawNode(c, base)
        c.drawPath(outline, surfacePaint)
        if (selectionVisible && style.hasHighlight() && highlightProgress > 0.001f) {
            val op = style.highlightOpacity() / 0.75f
            plusPaint.alpha = max(0, min(255, (15f * highlightProgress * op).roundToInt()))
            c.drawPath(outline, plusPaint)
            val shader = bloomShader ?: RuntimeShader(GlassShaders.BLOOM_AGSL).also { bloomShader = it }
            shader.setFloatUniform("alpha", 0.12f * highlightProgress * op)
            shader.setFloatUniform("radius", max(1f, min(width, height) * 1.2f))
            shader.setFloatUniform("position", clamp(touchX, 0f, width.toFloat()), clamp(touchY, 0f, height.toFloat()))
            bloomPaint.shader = shader
            c.drawPath(outline, bloomPaint)
        }
        c.restoreToCount(save)
        if (style.hasHighlight()) {
            drawRim(c, bounds, lightAngle - GlassTilt.REST_ANGLE + (Math.PI / 4.0).toFloat(), style.highlightOpacity())
        }
    }

    private fun drawDroplet(c: Canvas) {
        val save = c.save()
        c.translate(lensBounds.centerX(), lensBounds.centerY())
        c.scale(selScaleX, selScaleY)
        c.translate(-lensBounds.centerX(), -lensBounds.centerY())
        if (!style.hasRefraction() && pressure <= MIN_PRESS) {
            drawWash(c)
        } else {
            val clipSave = c.save()
            c.clipPath(droplet)
            val outSave = c.save()
            c.clipOutPath(embeddedOutline)
            drawNode(c, clear)
            c.restoreToCount(outSave)
            val inSave = c.save()
            c.clipPath(embeddedOutline)
            drawNode(c, embedded)
            c.restoreToCount(inSave)
            drawWash(c)
            if (style.hasShadow() && inner.hasDisplayList()) drawNode(c, inner)
            c.restoreToCount(clipSave)
            if (style.hasHighlight()) {
                drawRim(
                    c,
                    lensBounds,
                    lightAngle + (Math.PI / 2.0).toFloat(),
                    max(0.28f, pressure) * style.highlightOpacity(),
                )
            }
        }
        c.restoreToCount(save)
    }

    private fun drawWash(c: Canvas) {
        washPaint.color = if (night) Color.WHITE else Color.BLACK
        washPaint.alpha = ((if (night) 34f else 22f) * (1f - pressure * 0.6f)).roundToInt()
        c.drawPath(droplet, washPaint)
    }

    private fun drawRim(c: Canvas, rect: RectF, angle: Float, alpha: Float) {
        if (rect.isEmpty || alpha <= 0.001f) return
        val shader = rimShader ?: RuntimeShader(GlassShaders.RIM_AGSL).also { rimShader = it }
        shader.setFloatUniform("size", rect.width(), rect.height())
        shader.setFloatUniform("strokeWidth", density * 0.9f)
        shader.setFloatUniform("blurRadius", density * 0.45f)
        shader.setFloatUniform("direction", cos(angle.toDouble()).toFloat(), sin(angle.toDouble()).toFloat())
        shader.setFloatUniform("alpha", min(1f, alpha * 0.72f))
        rimPaint.shader = shader
        val s = c.save()
        c.translate(rect.left, rect.top)
        c.drawRect(0f, 0f, rect.width(), rect.height(), rimPaint)
        c.restoreToCount(s)
    }

    private fun record(node: RenderNode, action: CanvasAction) {
        val w = width + 2 * margin
        val h = height + 2 * margin
        node.setPosition(0, 0, w, h)
        val c = node.beginRecording(w, h)
        try {
            action.run(c)
        } finally {
            node.endRecording()
        }
    }

    private fun drawNode(c: Canvas, node: RenderNode) {
        val s = c.save()
        c.translate(-margin.toFloat(), -margin.toFloat())
        c.drawRenderNode(node)
        c.restoreToCount(s)
    }

    private fun setPillPath(path: Path, rect: RectF) {
        path.reset()
        if (!rect.isEmpty) {
            val r = min(rect.width(), rect.height()) * 0.5f
            path.addRoundRect(rect, r, r, Path.Direction.CW)
        }
    }

    private fun fail(t: Throwable) {
        broken = true
        release()
        State.log("GlassRenderer fallback: ${t.javaClass.simpleName} ${t.message}")
    }

    fun release() {
        ready = false
        for (n in arrayOf(page, base, embedded, clear, shadow, inner)) {
            n.setRenderEffect(null)
            n.discardDisplayList()
        }
        bloomPaint.shader = null
        rimPaint.shader = null
        lensShader = null
        dropletShader = null
        bloomShader = null
        rimShader = null
        capture = null
        blurEffect = null
        saturationEffect = null
        shadowEffect = null
        innerEffect = null
        invalidateMaterials()
    }

    companion object {
        private const val MIN_PRESS = 0.001f

        private fun hasVisibleWebView(v: View?): Boolean {
            if (v == null || v.visibility != View.VISIBLE) return false
            if (v.javaClass.name.contains("WebView")) return true
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) {
                    if (hasVisibleWebView(v.getChildAt(i))) return true
                }
            }
            return false
        }

        private fun clamp(v: Float, lo: Float, hi: Float): Float = max(lo, min(hi, v))
    }
}
