package com.foxtang.miaosha;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;

final class ClockBadge extends TextView {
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
        update(System.currentTimeMillis());
    }

    void update(long time) {
        setText(TaskTime.clockText(time));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
