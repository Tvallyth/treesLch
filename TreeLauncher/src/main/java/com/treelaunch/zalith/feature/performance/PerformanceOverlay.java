package com.treelaunch.zalith.feature.performance;

import android.view.Choreographer;
import android.view.View;
import android.widget.TextView;

/**
 * Lightweight frame-rate overlay driven by Choreographer. Measures the rate at which the
 * Android UI/game view receives frame callbacks; it is a rendering-cadence indicator, not a
 * guarantee of Minecraft's internal tick rate.
 */
public class PerformanceOverlay {
    private final TextView view;
    private Choreographer.FrameCallback callback;
    private long frames;
    private long lastNanos;

    public PerformanceOverlay(TextView view) {
        this.view = view;
    }

    public void start() {
        if (view == null || callback != null) return;
        frames = 0;
        lastNanos = System.nanoTime();
        callback = new Choreographer.FrameCallback() {
            @Override
            public void doFrame(long frameTimeNanos) {
                frames++;
                long now = System.nanoTime();
                long elapsed = now - lastNanos;
                if (elapsed >= 1_000_000_000L) {
                    long fps = Math.round(frames * 1_000_000_000.0 / elapsed);
                    view.setText(fps + " FPS");
                    frames = 0;
                    lastNanos = now;
                }
                Choreographer.getInstance().postFrameCallback(this);
            }
        };
        view.setVisibility(View.VISIBLE);
        Choreographer.getInstance().postFrameCallback(callback);
    }

    public void stop() {
        if (callback != null) {
            Choreographer.getInstance().removeFrameCallback(callback);
            callback = null;
        }
        if (view != null) view.setVisibility(View.GONE);
    }
}
