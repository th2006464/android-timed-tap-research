package com.foxtang.miaosha;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.List;

public final class TapService extends AccessibilityService {
    static TapService connected;
    private final TapRunner runner = new TapRunner();
    private String status = "等待任务";
    private boolean inFlight;
    private WindowManager windows;
    private View toolbar;
    private View picker;
    private PointMarkers markers;
    private PointStore store;

    @Override protected void onServiceConnected() {
        windows = (WindowManager) getSystemService(WINDOW_SERVICE);
        store = new PointStore(this);
        connected = this;
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}
    @Override public void onInterrupt() { cancel(); }

    @Override public boolean onUnbind(Intent intent) {
        disconnect();
        return super.onUnbind(intent);
    }

    @Override public void onDestroy() {
        disconnect();
        super.onDestroy();
    }

    private void disconnect() {
        runner.cancel();
        hideOverlays();
        if (connected == this) connected = null;
    }

    @Override public void onConfigurationChanged(Configuration config) {
        super.onConfigurationChanged(config);
        refreshMarkers();
    }

    boolean isActive() {
        return runner.isActive();
    }

    String status() {
        return status;
    }

    void cancel() {
        runner.cancel();
    }

    void arm(List<TapSequence.Point> points, long firstWallTime) {
        if (isActive()) throw new IllegalStateException("请先取消当前任务");
        if (inFlight) throw new IllegalStateException("请等待上一手势结束");
        Point size = displaySize();
        for (TapSequence.Point point : points) {
            if (point.width != size.x || point.height != size.y) {
                throw new IllegalArgumentException("屏幕方向或尺寸已变化，请重新选点");
            }
        }
        List<TapSequence.Step> steps = TapSequence.plan(points);
        showMarkers();
        runner.start(steps, firstWallTime, this::dispatch, failure ->
                status = failure == null ? "已完成 · " + steps.size() + " 次点击" : failure);
        hidePicker();
        hideToolbar();
        status = "已安排 · 首击 " + TaskTime.format(firstWallTime, "MM-dd HH:mm:ss.SSS");
    }

    private void dispatch(TapSequence.Step step, long plannedUptime, TapRunner.Completion callback) {
        Point current = displaySize();
        TapSequence.Point target = step.point;
        if (current.x != target.width || current.y != target.height) {
            callback.done("屏幕方向或尺寸已变化，任务已停止");
            return;
        }
        PowerManager power = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        if (!power.isInteractive() || keyguard.isKeyguardLocked()) {
            callback.done("屏幕未解锁，任务已停止");
            return;
        }
        Path path = new Path();
        path.moveTo(target.x, target.y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0, 25)).build();
        inFlight = true;
        boolean accepted;
        try {
            accepted = dispatchGesture(gesture, new GestureResultCallback() {
                @Override public void onCompleted(GestureDescription description) {
                    inFlight = false;
                    callback.done(null);
                }

                @Override public void onCancelled(GestureDescription description) {
                    inFlight = false;
                    callback.done("手势被系统或其他触摸取消");
                }
            }, null);
        } catch (RuntimeException failure) {
            inFlight = false;
            throw failure;
        }
        if (!accepted) {
            inFlight = false;
            callback.done("Android 拒绝了手势");
        }
    }

    void showToolbar() {
        if (isActive()) throw new IllegalStateException("请先取消当前任务");
        showMarkers();
        if (toolbar != null) return;
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), 0, dp(6), 0);
        bar.setBackgroundColor(0xff18283a);
        Button select = new Button(this);
        select.setText("添加点击点");
        select.setOnClickListener(v -> showPicker());
        bar.addView(select);
        Button close = new Button(this);
        close.setText("隐藏");
        close.setOnClickListener(v -> hideOverlays());
        bar.addView(close);
        WindowManager.LayoutParams p = params(-2, -2);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        windows.addView(bar, p);
        toolbar = bar;
    }

    private void showPicker() {
        if (picker != null || isActive()) return;
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(0x22152230);
        Button close = new Button(this);
        close.setText("完成选点");
        close.setOnClickListener(v -> hidePicker());
        overlay.addView(close, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.RIGHT));
        Toast.makeText(this, "轻触屏幕添加点，结束后点「完成选点」", Toast.LENGTH_SHORT).show();
        overlay.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) record(event);
            return true;
        });
        WindowManager.LayoutParams p = params(-1, -1);
        windows.addView(overlay, p);
        picker = overlay;
    }

    private void showMarkers() {
        if (markers == null) {
            PointMarkers view = new PointMarkers();
            WindowManager.LayoutParams p = params(-1, -1);
            p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            p.setTitle("秒杀助手点位");
            view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            windows.addView(view, p);
            markers = view;
        }
        refreshMarkers();
    }

    void refreshMarkers() {
        if (markers == null) return;
        markers.points = store.load(false);
        markers.invalidate();
    }

    void hideOverlays() {
        hidePicker();
        hideToolbar();
        if (markers != null) {
            windows.removeView(markers);
            markers = null;
        }
    }

    private final class PointMarkers extends View {
        private List<TapSequence.Point> points = java.util.Collections.emptyList();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] location = new int[2];

        PointMarkers() {
            super(TapService.this);
        }

        @Override protected void onDraw(Canvas canvas) {
            getLocationOnScreen(location);
            Point size = displaySize();
            paint.setTextSize(dp(12));
            paint.setTextAlign(Paint.Align.CENTER);
            for (int i = 0; i < points.size(); i++) {
                TapSequence.Point point = points.get(i);
                if (point.width != size.x || point.height != size.y) continue;
                float x = point.x - location[0];
                float y = point.y - location[1];
                paint.setColor(0xfff0f7ff);
                canvas.drawCircle(x, y, dp(16), paint);
                paint.setColor(0xee2444a8);
                canvas.drawCircle(x, y, dp(14), paint);
                paint.setColor(0xffffffff);
                canvas.drawText(String.valueOf(i + 1), x, y - (paint.ascent() + paint.descent()) / 2, paint);
            }
        }
    }

    private void record(MotionEvent event) {
        Point size = displaySize();
        List<TapSequence.Point> points = store.load(false);
        try {
            if (points.size() >= TapSequence.MAX_POINTS) {
                throw new IllegalArgumentException("已达到 30 个点击点上限");
            }
            points.add(new TapSequence.Point((int) event.getRawX(), (int) event.getRawY(),
                    size.x, size.y, PointStore.DEFAULT_INTERVAL, 1));
            store.save(false, points);
            refreshMarkers();
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private Point displaySize() {
        Point result = new Point();
        windows.getDefaultDisplay().getRealSize(result);
        return result;
    }

    private WindowManager.LayoutParams params(int width, int height) {
        return new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
    }

    private void hideToolbar() {
        if (toolbar == null) return;
        windows.removeView(toolbar);
        toolbar = null;
    }

    private void hidePicker() {
        if (picker == null) return;
        windows.removeView(picker);
        picker = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
