package com.foxtang.miaosha;

final class TapTask {
    final boolean timed, repeat;
    final String target, stop;
    final int advance;

    TapTask(boolean timed, String target, int advance, String stop, boolean repeat) {
        this.timed = timed;
        this.target = target;
        this.advance = advance;
        this.stop = stop;
        this.repeat = repeat;
    }

    long firstPress(long now, boolean fromSidebar) {
        if (!timed) return now + (fromSidebar ? 150 : 3000);
        long first = TapSequence.firstPress(TaskTime.parse(target), advance);
        if (first - now < (fromSidebar ? 150 : 1000)) {
            throw new IllegalArgumentException("计划首击时间太近或已过，请更新目标时间");
        }
        return first;
    }

    String label() {
        return timed ? "定时开始" : "手动运行";
    }
}
