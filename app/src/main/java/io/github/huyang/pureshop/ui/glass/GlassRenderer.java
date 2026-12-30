package io.github.huyang.pureshop.ui.glass;

import android.annotation.TargetApi;
import android.graphics.BlendMode;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.view.View;
import io.github.huyang.pureshop.core.State;
import io.github.huyang.pureshop.ui.FloatingBarStyle;

/**
 * Android 13+ AGSL liquid-glass renderer:
 * page -> vibrancy -> blur -> SDF lens refraction -> tinted surface -> directional specular rim
 * + raised droplet lens with 7-band chromatic dispersion + inner/outer soft shadows.
 */
@TargetApi(33)
public final class GlassRenderer {
    private static final float MIN_PRESS = 0.001f;

    private final RenderNode page = new RenderNode("PureShop.Glass.Page");
    private final RenderNode base = new RenderNode("PureShop.Glass.Base");
    private final RenderNode embedded = new RenderNode("PureShop.Glass.Droplet");
    private final RenderNode clear = new RenderNode("PureShop.Glass.Clear");
    private final RenderNode shadow = new RenderNode("PureShop.Glass.Shadow");
    private final RenderNode inner = new RenderNode("PureShop.Glass.Inner");

    private final int[] srcLoc = new int[2];
    private final RectF bounds = new RectF();
    private final RectF lensBounds = new RectF();
    private final RectF sampleBounds = new RectF();
    private final Path outline = new Path();
    private final Path droplet = new Path();
    private final Path embeddedOutline = new Path();
    private final Matrix backdropTransform = new Matrix();

    private final Paint surfacePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint washPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint erasePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint plusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private RuntimeShader lensShader;
    private RuntimeShader dropletShader;
    private RuntimeShader bloomShader;
    private RuntimeShader rimShader;
    private GlassSourceCapture capture;
    private RenderEffect blurEffect;
    private RenderEffect saturationEffect;
    private RenderEffect shadowEffect;
    private RenderEffect innerEffect;
    private float blurRadius = Float.NaN;
    private float shadowRadius = Float.NaN;
    private float innerRadius = Float.NaN;

    private int width = 0, height = 0, margin = 0;
    private float density = 1f;
    private boolean night = false;
    private FloatingBarStyle style = FloatingBarStyle.defaults();
    private float lightAngle = GlassTilt.REST_ANGLE;
    private float pressure = 0f, highlightProgress = 0f, touchX = 0f, touchY = 0f;
    private boolean selectionVisible = false;
    private float selScaleX = 1f, selScaleY = 1f;
    private float loX = 0.5f, loY = 0.5f, hiX = 0.5f, hiY = 0.5f;
    private float lastPageX = Float.NaN, lastPageY = Float.NaN;
    private boolean baseDirty = true, selDirty = true, ready = false, broken = false;
    private boolean webViewMode = false;

    public GlassRenderer() {
        erasePaint.setBlendMode(BlendMode.CLEAR);
        plusPaint.setColor(Color.WHITE);
        plusPaint.setBlendMode(BlendMode.PLUS);
        rimPaint.setBlendMode(BlendMode.PLUS);
        bloomPaint.setBlendMode(BlendMode.PLUS);
    }

    public boolean isBroken() { return broken; }

    public void configure(int w, int h, float d, FloatingBarStyle s, boolean n, int m) {
        if (width == w && height == h && density == d && style.equals(s) && night == n && margin == m) return;
        ready = false;
        width = w;
        height = h;
        density = d;
        style = s;
        night = n;
        margin = m;
        blurEffect = null;
        shadowEffect = null;
        innerEffect = null;
        saturationEffect = null;
        baseDirty = true;
        selDirty = true;
    }

    public void updateMotion(GlassBarMotion m) {
        float nextP = style.press ? clamp(m.progress(), 0f, 1f) : 0f;
        float nextH = style.press ? clamp(m.highlight(), 0f, 1f) : 0f;
        float cx = m.selectionVisible() ? m.selectionCenterX() : m.touchX;
        float cy = m.selectionVisible() ? m.selectionRect.centerY() : m.touchY;
        if (pressure != nextP || highlightProgress != nextH || touchX != cx || touchY != cy) {
            if (pressure != nextP) baseDirty = true;
            pressure = nextP;
            highlightProgress = nextH;
            touchX = cx;
            touchY = cy;
            selDirty = true;
        }
        float sx = Float.isFinite(m.scaleX()) ? clamp(m.scaleX(), 0.5f, GlassBarMotion.MAX_SCALE_X) : 1f;
        float sy = Float.isFinite(m.scaleY()) ? clamp(m.scaleY(), 0.5f, GlassBarMotion.MAX_SCALE_Y) : 1f;
        if (!lensBounds.equals(m.selectionRect) || selectionVisible != m.selectionVisible()
            || selScaleX != sx || selScaleY != sy) {
            if (selectionVisible != m.selectionVisible()) baseDirty = true;
            lensBounds.set(m.selectionRect);
            selectionVisible = m.selectionVisible();
            selScaleX = sx;
            selScaleY = sy;
            selDirty = true;
        }
    }

    public void setLightAngle(float angle) {
        this.lightAngle = angle;
    }

    public void clearSource() {
        ready = false;
        page.discardDisplayList();
        invalidateMaterials();
    }

    public void invalidateMaterials() {
        baseDirty = true;
        selDirty = true;
    }

    private static boolean hasVisibleWebView(View v) {
        if (v == null || v.getVisibility() != View.VISIBLE) return false;
        String cn = v.getClass().getName();
        if (cn.contains("WebView")) return true;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (hasVisibleWebView(vg.getChildAt(i))) return true;
            }
        }
        return false;
    }

    public boolean prepare(View source, int screenX, int screenY) {
        if (broken || width <= 0 || height <= 0) return false;
        try {
            int bg = night ? 0xFF111111 : 0xFFF7F7F7;
            boolean updated = false;
            if (source == null || hasVisibleWebView(source)) {
                // Avoid re-recording live Chromium/Mecox WebView display lists via drawChild on every preDraw,
                // which double-invokes the WebView HWUI functor and causes visible screen/bar flicker.
                if (!ready || !webViewMode || !page.hasDisplayList()) {
                    loX = 0.5f;
                    loY = 0.5f;
                    hiX = width + 2 * margin - 0.5f;
                    hiY = height + 2 * margin - 0.5f;
                    record(page, c -> c.drawColor(bg));
                    webViewMode = true;
                    ready = true;
                    invalidateMaterials();
                    updated = true;
                }
            } else if (source.isAttachedToWindow() && source.isShown() && source.getWidth() > 0 && source.getHeight() > 0) {
                boolean leftWebView = webViewMode;
                webViewMode = false;
                source.getLocationOnScreen(srcLoc);
                float dx = screenX - srcLoc[0];
                float dy = screenY - srcLoc[1];
                int cw = width + 2 * margin;
                int ch = height + 2 * margin;
                float lx = Math.min(cw - 0.5f, Math.max(0.5f, margin - dx + 0.5f));
                float ly = Math.min(ch - 0.5f, Math.max(0.5f, margin - dy + 0.5f));
                float hx = Math.max(lx, Math.min(cw - 0.5f, margin - dx + source.getWidth() - 0.5f));
                float hy = Math.max(ly, Math.min(ch - 0.5f, margin - dy + source.getHeight() - 0.5f));
                if (lx != loX || ly != loY || hx != hiX || hy != hiY) {
                    ready = false;
                    invalidateMaterials();
                }
                loX = lx;
                loY = ly;
                hiX = hx;
                hiY = hy;
                if (!ready || leftWebView || dx != lastPageX || dy != lastPageY || source.isDirty() || !page.hasDisplayList()) {
                    lastPageX = dx;
                    lastPageY = dy;
                    if (capture == null) capture = new GlassSourceCapture(source.getContext().getApplicationContext());
                    record(page, c -> {
                        c.drawColor(bg);
                        c.translate(margin - dx, margin - dy);
                        c.clipRect(0, 0, source.getWidth(), source.getHeight());
                        capture.record(c, source);
                    });
                    updated = true;
                }
                ready = true;
            }
            return updated;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    public boolean draw(Canvas canvas) {
        if (!ready || broken || !canvas.isHardwareAccelerated() || !page.hasDisplayList()) return false;
        try {
            ensureMaterials();
            if (style.hasShadow() && shadow.hasDisplayList()) drawNode(canvas, shadow);
            drawBase(canvas);
            if (selectionVisible) drawDroplet(canvas);
            return true;
        } catch (Throwable t) {
            fail(t);
            return false;
        }
    }

    private void ensureMaterials() {
        if (!base.hasDisplayList() || (style.hasShadow() && !shadow.hasDisplayList())) baseDirty = true;
        if (selectionVisible && (style.hasRefraction() || pressure > MIN_PRESS)
            && (!embedded.hasDisplayList() || !clear.hasDisplayList()
                || (style.hasShadow() && pressure > MIN_PRESS && !inner.hasDisplayList()))) {
            selDirty = true;
        }
        if (baseDirty || selDirty) updateMaterials();
    }

    private void updateMaterials() {
        if (baseDirty) {
            bounds.set(0f, 0f, width, height);
            setPillPath(outline, bounds);
            surfacePaint.setColor(night ? 0x66292A2D : 0x66F5F5FA);
            surfacePaint.setAlpha(Math.max(0, Math.min(255, Math.round(255f * style.surfaceOpacity()))));

            if (saturationEffect == null) {
                ColorMatrix cm = new ColorMatrix();
                cm.setSaturation(night ? 1.25f : 1.35f);
                saturationEffect = RenderEffect.createColorFilterEffect(new ColorMatrixColorFilter(cm));
            }
            RenderEffect eff = saturationEffect;
            if (style.hasBlur()) {
                float r = style.blurRadiusDp() * density;
                if (blurEffect == null || blurRadius != r) {
                    blurRadius = r;
                    blurEffect = RenderEffect.createBlurEffect(r, r, saturationEffect, Shader.TileMode.CLAMP);
                }
                eff = blurEffect;
            }
            if (style.hasRefraction()) {
                if (lensShader == null) lensShader = new RuntimeShader(GlassShaders.LENS_AGSL);
                float bevel = 16f * density * style.refractionScale();
                float amount = -32f * density * style.refractionScale();
                eff = RenderEffect.createChainEffect(optics(lensShader, bounds, bevel, amount, false, 0f), eff);
            }
            base.setRenderEffect(eff);
            record(base, c -> c.drawRenderNode(page));

            if (style.hasShadow()) {
                shadePaint.setColor(night ? 0x33000000 : 0x1F000000);
                shadePaint.setAlpha(Math.max(0, Math.min(255, Math.round(shadePaint.getAlpha() * style.shadowScale()))));
                float off = 4f * density;
                float blur = 20f * density;
                record(shadow, c -> {
                    c.translate(margin, margin + off);
                    c.drawPath(outline, shadePaint);
                });
                if (shadowEffect == null || shadowRadius != blur) {
                    shadowRadius = blur;
                    shadowEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.DECAL);
                }
                shadow.setRenderEffect(shadowEffect);
            } else {
                shadow.discardDisplayList();
            }
        }

        setPillPath(droplet, lensBounds);
        backdropTransform.setScale(1f / selScaleX, 1f / selScaleY, lensBounds.centerX(), lensBounds.centerY());
        outline.transform(backdropTransform, embeddedOutline);

        if (selectionVisible && (style.hasRefraction() || pressure > MIN_PRESS)) {
            recordDroplet(embedded, true);
            recordDroplet(clear, false);
            RenderEffect dropEff = null;
            if (style.hasRefraction()) {
                if (dropletShader == null) dropletShader = new RuntimeShader(GlassShaders.LENS_AGSL);
                dropEff = optics(dropletShader, lensBounds,
                    7f * density * style.refractionScale(),
                    -9.8f * density * style.refractionScale(),
                    true, 1f);
            }
            embedded.setRenderEffect(dropEff);
            clear.setRenderEffect(dropEff);

            if (style.hasShadow() && pressure > MIN_PRESS) {
                float b = 8f * density * pressure;
                shadePaint.setColor(0x28000000);
                shadePaint.setAlpha(Math.max(0, Math.min(255, Math.round(shadePaint.getAlpha() * style.shadowScale()))));
                record(inner, c -> {
                    c.translate(margin, margin);
                    c.clipPath(droplet);
                    c.drawPath(droplet, shadePaint);
                    c.translate(0f, b);
                    c.drawPath(droplet, erasePaint);
                });
                if (innerEffect == null || innerRadius != b) {
                    innerRadius = b;
                    innerEffect = RenderEffect.createBlurEffect(b, b, Shader.TileMode.DECAL);
                }
                inner.setRenderEffect(innerEffect);
                inner.setAlpha(pressure);
            } else {
                inner.discardDisplayList();
            }
        } else {
            embedded.setRenderEffect(null);
            embedded.discardDisplayList();
            clear.setRenderEffect(null);
            clear.discardDisplayList();
            inner.discardDisplayList();
        }
        baseDirty = false;
        selDirty = false;
    }

    private RenderEffect optics(RuntimeShader sh, RectF rect, float bevel, float amount, boolean compensated, float disp) {
        sh.setFloatUniform("size", Math.max(1f, rect.width()), Math.max(1f, rect.height()));
        sh.setFloatUniform("offset", -margin - rect.left, -margin - rect.top);
        sh.setFloatUniform("radius", Math.min(rect.width(), rect.height()) * 0.5f);
        sh.setFloatUniform("bevel", bevel);
        sh.setFloatUniform("refraction", amount);
        sh.setFloatUniform("depth", 0f);
        sh.setFloatUniform("dispersion", disp);
        sampleBounds.set(loX - margin, loY - margin, hiX - margin, hiY - margin);
        if (compensated) backdropTransform.mapRect(sampleBounds);
        sh.setFloatUniform("sampleLo", sampleBounds.left + margin, sampleBounds.top + margin);
        sh.setFloatUniform("sampleHi", sampleBounds.right + margin, sampleBounds.bottom + margin);
        return RenderEffect.createRuntimeShaderEffect(sh, "content");
    }

    private void recordDroplet(RenderNode node, boolean includePill) {
        record(node, c -> {
            c.translate(margin, margin);
            c.translate(lensBounds.centerX(), lensBounds.centerY());
            c.scale(1f / selScaleX, 1f / selScaleY);
            c.translate(-lensBounds.centerX(), -lensBounds.centerY());
            drawNode(c, page);
            if (includePill) drawBaseSurfaceOnly(c);
        });
    }

    private void drawBaseSurfaceOnly(Canvas c) {
        int save = c.save();
        c.clipPath(outline);
        drawNode(c, base);
        c.drawPath(outline, surfacePaint);
        c.restoreToCount(save);
    }

    private void drawBase(Canvas c) {
        int save = c.save();
        c.clipPath(outline);
        drawNode(c, base);
        c.drawPath(outline, surfacePaint);
        if (selectionVisible && style.hasHighlight() && highlightProgress > 0.001f) {
            float op = style.highlightOpacity() / 0.75f;
            plusPaint.setAlpha(Math.max(0, Math.min(255, Math.round(15f * highlightProgress * op))));
            c.drawPath(outline, plusPaint);
            if (bloomShader == null) bloomShader = new RuntimeShader(GlassShaders.BLOOM_AGSL);
            bloomShader.setFloatUniform("alpha", 0.12f * highlightProgress * op);
            bloomShader.setFloatUniform("radius", Math.max(1f, Math.min(width, height) * 1.2f));
            bloomShader.setFloatUniform("position", clamp(touchX, 0f, width), clamp(touchY, 0f, height));
            bloomPaint.setShader(bloomShader);
            c.drawPath(outline, bloomPaint);
        }
        c.restoreToCount(save);
        if (style.hasHighlight()) {
            drawRim(c, bounds, lightAngle - GlassTilt.REST_ANGLE + (float) (Math.PI / 4.0), style.highlightOpacity());
        }
    }

    private void drawDroplet(Canvas c) {
        int save = c.save();
        c.translate(lensBounds.centerX(), lensBounds.centerY());
        c.scale(selScaleX, selScaleY);
        c.translate(-lensBounds.centerX(), -lensBounds.centerY());
        if (!style.hasRefraction() && pressure <= MIN_PRESS) {
            drawWash(c);
        } else {
            int clipSave = c.save();
            c.clipPath(droplet);
            int outSave = c.save();
            c.clipOutPath(embeddedOutline);
            drawNode(c, clear);
            c.restoreToCount(outSave);
            int inSave = c.save();
            c.clipPath(embeddedOutline);
            drawNode(c, embedded);
            c.restoreToCount(inSave);
            drawWash(c);
            if (style.hasShadow() && inner.hasDisplayList()) drawNode(c, inner);
            c.restoreToCount(clipSave);
            if (style.hasHighlight()) {
                drawRim(c, lensBounds, lightAngle + (float) (Math.PI / 2.0),
                    Math.max(0.28f, pressure) * style.highlightOpacity());
            }
        }
        c.restoreToCount(save);
    }

    private void drawWash(Canvas c) {
        washPaint.setColor(night ? Color.WHITE : Color.BLACK);
        washPaint.setAlpha(Math.round((night ? 34f : 22f) * (1f - pressure * 0.6f)));
        c.drawPath(droplet, washPaint);
    }

    private void drawRim(Canvas c, RectF rect, float angle, float alpha) {
        if (rect.isEmpty() || alpha <= 0.001f) return;
        if (rimShader == null) rimShader = new RuntimeShader(GlassShaders.RIM_AGSL);
        rimShader.setFloatUniform("size", rect.width(), rect.height());
        rimShader.setFloatUniform("strokeWidth", density * 0.9f);
        rimShader.setFloatUniform("blurRadius", density * 0.45f);
        rimShader.setFloatUniform("direction", (float) Math.cos(angle), (float) Math.sin(angle));
        rimShader.setFloatUniform("alpha", Math.min(1f, alpha * 0.72f));
        rimPaint.setShader(rimShader);
        int s = c.save();
        c.translate(rect.left, rect.top);
        c.drawRect(0f, 0f, rect.width(), rect.height(), rimPaint);
        c.restoreToCount(s);
    }

    private interface CanvasAction { void run(Canvas c); }

    private void record(RenderNode node, CanvasAction action) {
        int w = width + 2 * margin;
        int h = height + 2 * margin;
        node.setPosition(0, 0, w, h);
        Canvas c = node.beginRecording(w, h);
        try { action.run(c); } finally { node.endRecording(); }
    }

    private void drawNode(Canvas c, RenderNode node) {
        int s = c.save();
        c.translate(-margin, -margin);
        c.drawRenderNode(node);
        c.restoreToCount(s);
    }

    private void setPillPath(Path path, RectF rect) {
        path.reset();
        if (!rect.isEmpty()) {
            float r = Math.min(rect.width(), rect.height()) * 0.5f;
            path.addRoundRect(rect, r, r, Path.Direction.CW);
        }
    }

    private void fail(Throwable t) {
        broken = true;
        release();
        State.log("GlassRenderer fallback: " + t.getClass().getSimpleName() + " " + t.getMessage());
    }

    public void release() {
        ready = false;
        for (RenderNode n : new RenderNode[]{page, base, embedded, clear, shadow, inner}) {
            n.setRenderEffect(null);
            n.discardDisplayList();
        }
        bloomPaint.setShader(null);
        rimPaint.setShader(null);
        lensShader = null;
        dropletShader = null;
        bloomShader = null;
        rimShader = null;
        capture = null;
        blurEffect = null;
        saturationEffect = null;
        shadowEffect = null;
        innerEffect = null;
        invalidateMaterials();
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
