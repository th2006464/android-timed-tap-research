package com.foxtang.miaosha;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

final class TapGrid extends View {
    interface Listener {
        void selected(int col, int row, long eventUptime);
    }

    static final class Hits {
        final int[][] counts = new int[TapSequence.ROWS][TapSequence.COLUMNS];
        int lastCol = -1, lastRow = -1;

        void add(int col, int row) {
            counts[row][col]++;
            lastCol = col;
            lastRow = row;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Hits hits;
    private final Listener listener;
    private final int touchSlop;
    private float downX, downY;
    private boolean tapping;

    TapGrid(Context context, Hits hits, Listener listener) {
        super(context);
        this.hits = hits;
        this.listener = listener;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setContentDescription("50 列、100 行的测试网格");
        setClickable(true);
    }

    void hit(int col, int row) {
        hits.add(col, row);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        canvas.drawColor(0xff102034);
        float dx = getWidth() / (float) TapSequence.COLUMNS;
        float dy = getHeight() / (float) TapSequence.ROWS;
        for (int row = 0; row < TapSequence.ROWS; row++) {
            for (int col = 0; col < TapSequence.COLUMNS; col++) {
                if (hits.counts[row][col] == 0) continue;
                paint.setColor(hits.counts[row][col] == 1 ? 0xff309b88 : 0xff72e5b9);
                cell(canvas, col, row, dx, dy);
            }
        }
        paint.setStrokeWidth(1);
        for (int col = 0; col <= TapSequence.COLUMNS; col++) {
            paint.setColor(col % 10 == 0 ? 0xff45627b : 0xff233a50);
            canvas.drawLine(col * dx, 0, col * dx, getHeight(), paint);
        }
        for (int row = 0; row <= TapSequence.ROWS; row++) {
            paint.setColor(row % 10 == 0 ? 0xff45627b : 0xff233a50);
            canvas.drawLine(0, row * dy, getWidth(), row * dy, paint);
        }
        if (hits.lastCol >= 0) {
            paint.setColor(0xffe5ff85);
            paint.setStrokeWidth(2);
            paint.setStyle(Paint.Style.STROKE);
            cell(canvas, hits.lastCol, hits.lastRow, dx, dy);
            paint.setStyle(Paint.Style.FILL);
        }
    }

    private void cell(Canvas canvas, int col, int row, float dx, float dy) {
        canvas.drawRect(col * dx, row * dy, (col + 1) * dx, (row + 1) * dy, paint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        float x = event.getX(), y = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = x;
                downY = y;
                tapping = true;
                break;
            case MotionEvent.ACTION_MOVE:
                tapping &= withinTapDistance(x, y);
                break;
            case MotionEvent.ACTION_UP:
                if (tapping && withinTapDistance(x, y)) {
                    int col = TapSequence.cell(x, getWidth(), TapSequence.COLUMNS);
                    int row = TapSequence.cell(y, getHeight(), TapSequence.ROWS);
                    if (col >= 0 && row >= 0) listener.selected(col, row, event.getEventTime());
                    performClick();
                }
                tapping = false;
                break;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_POINTER_DOWN:
                tapping = false;
                break;
            default:
                break;
        }
        return true;
    }

    private boolean withinTapDistance(float x, float y) {
        return Math.abs(x - downX) <= touchSlop && Math.abs(y - downY) <= touchSlop;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
