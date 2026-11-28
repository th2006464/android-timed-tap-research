package com.foxtang.miaosha;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.widget.TextView;

final class ClockBadge extends TextView {
    private long scheduledFirst;
    private String scheduledLine = "";
    ClockBadge(Context context) {
        super(context);
        setTextSize(14);
        setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        setTextColor(0xffffffff);
        setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(10));
        background.setColor(0xd018283a);
        setBackground(background);
        update(System.currentTimeMillis(), 0, "");
    }

    void update(long time, long firstPress, String status) {
        String now = TaskTime.clockText(time);
        if (scheduledFirst != firstPress) {
            scheduledFirst = firstPress;
            scheduledLine = firstPress == 0 ? "" : "首击 " + TaskTime.format(firstPress, "HH:mm:ss.SSS");
        }
        SpannableStringBuilder lines = new SpannableStringBuilder(now);
        if (!scheduledLine.isEmpty()) lines.append('\n').append(scheduledLine);
        if (!status.isEmpty()) lines.append('\n').append(status);
        if (lines.length() > now.length()) {
            lines.setSpan(new RelativeSizeSpan(.85f), now.length() + 1, lines.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        setText(lines);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
