package com.foxtang.miaosha;

import java.text.SimpleDateFormat;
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

    static String format(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.US).format(new Date(time));
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("请输入有效时间，格式为 年-月-日 时:分:秒");
    }
}
