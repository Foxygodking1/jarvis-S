package com.jarvis.app;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Path;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Display;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityEvent;

public class JarvisService extends AccessibilityService {
    public static JarvisService instance;
    private final Handler h = new Handler(Looper.getMainLooper());

    @Override public void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() {}
    @Override public boolean onUnbind(Intent i) { instance = null; return super.onUnbind(i); }

    /** Coordenadas relativas (0..1) a la pantalla actual, vertical u horizontal. */
    public void swipe(float x1, float y1, float x2, float y2, long ms, long delay) {
        h.postDelayed(() -> {
            int w = getResources().getDisplayMetrics().widthPixels;
            int hh = getResources().getDisplayMetrics().heightPixels;
            Path p = new Path();
            p.moveTo(x1 * w, y1 * hh);
            p.lineTo(x2 * w, y2 * hh);
            dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, ms)).build(), null, null);
        }, delay);
    }

    public void scroll(int times, long firstDelay, long interval, boolean down) {
        for (int i = 0; i < times; i++) {
            long d = firstDelay + i * interval;
            if (down) swipe(0.5f, 0.75f, 0.5f, 0.25f, 300, d);
            else swipe(0.5f, 0.25f, 0.5f, 0.75f, 300, d);
        }
    }

    public void move(String dir, long delay) {
        float x = Prefs.getInt(this, "joy_x", 18) / 100f;
        float y = Prefs.getInt(this, "joy_y", 72) / 100f;
        float dx = 0, dy = 0;
        switch (dir) {
            case "adelante": dy = -0.15f; break;
            case "atras": dy = 0.15f; break;
            case "izquierda": dx = -0.08f; break;
            case "derecha": dx = 0.08f; break;
        }
        swipe(x, y, x + dx, y + dy, 1500, delay);
    }

    public void tapPx(int x, int y) {
        h.post(() -> {
            Path p = new Path();
            p.moveTo(x, y);
            dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
        });
    }

    public void tap(float nx, float ny) {
        DisplayMetrics m = getResources().getDisplayMetrics();
        tapPx((int) (nx * m.widthPixels), (int) (ny * m.heightPixels));
    }

    /** Captura la pantalla (Android 11+). Llamar desde un hilo que no sea el principal. */
    public Bitmap screenshot(long timeoutMs) {
        if (Build.VERSION.SDK_INT < 30) return null;
        final Bitmap[] out = new Bitmap[1];
        final CountDownLatch latch = new CountDownLatch(1);
        try {
            takeScreenshot(Display.DEFAULT_DISPLAY, getMainExecutor(), new TakeScreenshotCallback() {
                @Override public void onSuccess(ScreenshotResult r) {
                    try {
                        Bitmap hw = Bitmap.wrapHardwareBuffer(r.getHardwareBuffer(), r.getColorSpace());
                        if (hw != null) out[0] = hw.copy(Bitmap.Config.ARGB_8888, false);
                        r.getHardwareBuffer().close();
                    } catch (Exception ignored) {}
                    latch.countDown();
                }
                @Override public void onFailure(int code) { latch.countDown(); }
            });
            latch.await(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception ignored) {}
        return out[0];
    }

    public void cancelAll() { h.removeCallbacksAndMessages(null); }
    public void home() { performGlobalAction(GLOBAL_ACTION_HOME); }
    public void back() { performGlobalAction(GLOBAL_ACTION_BACK); }
    public void recents() { performGlobalAction(GLOBAL_ACTION_RECENTS); }
    public void notifications() { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); }
    public boolean screenshot() { return performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT); }
    public boolean lock() { return performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN); }
}
