package com.foxtang.miaosha;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import java.util.List;

final class TapGrid extends View {
    interface Listener {
        void selected(int col, int row, long eventUptime);
    }

    static final class Hits {
        final int[][] counts = new int[TapSequence.ROWS][TapSequence.COLUMNS];
        int lastCol = -1, lastRow = -1;

        void clear() {
            for (int[] row : counts) java.util.Arrays.fill(row, 0);
            lastCol = lastRow = -1;
        }

        void add(int col, int row) {
            counts[row][col]++;
            lastCol = col;
            lastRow = row;
        }
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Hits hits;
    private List<TapSequence.Point> points;
    private final Listener listener;

    TapGrid(Context context, List<TapSequence.Point> points, Hits hits, Listener listener) {
        super(context);
        this.points = points;
        this.hits = hits;
        this.listener = listener;
        setContentDescription("50 列、100 行的测试网格");
        setClickable(true);
    }

    void setPoints(List<TapSequence.Point> points) {
        this.points = points;
        invalidate();
    }

    void clearHits() {
        hits.clear();
        invalidate();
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
        for (int i = 0; i < points.size(); i++) {
            TapSequence.Point point = points.get(i);
            paint.setColor(0xff93afff);
            float x = (point.x + .5f) * dx, y = (point.y + .5f) * dy;
            canvas.drawCircle(x, y, Math.min(dx, dy) * .43f, paint);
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
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            int col = TapSequence.cell(event.getX(), getWidth(), TapSequence.COLUMNS);
            int row = TapSequence.cell(event.getY(), getHeight(), TapSequence.ROWS);
            if (col >= 0 && row >= 0) listener.selected(col, row, event.getEventTime());
            performClick();
        }
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
