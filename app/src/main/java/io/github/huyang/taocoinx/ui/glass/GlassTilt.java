package io.github.huyang.taocoinx.ui.glass;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.Surface;

/**
 * Gravity-projected light direction for liquid-glass specular rim highlights.
 * Only registered while the bar is visible on screen.
 */
public final class GlassTilt implements SensorEventListener {
    public static final float REST_ANGLE = (float) (-Math.PI / 2.0);
    private static final float ANGLE_STEP = (float) (3.0 * Math.PI / 180.0);

    public interface RotationProvider { int getRotation(); }
    public interface AngleListener { void onAngle(float angle); }

    private final SensorManager manager;
    private final Sensor sensor;
    private final RotationProvider rotationProvider;
    private final AngleListener listener;
    private final float[] matrix = new float[9];

    private boolean registered = false;
    private boolean failed = false;
    private boolean initialized = false;
    private float smoothX = 0f, smoothY = 0f;
    private float angle = REST_ANGLE;

    public GlassTilt(Context ctx, RotationProvider rotationProvider, AngleListener listener) {
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        this.manager = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        Sensor s = null;
        if (manager != null) {
            s = manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR);
            if (s == null) s = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        }
        this.sensor = s;
        this.rotationProvider = rotationProvider;
        this.listener = listener;
    }

    public void setActive(boolean active) {
        if (!active) {
            if (registered && manager != null) {
                try { manager.unregisterListener(this); } catch (Throwable ignored) {}
            }
            registered = false;
            initialized = false;
        } else if (!registered && !failed && sensor != null && manager != null) {
            try {
                registered = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
                if (!registered) failed = true;
            } catch (Throwable t) {
                failed = true;
            }
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (!registered || event == null || event.values == null) return;
        SensorManager.getRotationMatrixFromVector(matrix, event.values);
        float x = -matrix[6];
        float y = -matrix[7];
        float sx, sy;
        int rot = rotationProvider.getRotation();
        switch (rot) {
            case Surface.ROTATION_90: sx = y; sy = -x; break;
            case Surface.ROTATION_180: sx = -x; sy = -y; break;
            case Surface.ROTATION_270: sx = -y; sy = x; break;
            default: sx = x; sy = y; break;
        }
        if (!initialized) {
            smoothX = sx;
            smoothY = sy;
            initialized = true;
        } else {
            smoothX += (sx - smoothX) * 0.15f;
            smoothY += (sy - smoothY) * 0.15f;
        }
        float next = quantizedAngle(smoothX, smoothY);
        if (next != angle) {
            angle = next;
            listener.onAngle(next);
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int accuracy) {}

    private static float quantizedAngle(float x, float y) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || x * x + y * y <= 0.01f) return REST_ANGLE;
        return Math.round(Math.atan2(y, x) / ANGLE_STEP) * ANGLE_STEP;
    }
}
