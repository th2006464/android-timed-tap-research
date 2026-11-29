package com.foxtang.miaosha;

import java.util.function.Predicate;

final class TaskDraft {
    static final int MAX_NAME_LENGTH = 40;
    final String name;
    final boolean timed;
    final String target, advance, stop;

    TaskDraft(String name, boolean timed, String target, String advance, String stop) {
        this.name = name;
        this.timed = timed;
        this.target = target;
        this.advance = advance;
        this.stop = stop;
    }

    static String creationName(String input, long now, Predicate<String> exists) {
        String name = input.trim();
        if (name.length() > MAX_NAME_LENGTH) throw new IllegalArgumentException("任务名称最多 40 个字符");
        if (!name.isEmpty()) {
            if (exists.test(name)) throw new IllegalArgumentException("已有同名任务，请换一个名称");
            return name;
        }
        String timestamp = TaskTime.format(now, "yyyyMMddHHmmss");
        name = timestamp;
        for (int suffix = 2; exists.test(name); suffix++) name = timestamp + "-" + suffix;
        return name;
    }

    TapTask settings(int defaultAdvance) {
        if (!timed) return new TapTask(false, "", defaultAdvance, stop);
        int lead;
        try {
            lead = Integer.parseInt(advance);
        } catch (NumberFormatException invalidAdvance) {
            throw new IllegalArgumentException("请输入有效的提前量（毫秒）");
        }
        return new TapTask(true, TaskTime.normalizeTime(target), lead,
                stop.isEmpty() ? "" : TaskTime.normalizeTime(stop));
    }
}
