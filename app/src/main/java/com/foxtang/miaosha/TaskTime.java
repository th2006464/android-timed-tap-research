package com.foxtang.miaosha;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TaskTime {
    private static final Pattern DATE_TIME = Pattern.compile(
            "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}(\\.[0-9]{3})?");

    private static final Pattern TIME = Pattern.compile(
            "([0-9]{1,2}):([0-9]{1,2})(?::([0-9]{1,2})(?:[.]([0-9]{1,3}))?)?");

    static String normalizeTime(String input) {
        Matcher matcher = TIME.matcher(input.trim());
        if (!matcher.matches()) throw invalid();
        int hours = Integer.parseInt(matcher.group(1));
        int minutes = Integer.parseInt(matcher.group(2));
        int seconds = matcher.group(3) == null ? 0 : Integer.parseInt(matcher.group(3));
        if (hours >= 24 || minutes >= 60 || seconds >= 60) throw invalid();
        String whole = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        String fraction = matcher.group(4);
        return fraction == null ? whole : whole + "." + (fraction + "00").substring(0, 3);
    }

    static String fromStoredTime(String value) {
        return DATE_TIME.matcher(value).matches() ? value.substring(11) : value;
    }

    static long occurrence(String input, long reference) {
        String time = normalizeTime(input);
        Calendar day = Calendar.getInstance();
        day.setTimeInMillis(reference);
        // A local time can be skipped on a daylight-saving transition day.
        for (int i = 0; i < 3; i++) {
            String date = format(day.getTimeInMillis(), "yyyy-MM-dd");
            try {
                long candidate = parse(date + " " + time);
                if (candidate >= reference) return candidate;
            } catch (IllegalArgumentException skippedLocalTime) {
                // Try the following local day.
            }
            day.add(Calendar.DAY_OF_MONTH, 1);
        }
        throw invalid();
    }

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
        long stop = occurrence(input, firstPress);
        if (stop <= firstPress) throw new IllegalArgumentException("停止时间必须晚于计划首击");
        return stop;
    }

    static String stopShortcut(long firstPress, int seconds) {
        long stop = firstPress + seconds * 1000L;
        return format(stop, stop % 1000 == 0 ? "HH:mm:ss" : "HH:mm:ss.SSS");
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

    static long advanceBoundary(long now, long previousSelection, int minutes) {
        long next = nextBoundary(Math.max(now, previousSelection), minutes);
        // The task stores a time of day and runs at its next occurrence.
        if (occurrence(format(next, "HH:mm:ss"), now) != next) {
            throw new IllegalArgumentException("已到快捷时间可选范围，请调整目标时间");
        }
        return next;
    }

    static String plannedClock(long first, long now) {
        String time = format(first, "HH:mm:ss.SSS");
        if (format(first, "yyyy-MM-dd").equals(format(now, "yyyy-MM-dd"))) return time;
        return (first < now ? "前一日 " : "次日 ") + time;
    }

    static long secondsRemaining(long remainingMillis) {
        long millis = Math.max(0, remainingMillis);
        return millis / 1000 + (millis % 1000 == 0 ? 0 : 1);
    }

    static String countdown(long remainingMillis) {
        long seconds = secondsRemaining(remainingMillis);
        if (seconds >= 3600) {
            return String.format(Locale.US, "%02d:%02d:%02d",
                    seconds / 3600, seconds / 60 % 60, seconds % 60);
        }
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }

    static String clockText(long time) {
        return format(time, "HH:mm:ss") + "." + ((time % 1000 + 1000) % 1000 / 100);
    }

    static String format(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.US).format(new Date(time));
    }

    private static IllegalArgumentException invalid() {
        return new IllegalArgumentException("请输入有效时刻，例如 18:10 或 18:10:00");
    }
}
