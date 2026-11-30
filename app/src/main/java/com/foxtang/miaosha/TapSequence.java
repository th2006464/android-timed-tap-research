package com.foxtang.miaosha;

import java.util.ArrayList;
import java.util.List;

final class TapSequence {
    static final int COLUMNS = 50;
    static final int ROWS = 100;
    static final int MAX_POINTS = 30;
    static final int MAX_COUNT = 100;
    static final int MAX_INTERVAL = 60_000;
    static final int ADVANCE_STEP_MS = 50;
    static final int MAX_ADVANCE_MS = 60_000;

    static final class Point {
        final int x, y, width, height, interval, count;

        Point(int x, int y, int width, int height, int interval, int count) {
            if (width < 0 || height < 0 || x < 0 || y < 0
                    || x >= (width == 0 ? COLUMNS : width) || y >= (height == 0 ? ROWS : height)
                    || (width == 0) != (height == 0)
                    || interval < 100 || interval > MAX_INTERVAL || count < 0 || count > MAX_COUNT) {
                throw new IllegalArgumentException("点击点参数无效");
            }
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.interval = interval;
            this.count = count;
        }

        Point at(int x, int y) {
            return new Point(x, y, width, height, interval, count);
        }

        Point withTiming(int interval, int count) {
            return new Point(x, y, width, height, interval, count);
        }
    }

    static final class Step {
        final Point point;
        final int pointIndex;
        final long offset;

        Step(Point point, int pointIndex, long offset) {
            this.point = point;
            this.pointIndex = pointIndex;
            this.offset = offset;
        }
    }

    static final class Cursor {
        private final List<Step> steps;
        private int index;
        private long continuousOffset;

        Cursor(List<Step> steps) {
            this.steps = steps;
        }

        Step step() {
            return steps.get(index);
        }

        long offset() {
            return step().offset + continuousOffset;
        }

        long followingOffset() {
            Point point = step().point;
            if (point.count == 0) return offset() + point.interval;
            return index + 1 < steps.size() ? steps.get(index + 1).offset : -1;
        }

        boolean advance() {
            Point point = step().point;
            if (point.count == 0) {
                continuousOffset += point.interval;
                return true;
            }
            return ++index < steps.size();
        }
    }

    static long firstPress(long target, int advance) {
        if (advance < 0 || advance > MAX_ADVANCE_MS || advance % ADVANCE_STEP_MS != 0) {
            throw new IllegalArgumentException("提前量须为 0–60000 ms，按 50 ms 递增");
        }
        return target - advance;
    }

    static List<Step> plan(List<Point> points) {
        if (points.isEmpty() || points.size() > MAX_POINTS) {
            throw new IllegalArgumentException("请添加 1–30 个点击点");
        }
        List<Step> steps = new ArrayList<>();
        long elapsed = 0;
        for (int index = 0; index < points.size(); index++) {
            Point point = points.get(index);
            if (point.count == 0) {
                steps.add(new Step(point, index, elapsed));
                break;
            }
            for (int i = 0; i < point.count; i++) {
                steps.add(new Step(point, index, elapsed));
                elapsed += point.interval;
            }
        }
        return steps;
    }

    static int findPoint(List<Point> points, int x, int y, int radius, int width, int height) {
        int closest = -1;
        long bestDistance = (long) radius * radius;
        for (int i = points.size() - 1; i >= 0; i--) {
            Point point = points.get(i);
            if (point.width != width || point.height != height) continue;
            long dx = (long) point.x - x;
            long dy = (long) point.y - y;
            long distance = dx * dx + dy * dy;
            if (distance > bestDistance || (distance == bestDistance && closest != -1)) continue;
            closest = i;
            bestDistance = distance;
        }
        return closest;
    }

    static int cell(float coordinate, int size, int cells) {
        if (!(coordinate >= 0 && coordinate < size)) return -1;
        return Math.min(cells - 1, (int) (coordinate * cells / size));
    }

    private TapSequence() {}
}
