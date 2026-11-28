package com.foxtang.miaosha;

final class TapTask {
    final boolean timed;
    final String target, stop;
    final int advance;

    TapTask(boolean timed, String target, int advance, String stop) {
        this.timed = timed;
        this.target = target;
        this.advance = advance;
        this.stop = stop;
    }

    long firstPress(long now, boolean fromSidebar) {
        if (!timed) return now + (fromSidebar ? 150 : 3000);
        long first = plannedFirst(now);
        if (first - now < (fromSidebar ? 150 : 1000)) {
            throw new IllegalArgumentException("计划首击时间太近或已过，请更新目标时间");
        }
        return first;
    }

    long plannedFirst(long now) {
        return TapSequence.firstPress(TaskTime.occurrence(target, now), advance);
    }

    long stopAt(long firstPress) {
        if (stop.trim().isEmpty()) return 0;
        if (timed) return TaskTime.stopAfter(stop, firstPress);
        int seconds;
        try {
            seconds = Integer.parseInt(stop);
        } catch (NumberFormatException ignored) {
            throw new IllegalArgumentException("请输入有效的运行秒数");
        }
        if (seconds <= 0) throw new IllegalArgumentException("运行秒数必须大于 0");
        return firstPress + seconds * 1000L;
    }

    String label() {
        return timed ? "定时开始" : "手动运行";
    }
}
