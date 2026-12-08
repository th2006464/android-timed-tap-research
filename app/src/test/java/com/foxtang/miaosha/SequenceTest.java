package com.foxtang.miaosha;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class SequenceTest {
    public static void main(String[] args) {
        check(AdvanceProbe.medianMillis(950, 76, 72) == 76);
        check(AdvanceProbe.medianMillis(-1, 80, 70) == 75);
        check(AdvanceProbe.medianMillis(-1, -1, 90) == -1);
        check(TaskTime.clockText(TaskTime.parse("2026-11-28 18:10:00.999")).equals("18:10:00.9"));
        check(TaskTime.clockText(TaskTime.parse("2026-11-28 18:10:01")).equals("18:10:01.0"));
        check(TaskTime.countdown(1).equals("00:01"));
        check(TaskTime.countdown(60_001).equals("01:01"));
        check(TaskTime.countdown(3_600_000).equals("01:00:00"));
        check(TaskTime.countdown(-10).equals("00:00"));
        check(TaskTime.secondsRemaining(7_001) == 8);
        check(TaskTime.secondsRemaining(8_000) == 8);
        check(TaskTime.secondsRemaining(0) == 0);
        check(TapSequence.firstPress(36_000_000, 100) == 35_999_900);
        check(TapSequence.firstPress(36_000_000, 50) == 35_999_950);
        check(TapSequence.firstPress(36_000_000, 150) == 35_999_850);
        check(TapSequence.firstPress(36_000_000, 82) == 35_999_918);
        rejects(() -> TapSequence.firstPress(36_000_000, 60_001));
        rejects(() -> TapSequence.firstPress(36_000_000, -100));
        long midnight = TaskTime.parse("2026-11-29 00:00:00");
        check(TapSequence.firstPress(midnight, 100) == TaskTime.parse("2026-11-28 23:59:59.900"));
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-28 18:10:00"), 60)
                == TaskTime.parse("2026-11-28 19:00:00"));
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-28 18:10:00"), 30)
                == TaskTime.parse("2026-11-28 18:30:00"));
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-28 18:30:00"), 30)
                == TaskTime.parse("2026-11-28 19:00:00"));
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-28 23:59:59.999"), 60) == midnight);
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-29 00:00:00"), 60)
                == TaskTime.parse("2026-11-29 01:00:00"));
        long now = TaskTime.parse("2026-11-28 11:30:00");
        long selection = TaskTime.advanceBoundary(now, 0, 1);
        check(selection == TaskTime.parse("2026-11-28 11:31:00"));
        selection = TaskTime.advanceBoundary(now, selection, 1);
        check(selection == TaskTime.parse("2026-11-28 11:32:00"));
        selection = TaskTime.advanceBoundary(now, selection, 30);
        check(selection == TaskTime.parse("2026-11-28 12:00:00"));
        selection = TaskTime.advanceBoundary(now, selection, 30);
        check(selection == TaskTime.parse("2026-11-28 12:30:00"));
        selection = TaskTime.advanceBoundary(now, selection, 60);
        check(selection == TaskTime.parse("2026-11-28 13:00:00"));
        check(TaskTime.advanceBoundary(now, selection, 60) == TaskTime.parse("2026-11-28 14:00:00"));
        check(TaskTime.advanceBoundary(midnight - 200, midnight, 1) == midnight + 60_000);
        check(TaskTime.advanceBoundary(midnight + 60_000, midnight, 1) == midnight + 120_000);
        long tomorrow = TaskTime.parse("2026-11-29 11:30:00");
        check(TaskTime.advanceBoundary(now + 10_000, tomorrow - 60_000, 1) == tomorrow);
        rejects(() -> TaskTime.advanceBoundary(now + 10_000, tomorrow, 1));
        TapTask manual = new TapTask(false, "", 100, "30");
        check(manual.firstPress(midnight) == midnight + 150);
        check(manual.stopAt(midnight) == midnight + 30_000);
        long created = TaskTime.parse("2026-11-15 10:31:01.999");
        check(TaskDraft.creationName(" ", created, name -> false).equals("20261115103101"));
        check(TaskDraft.creationName("  测试网格  ", created, name -> false).equals("测试网格"));
        check(TaskDraft.creationName("", created, "20261115103101"::equals)
                .equals("20261115103101-2"));
        rejects(() -> TaskDraft.creationName("测试网格", created, "测试网格"::equals));
        long measured = AdvanceProbe.medianMillis(78, 82, 88);
        TapTask draft = new TaskDraft("秒杀", true, "9:05", String.valueOf(measured), "9:06").settings(100);
        check(draft.target.equals("09:05:00") && draft.advance == 82 && draft.stop.equals("09:06:00"));
        check(draft.firstPress(midnight) == TaskTime.parse("2026-11-29 09:04:59.918"));
        rejects(() -> new TaskDraft("秒杀", true, "9:05", "", "").settings(100));
        check(new TaskDraft("秒杀", false, "", "", "30").settings(100).stopAt(midnight)
                == midnight + 30_000);
        TapTask timed = new TapTask(true, "00:00:03", 100, "");
        check(timed.firstPress(midnight) == midnight + 2900);
        check(timed.firstPress(midnight + 60_000) == TaskTime.parse("2026-11-30 00:00:02.900"));
        check(TaskTime.normalizeTime("18:10").equals("18:10:00"));
        check(TaskTime.normalizeTime("9:05").equals("09:05:00"));
        check(TaskTime.fromStoredTime("2026-11-28 23:59:59.900").equals("23:59:59.900"));
        rejects(() -> TaskTime.normalizeTime("24:00"));
        rejects(() -> TaskTime.normalizeTime("18:60"));
        check(TaskTime.nextBoundary(TaskTime.parse("2026-11-28 23:59:40"), 1) == midnight);
        rejects(() -> timed.firstPress(midnight + 2850));
        long earlyFirst = TapSequence.firstPress(midnight, 100);
        check(TaskTime.stopShortcut(earlyFirst, 10).equals("00:00:09.900"));
        check(TaskTime.stopShortcut(midnight, 30).equals("00:00:30"));
        check(TaskTime.stopAfter(TaskTime.stopShortcut(earlyFirst, 60), earlyFirst) == earlyFirst + 60_000);
        check(TaskTime.stopAfter("", midnight) == 0);
        check(TaskTime.stopAfter("00:00:00.100", midnight) == midnight + 100);
        rejects(() -> TaskTime.stopAfter("00:00", midnight));
        rejects(() -> TaskTime.parse("2026-02-29 10:00:00"));
        rejects(() -> TaskTime.parse("2026-11-28 25:00:00"));
        rejects(() -> new TapSequence.Point(50, 0, 0, 100, 200, 100));
        List<TapSequence.Step> steps = TapSequence.plan(Arrays.asList(
            new TapSequence.Point(2, 5, 40, 100, 100, 3),
            new TapSequence.Point(9, 8, 20, 100, 200, 1)));
        List<Long> times = new ArrayList<>();
        List<Integer> points = new ArrayList<>();
        for (TapSequence.Step step : steps) {
            times.add(step.offset);
            points.add(step.point.x);
        }
        check(times.equals(Arrays.asList(0L, 100L, 200L, 300L)));
        check(points.equals(Arrays.asList(2, 2, 2, 9)));
        List<TapSequence.Step> custom = TapSequence.plan(Arrays.asList(
            new TapSequence.Point(2, 5, 0, 0, 350, 2),
            new TapSequence.Point(7, 6, 0, 0, 200, 2)));
        TapSequence.Point moved = custom.get(0).point.at(7, 9);
        check(moved.x == 7 && moved.y == 9 && moved.count == 2 && moved.interval == 350);
        check(TapSequence.findPoint(Arrays.asList(moved, custom.get(2).point), 7, 8, 2, 0, 0) == 0);
        check(TapSequence.findPoint(Arrays.asList(moved), 0, 0, 2, 0, 0) == -1);
        check(custom.get(1).offset == 350);
        check(custom.get(2).offset == 700);
        check(custom.get(3).offset == 900);
        TapSequence.Cursor once = new TapSequence.Cursor(custom);
        check(once.followingOffset() == 350 && once.offset() == 0);
        check(once.advance() && once.advance() && once.advance());
        check(once.followingOffset() == -1 && !once.advance());
        List<TapSequence.Step> withContinuous = TapSequence.plan(Arrays.asList(
                new TapSequence.Point(1, 1, 0, 0, 200, 2),
                new TapSequence.Point(2, 2, 0, 0, 100, 0),
                new TapSequence.Point(3, 3, 0, 0, 100, 1)));
        TapSequence.Cursor continuous = new TapSequence.Cursor(withContinuous);
        check(withContinuous.size() == 3);
        check(continuous.advance() && continuous.advance());
        for (int i = 0; i < 110; i++) {
            check(continuous.step().pointIndex == 1);
            check(continuous.offset() == 400 + i * 100L);
            check(continuous.followingOffset() == 500 + i * 100L);
            check(continuous.advance());
        }
        check(TapSequence.cell(0, 500, 50) == 0);
        check(TapSequence.cell(499.9f, 500, 50) == 49);
        check(TapSequence.cell(999.9f, 1000, 100) == 99);
        check(TapSequence.cell(500, 500, 50) == -1);
        check(TapSequence.cell(-1, 500, 50) == -1);
        rejects(() -> TapSequence.plan(new ArrayList<>()));
        System.out.println("Sequence tests passed");
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }

    private static void rejects(Runnable runnable) {
        try {
            runnable.run();
            throw new AssertionError("Expected invalid input");
        } catch (IllegalArgumentException expected) {
            // Expected.
        }
    }
}
