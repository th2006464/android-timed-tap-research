package com.foxtang.miaosha;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.List;

final class TapRunner {
    static final int MAX_LATENESS_MS = 500;
    private static final int GESTURE_TIMEOUT_MS = 2000;
    static final String CANCELLED = "已停止";
    static final String INTERRUPTED = "手势被系统或其他触摸取消";

    interface Completion {
        void done(String failure);
    }

    interface Sink {
        void tap(TapSequence.Step step, long plannedUptime, Completion completion);
    }

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable stopCheck = this::checkDeadline;
    private long stopTime;
    private final Runnable nextDispatch = this::dispatch;
    private TapSequence.Cursor cursor;
    private long firstUptime;
    private long firstWallTime;
    private long pausedAt = -1;
    private Runnable pendingTimeout;
    private Sink sink;
    private Completion onFinish;

    void start(List<TapSequence.Step> steps, long firstWallTime, long stopTime,
               Sink sink, Completion onFinish) {
        if (isActive()) throw new IllegalStateException("已有任务");
        long uptime = SystemClock.uptimeMillis();
        long delay = firstWallTime - System.currentTimeMillis();
        if (delay < 0) throw new IllegalArgumentException("首击时间已过");
        cursor = new TapSequence.Cursor(steps);
        firstUptime = uptime + delay;
        this.firstWallTime = firstWallTime;
        this.stopTime = stopTime;
        this.sink = sink;
        this.onFinish = onFinish;
        checkDeadline();
        if (isActive()) schedule();
    }

    boolean isActive() {
        return cursor != null;
    }

    long firstWallTime() {
        return firstWallTime;
    }

    long remainingBeforeFirst() {
        return Math.max(0, firstUptime - SystemClock.uptimeMillis());
    }

    long remainingBeforeNext() {
        if (cursor == null) return -1;
        long offset = pendingTimeout == null ? cursor.offset() : cursor.followingOffset();
        if (offset < 0 || (stopTime != 0 && firstWallTime + offset >= stopTime)) return -1;
        return Math.max(0, firstUptime + offset - SystemClock.uptimeMillis());
    }

    boolean isPaused() {
        return pausedAt >= 0;
    }

    void pause() {
        if (!isActive() || isPaused()) return;
        pausedAt = SystemClock.uptimeMillis();
        handler.removeCallbacks(nextDispatch);
    }

    void resume() {
        if (!isPaused()) return;
        long now = SystemClock.uptimeMillis();
        firstUptime += now - pausedAt;
        firstWallTime = System.currentTimeMillis() + firstUptime - now;
        pausedAt = -1;
        schedule();
    }

    void cancel() {
        if (isActive()) finish(CANCELLED);
    }

    private void checkDeadline() {
        if (!isActive() || stopTime == 0) return;
        long remaining = stopTime - System.currentTimeMillis();
        if (remaining <= 0) finish("已到自动停止时间");
        else handler.postDelayed(stopCheck, Math.min(remaining, 1000));
    }

    private void schedule() {
        if (isPaused() || pendingTimeout != null) return;
        handler.postAtTime(nextDispatch, firstUptime + cursor.offset());
    }

    private void dispatch() {
        if (!isActive() || isPaused()) return;
        if (stopTime != 0 && System.currentTimeMillis() >= stopTime) {
            finish("已到自动停止时间");
            return;
        }
        long offset = cursor.offset();
        long due = firstUptime + offset;
        long wallDifference = System.currentTimeMillis() - (firstWallTime + offset);
        if (SystemClock.uptimeMillis() - due > MAX_LATENESS_MS
                || wallDifference > MAX_LATENESS_MS || wallDifference < -MAX_LATENESS_MS) {
            finish("时钟发生变化、设备休眠或调度超时，任务已停止");
            return;
        }
        Runnable timeout = () -> finish("触摸手势回调超时");
        pendingTimeout = timeout;
        handler.postDelayed(timeout, GESTURE_TIMEOUT_MS);
        try {
            sink.tap(cursor.step(), due, failure -> {
                if (pendingTimeout != timeout) return;
                handler.removeCallbacks(timeout);
                pendingTimeout = null;
                if (isPaused() && INTERRUPTED.equals(failure)) return;
                if (failure != null || !cursor.advance()) finish(failure);
                else schedule();
            });
        } catch (RuntimeException failure) {
            if (pendingTimeout == timeout) finish("无法执行点击");
        }
    }

    private void finish(String failure) {
        handler.removeCallbacksAndMessages(null);
        Completion callback = onFinish;
        cursor = null;
        pausedAt = -1;
        pendingTimeout = null;
        sink = null;
        onFinish = null;
        callback.done(failure);
    }
}
