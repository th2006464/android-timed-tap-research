package com.foxtang.miaosha;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.List;

final class TapRunner {
    static final int MAX_LATENESS_MS = 500;
    private static final int GESTURE_TIMEOUT_MS = 2000;
    static final String CANCELLED = "已取消";

    interface Completion {
        void done(String failure);
    }

    interface Sink {
        void tap(TapSequence.Step step, long plannedUptime, Completion completion);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean active;
    private List<TapSequence.Step> steps;
    private long firstUptime;
    private long firstWallTime;
    private int index;
    private Sink sink;
    private Completion onFinish;

    void start(List<TapSequence.Step> steps, long firstWallTime, Sink sink, Completion onFinish) {
        if (active) throw new IllegalStateException("已有任务");
        long uptime = SystemClock.uptimeMillis();
        long delay = firstWallTime - System.currentTimeMillis();
        if (delay < 0) throw new IllegalArgumentException("首击时间已过");
        this.steps = steps;
        this.firstUptime = uptime + delay;
        this.firstWallTime = firstWallTime;
        this.sink = sink;
        this.onFinish = onFinish;
        index = 0;
        active = true;
        schedule();
    }

    boolean isActive() {
        return active;
    }

    void cancel() {
        if (active) finish(CANCELLED);
    }

    private void schedule() {
        handler.postAtTime(this::dispatch, firstUptime + steps.get(index).offset);
    }

    private void dispatch() {
        if (!active) return;
        TapSequence.Step step = steps.get(index);
        long due = firstUptime + step.offset;
        long wallDifference = System.currentTimeMillis() - (firstWallTime + step.offset);
        if (SystemClock.uptimeMillis() - due > MAX_LATENESS_MS
                || wallDifference > MAX_LATENESS_MS || wallDifference < -MAX_LATENESS_MS) {
            finish("时钟发生变化、设备休眠或调度超时，任务已停止");
            return;
        }
        int currentIndex = index;
        Completion currentRun = onFinish;
        Runnable timeout = () -> finish("触摸手势回调超时");
        handler.postDelayed(timeout, GESTURE_TIMEOUT_MS);
        try {
            sink.tap(step, due, failure -> {
                if (!active || currentRun != onFinish || currentIndex != index) return;
                handler.removeCallbacks(timeout);
                if (failure != null) {
                    finish(failure);
                } else if (++index == steps.size()) {
                    finish(null);
                } else {
                    schedule();
                }
            });
        } catch (RuntimeException failure) {
            if (active && currentRun == onFinish) finish("无法执行点击");
        }
    }

    private void finish(String failure) {
        handler.removeCallbacksAndMessages(null);
        Completion callback = onFinish;
        active = false;
        sink = null;
        onFinish = null;
        steps = null;
        callback.done(failure);
    }
}
