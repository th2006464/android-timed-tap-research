package com.foxtang.miaosha;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Pattern;

final class TaskTime {
    private static final Pattern DATE_TIME = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{3})?");

    static long parse(String value) {
        String input = value.trim();
        if (!DATE_TIME.matcher(input).matches()) throw invalid();
        try {
            SimpleDateFormat format = new SimpleDateFormat(
                    input.length() == 19 ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd HH:mm:ss.SSS", Locale.US);
            format.setLenient(false);
            return format.parse(input).getTime();
        } catch (java.text.ParseException e) {
            throw invalid();
        }
    }

    static long stopAfter(String input, long firstPress) {
        if (input.trim().isEmpty()) return 0;
        long stop = parse(input);
        if (stop <= firstPress) throw new IllegalArgumentException("停止时间必须晚于计划首击");
        return stop;
    }

    static String stopShortcut(long firstPress, int seconds) {
        long stop = firstPress + seconds * 1000L;
        return format(stop, stop % 1000 == 0 ? "yyyy-MM-dd HH:mm:ss" : "yyyy-MM-dd HH:mm:ss.SSS");
    }

    static long nextBoundary(long now, int minutes) {
        Calendar time = Calendar.getInstance();
        time.setTimeInMillis(now);
        time.add(Calendar.MILLISECOND, -time.get(Calendar.SECOND) * 1000
                - time.get(Calendar.MILLISECOND));
        do {
            time.add(Calendar.MINUTE, 1);
        } while (time.get(Calendar.MINUTE) % minutes != 0);
        return time.getTimeInMillis();
    }

    static String clockText(long time) {
        return format(time, "HH:mm:ss") + "." + ((time % 1000 + 1000) % 1000 / 100);
    }

    static String format(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.US).format(new Date(time));
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("请输入有效时间，格式为 年-月-日 时:分:秒");
    }
}
