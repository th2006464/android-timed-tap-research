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
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.FrameLayout;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TapService extends AccessibilityService {
    static TapService connected;
    private static boolean appForeground;
    private final TapRunner runner = new TapRunner();
    private String status = "等待任务";
    private boolean inFlight;
    private WindowManager windows;
    private LinearLayout toolbar;
    private LinearLayout editingControls;
    private LinearLayout runningControls;
    private WindowManager.LayoutParams toolbarParams;
    private Button pauseButton;
    private View picker;
    private PointMarkers markers;
    private final List<View> dragHandles = new ArrayList<>();
    private PointStore store;
    private ClockBadge floatingClock;
    private long scheduledFirstPress;
    private boolean firstGestureSent;
    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private final Runnable clockUpdate = new Runnable() {
        @Override public void run() {
            if (floatingClock == null || appForeground) return;
            long now = System.currentTimeMillis();
            floatingClock.update(now, scheduledFirstPress, clockStatus());
            clockHandler.postDelayed(this, 100 - now % 100);
        }
    };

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
        if (!isActive()) updateToolbar();
    }

    boolean isActive() {
        return runner.isActive();
    }

    String status() {
        return status;
    }

    private void cancel() {
        runner.cancel();
    }

    private void startCurrentTask() {
        try {
            TaskDraft draft = store.loadDraft();
            String name = draft == null ? store.selectedTask() : draft.name;
            if (name.isEmpty()) throw new IllegalArgumentException("请先创建或加载任务");
            List<TapSequence.Point> points = store.load();
            if (points.isEmpty()) throw new IllegalArgumentException("请先用侧栏 ＋ 添加点击点");
            TapTask task = draft == null ? store.loadTask(name) : draft.settings(store.advance());
            arm(name, points, task);
        } catch (IllegalArgumentException | IllegalStateException error) {
            status = error.getMessage();
            Toast.makeText(this, status, Toast.LENGTH_LONG).show();
        }
    }

    long scheduledFirstPress() {
        return scheduledFirstPress;
    }

    String clockStatus() {
        if (!runner.isActive()) return "";
        if (runner.isPaused()) return "已暂停";
        if (firstGestureSent) {
            if (scheduledFirstPress == 0) {
                long remaining = runner.remainingBeforeNext();
                if (remaining >= 0) return "运行中 · " + TaskTime.secondsRemaining(remaining) + "s";
            }
            return "运行中";
        }
        if (scheduledFirstPress == 0) return "待执行";
        return "待执行 " + TaskTime.countdown(runner.remainingBeforeFirst());
    }

    private void arm(String name, List<TapSequence.Point> points, TapTask task) {
        if (isActive()) throw new IllegalStateException("请先取消当前任务");
        if (inFlight) throw new IllegalStateException("请等待上一手势结束");
        Point size = displaySize();
        for (TapSequence.Point point : points) {
            if (point.width != size.x || point.height != size.y) {
                throw new IllegalArgumentException("屏幕方向或尺寸已变化，请重新选点");
            }
        }
        List<TapSequence.Step> steps = TapSequence.plan(points);
        showToolbar();
        Point currentDock = clampDock(toolbarParams.x, toolbarParams.y, 3);
        Point dock = clearDock(currentDock, 3, points) ? currentDock : findControlDock(points, size);
        long firstWallTime = task.firstPress(System.currentTimeMillis());
        long stopTime = task.stopAt(firstWallTime);
        boolean needsSave = !store.matchesPreset(name, points, task);
        if (needsSave) store.savePreset(name, points, task);
        hidePicker();
        runner.start(steps, firstWallTime, stopTime, this::dispatch, failure -> {
            scheduledFirstPress = 0;
            status = failure == null ? "已完成 · " + steps.size() + " 次点击" : failure;
            updateToolbar();
        });
        if (!isActive()) return;
        scheduledFirstPress = task.timed ? firstWallTime : 0;
        firstGestureSent = false;
        status = "已安排 · 首击 "
                + TaskTime.plannedClock(firstWallTime, System.currentTimeMillis());
        updateToolbar();
        moveToolbar(dock);
        if (needsSave) {
            Toast.makeText(this, task.timed ? "已保存 · 等待定时执行" : "已保存 · 已启动",
                    Toast.LENGTH_SHORT).show();
        }
    }

    private boolean coversTap(TapSequence.Point target) {
        if (toolbar == null) return false;
        int[] location = new int[2];
        toolbar.getLocationOnScreen(location);
        return new Rect(location[0], location[1], location[0] + toolbar.getWidth(),
                location[1] + toolbar.getHeight()).contains(target.x, target.y);
    }

    private void dispatch(TapSequence.Step step, long plannedUptime, TapRunner.Completion callback) {
        Point current = displaySize();
        TapSequence.Point target = step.point;
        if (current.x != target.width || current.y != target.height) {
            callback.done("屏幕方向或尺寸已变化，任务已停止");
            return;
        }
        if (coversTap(target)) {
            callback.done("侧栏遮住了点位，任务已停止");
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
                    if (runner.isActive() && !runner.isPaused()) {
                        runner.pause();
                        status = "手势中断 · 已暂停";
                        updateToolbar();
                    }
                    callback.done(TapRunner.INTERRUPTED);
                }
            }, null);
        } catch (RuntimeException failure) {
            inFlight = false;
            throw failure;
        }
        if (accepted) {
            firstGestureSent = true;
        } else {
            inFlight = false;
            callback.done("Android 拒绝了手势");
        }
    }

    private static final int BAR_WIDTH = 36;
    private static final int BUTTON_HEIGHT = 34;

    boolean overlaysVisible() {
        return toolbar != null || markers != null || floatingClock != null || picker != null;
    }

    void showToolbar() {
        showMarkers();
        showFloatingClock();
        if (toolbar != null) return;
        LinearLayout bar = verticalBar();
        editingControls = verticalBar();
        editingControls.addView(iconButton("▶", "保存并启动当前任务", v -> startCurrentTask(), false));
        editingControls.addView(iconButton("＋", "加点", v -> showPicker(), false));
        editingControls.addView(iconButton("−", "撤销选点", v -> deleteLastPoint(), false));
        editingControls.addView(iconButton("×", "隐藏悬浮工具", v -> hideOverlays(), false));
        bar.addView(dragHandle());
        bar.addView(editingControls);

        runningControls = verticalBar();
        pauseButton = iconButton("Ⅱ", "暂停", v -> togglePause(), true);
        runningControls.addView(pauseButton);
        runningControls.addView(iconButton("■", "停止", v -> cancel(), true));
        bar.addView(runningControls);

        Point size = displaySize();
        Point idleDock = new Point(size.x - dp(BAR_WIDTH), (size.y - dp(5 * BUTTON_HEIGHT)) / 2);
        WindowManager.LayoutParams p = params(dp(BAR_WIDTH), -2);
        p.gravity = Gravity.TOP | Gravity.LEFT;
        p.x = idleDock.x;
        p.y = idleDock.y;
        p.setTitle("秒杀助手侧栏");
        if (Build.VERSION.SDK_INT >= 30) p.setFitInsetsTypes(0);
        windows.addView(bar, p);
        toolbar = bar;
        toolbarParams = p;
        updateToolbar();
    }

    private void updateToolbar() {
        if (toolbar == null) return;
        editingControls.setVisibility(isActive() ? View.GONE : View.VISIBLE);
        runningControls.setVisibility(isActive() ? View.VISIBLE : View.GONE);
        boolean paused = runner.isPaused();
        pauseButton.setText(paused ? "▶" : "Ⅱ");
        pauseButton.setContentDescription(paused ? "继续" : "暂停");
        if (isActive()) {
            toolbarParams.flags |= WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
            windows.updateViewLayout(toolbar, toolbarParams);
        } else {
            toolbarParams.flags &= ~WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
        }
        if (!isActive()) moveToolbar(clampDock(toolbarParams.x, toolbarParams.y, 5));
        refreshDragHandles();
    }

    private void togglePause() {
        if (!isActive()) return;
        if (runner.isPaused()) {
            runner.resume();
            if (scheduledFirstPress != 0 && !firstGestureSent) {
                scheduledFirstPress = runner.firstWallTime();
            }
            status = "已继续";
        } else {
            runner.pause();
            status = "已暂停";
        }
        updateToolbar();
    }

    private LinearLayout verticalBar() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private Button sideButton(String text, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(0xffffffff);
        button.setTextSize(13);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setMinWidth(0);
        button.setMinHeight(0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x5518283a);
        background.setCornerRadius(dp(9));
        background.setStroke(dp(1), 0x42ffffff);
        button.setBackground(background);
        button.setLayoutParams(new LinearLayout.LayoutParams(dp(BAR_WIDTH), dp(BUTTON_HEIGHT)));
        button.setOnClickListener(listener);
        return button;
    }

    private Button iconButton(String symbol, String description, View.OnClickListener action,
                              boolean onTouchDown) {
        Button button = sideButton(symbol, action);
        button.setTextSize(18);
        button.setContentDescription(description);
        if (onTouchDown) {
            button.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) v.performClick();
                return true;
            });
        }
        return button;
    }

    private Button dragHandle() {
        Button handle = iconButton("⠿", "拖动侧栏", null, false);
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float startX, startY;
            private int x, y;

            @Override public boolean onTouch(View view, MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    startX = event.getRawX();
                    startY = event.getRawY();
                    x = toolbarParams.x;
                    y = toolbarParams.y;
                    if (isActive() && !runner.isPaused()) togglePause();
                } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int rows = isActive() ? 3 : 5;
                    Point dock = clampDock(x + Math.round(event.getRawX() - startX),
                            y + Math.round(event.getRawY() - startY), rows);
                    if (!isActive() || clearDock(dock, rows, store.load())) moveToolbar(dock);
                } else if (event.getActionMasked() == MotionEvent.ACTION_UP
                        || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                    refreshDragHandles();
                }
                return true;
            }
        });
        return handle;
    }

    private Point clampDock(int x, int y, int rows) {
        Point size = displaySize();
        int margin = dp(34);
        return new Point(Math.max(0, Math.min(size.x - dp(BAR_WIDTH), x)),
                Math.max(margin, Math.min(size.y - margin - dp(rows * BUTTON_HEIGHT), y)));
    }

    private boolean clearDock(Point dock, int rows, List<TapSequence.Point> points) {
        int pad = dp(6);
        Rect rect = new Rect(dock.x - pad, dock.y - pad,
                dock.x + dp(BAR_WIDTH) + pad, dock.y + dp(rows * BUTTON_HEIGHT) + pad);
        for (TapSequence.Point point : points) {
            if (rect.contains(point.x, point.y)) return false;
        }
        return true;
    }

    private Point findControlDock(List<TapSequence.Point> points, Point size) {
        int width = dp(BAR_WIDTH), height = dp(3 * BUTTON_HEIGHT);
        int margin = dp(34), stride = dp(12);
        int center = (size.y - height) / 2;
        for (int x = size.x - width; x >= 0; x = x == 0 ? -1 : Math.max(0, x - stride)) {
            for (int delta = 0; delta <= size.y / 2; delta += stride) {
                for (int y : new int[] {center - delta, center + delta}) {
                    if (y < margin || y + height > size.y - margin) continue;
                    Point dock = new Point(x, y);
                    if (clearDock(dock, 3, points)) return dock;
                }
            }
        }
        throw new IllegalArgumentException("屏幕没有可用的侧栏位置，请调整点击点");
    }

    private void moveToolbar(Point dock) {
        toolbarParams.x = dock.x;
        toolbarParams.y = dock.y;
        windows.updateViewLayout(toolbar, toolbarParams);
    }

    private void deleteLastPoint() {
        if (isActive() || !store.hasCurrentTask()) return;
        List<TapSequence.Point> points = store.load();
        if (points.isEmpty()) return;
        points.remove(points.size() - 1);
        store.save(points);
        refreshMarkers();
    }

    private void showPicker() {
        if (picker != null || isActive()) return;
        if (!store.hasCurrentTask()) {
            Toast.makeText(this, "请先创建或加载任务，再添加点位", Toast.LENGTH_SHORT).show();
            return;
        }
        FrameLayout overlay = new FrameLayout(this);
        LinearLayout controls = new LinearLayout(this);
        controls.setBackgroundColor(0xff18283a);
        Button undo = sideButton("撤销选点", v -> deleteLastPoint());
        Button done = sideButton("完成选点", v -> {
            hidePicker();
            refreshMarkers();
        });
        undo.setTextSize(17);
        done.setTextSize(17);
        undo.setBackgroundColor(0xff31455d);
        done.setBackgroundColor(0xff254fc2);
        controls.addView(undo, new LinearLayout.LayoutParams(0, dp(58), 1));
        controls.addView(done, new LinearLayout.LayoutParams(0, dp(58), 1));
        overlay.addView(controls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        Toast.makeText(this, "轻触加点，拖动编号移动点位", Toast.LENGTH_SHORT).show();
        overlay.setOnTouchListener(new PointEditor(-1));
        WindowManager.LayoutParams p = params(-1, -1);
        windows.addView(overlay, p);
        picker = overlay;
        clearDragHandles();
        toolbar.setVisibility(View.INVISIBLE);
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
        markers.points = store.hasCurrentTask() ? store.load() : Collections.emptyList();
        markers.invalidate();
        refreshDragHandles();
    }

    void refreshTaskOverlays() {
        hidePicker();
        refreshMarkers();
    }

    private void refreshDragHandles() {
        clearDragHandles();
        if (appForeground || isActive() || picker != null || markers == null || toolbarParams == null) return;

        Point size = displaySize();
        int radius = dp(16);
        Rect side = new Rect(toolbarParams.x, toolbarParams.y,
                toolbarParams.x + dp(BAR_WIDTH), toolbarParams.y + dp(5 * BUTTON_HEIGHT));
        for (int index = 0; index < markers.points.size(); index++) {
            TapSequence.Point point = markers.points.get(index);
            if (point.width != size.x || point.height != size.y) continue;
            Rect bounds = new Rect(Math.max(0, point.x - radius), Math.max(0, point.y - radius),
                    Math.min(size.x, point.x + radius), Math.min(size.y, point.y + radius));
            if (Rect.intersects(bounds, side)) continue;
            View handle = new View(this);
            handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            handle.setOnTouchListener(new PointEditor(index));
            WindowManager.LayoutParams p = params(bounds.width(), bounds.height());
            p.gravity = Gravity.TOP | Gravity.LEFT;
            p.x = bounds.left;
            p.y = bounds.top;
            p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
            p.setTitle("秒杀助手点位拖动");
            if (Build.VERSION.SDK_INT >= 30) p.setFitInsetsTypes(0);
            windows.addView(handle, p);
            dragHandles.add(handle);
        }
    }

    private void clearDragHandles() {
        for (View handle : dragHandles) {
            handle.setOnTouchListener(null);
            windows.removeView(handle);
        }
        dragHandles.clear();
    }

    static void setAppForeground(boolean foreground) {
        appForeground = foreground;
        if (connected != null) {
            connected.updateClockVisibility();
            connected.refreshDragHandles();
        }
    }

    private void updateClockVisibility() {
        if (floatingClock == null) return;
        floatingClock.setVisibility(appForeground ? View.GONE : View.VISIBLE);
        clockHandler.removeCallbacks(clockUpdate);
        if (!appForeground) clockUpdate.run();
    }

    private void showFloatingClock() {
        if (floatingClock != null) return;
        ClockBadge view = new ClockBadge(this);
        WindowManager.LayoutParams p = params(-2, -2);
        p.gravity = Gravity.TOP | Gravity.RIGHT;
        p.x = dp(8);
        p.y = dp(28);
        p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        p.setTitle("秒杀助手浮钟");
        if (Build.VERSION.SDK_INT >= 30) p.setFitInsetsTypes(0);
        windows.addView(view, p);
        floatingClock = view;
        updateClockVisibility();
    }

    void hideOverlays() {
        clearDragHandles();
        hidePicker();
        hideToolbar();
        if (floatingClock != null) {
            clockHandler.removeCallbacks(clockUpdate);
            windows.removeView(floatingClock);
            floatingClock = null;
        }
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
                paint.setColor(0x75f0f7ff);
                canvas.drawCircle(x, y, dp(16), paint);
                paint.setColor(0x482444a8);
                canvas.drawCircle(x, y, dp(14), paint);
                paint.setColor(0xffffffff);
                canvas.drawText(String.valueOf(i + 1), x, y - (paint.ascent() + paint.descent()) / 2, paint);
            }
        }
    }

    private final class PointEditor implements View.OnTouchListener {
        private final int dragIndex;
        private final int slop = ViewConfiguration.get(TapService.this).getScaledTouchSlop();
        private List<TapSequence.Point> points;
        private TapSequence.Point original;
        private Point size;
        private int selected, startX, startY;
        private boolean moved;

        PointEditor(int dragIndex) {
            this.dragIndex = dragIndex;
        }

        @Override public boolean onTouch(View view, MotionEvent event) {
            int x = Math.round(event.getRawX());
            int y = Math.round(event.getRawY());
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    size = displaySize();
                    points = store.load();
                    selected = dragIndex < 0
                            ? TapSequence.findPoint(points, x, y, dp(20), size.x, size.y)
                            : dragIndex;
                    if (selected >= points.size()) selected = -1;
                    original = selected < 0 ? null : points.get(selected);
                    startX = x;
                    startY = y;
                    moved = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    previewMove(x, y);
                    break;
                case MotionEvent.ACTION_UP:
                    previewMove(x, y);
                    if (points != null && selected >= 0 && moved && !isActive()) {
                        store.save(points);
                    } else if (points != null && selected < 0 && !moved && dragIndex < 0) {
                        addPoint(points, x, y, size);
                    }
                    clearPreview();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    clearPreview();
                    break;
                default:
                    break;
            }
            return true;
        }

        private void previewMove(int x, int y) {
            if (points == null || markers == null) return;
            int dx = x - startX, dy = y - startY;
            moved |= Math.abs(dx) > slop || Math.abs(dy) > slop;
            if (!moved || original == null) return;
            int targetX = Math.max(0, Math.min(size.x - 1, original.x + dx));
            int targetY = Math.max(0, Math.min(size.y - 1, original.y + dy));
            points.set(selected, original.at(targetX, targetY));
            markers.points = points;
            markers.invalidate();
        }

        private void clearPreview() {
            points = null;
            original = null;
            refreshMarkers();
        }
    }

    private void addPoint(List<TapSequence.Point> points, int x, int y, Point size) {
        try {
            if (points.size() >= TapSequence.MAX_POINTS) {
                throw new IllegalArgumentException("已达到 30 个点击点上限");
            }
            points.add(new TapSequence.Point(x, y, size.x, size.y, PointStore.DEFAULT_INTERVAL, 0));
            store.save(points);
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
        toolbarParams = null;
    }

    private void hidePicker() {
        if (picker == null) return;
        windows.removeView(picker);
        picker = null;
        if (toolbar != null) toolbar.setVisibility(View.VISIBLE);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
