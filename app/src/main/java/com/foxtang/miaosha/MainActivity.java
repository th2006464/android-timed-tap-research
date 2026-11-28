package com.foxtang.miaosha;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff2f5fa;
    private static final int INK = 0xff18283a;
    private static final int MUTED = 0xff455971;
    private static final int BLUE = 0xff254fc2;
    private static final int WHITE = 0xffffffff;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TapRunner simulator = new TapRunner();
    private final TapGrid.Hits hits = new TapGrid.Hits();
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private List<TapSequence.Point> points;
    private PointStore store;
    private boolean simulation = true;
    private boolean recording = true;
    private boolean repeatEnabled;
    private String simulationStatus = "等待任务";
    private int hitCount;
    private TextView clock, status, serviceHint, preview, log, gridHint;
    private EditText target, advance;
    private Button gridMode, pauseControl;
    private CheckBox repeatControl;
    private LinearLayout rows;
    private TapGrid grid;

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener screenPointChanges =
            (prefs, key) -> {
                if (!simulation && PointStore.SCREEN_POINTS.equals(key)) {
                    points = store.load(false);
                    refreshPoints();
                }
            };

    private final Runnable update = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            clock.setText(TaskTime.format(now, "HH:mm:ss") + "." + (now / 100 % 10));
            updateStatus();
            ui.postDelayed(this, 100 - now % 100);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new PointStore(this);
        if (state != null) {
            simulation = state.getBoolean("simulation", true);
            recording = state.getBoolean("recording", true);
            repeatEnabled = state.getBoolean("repeat");
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (android.os.Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        build(state == null ? null : state.getString("target"),
                state == null ? null : state.getString("advance"));
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("simulation", simulation);
        state.putBoolean("recording", recording);
        state.putBoolean("repeat", repeatEnabled);
        state.putString("target", value(target));
        state.putString("advance", value(advance));
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        store.watchScreenPoints(screenPointChanges);
        if (!simulation) {
            points = store.load(false);
            refreshPoints();
        }
        update.run();
    }

    @Override protected void onPause() {
        ui.removeCallbacks(update);
        store.unwatchScreenPoints(screenPointChanges);
        super.onPause();
    }

    @Override protected void onStop() {
        simulator.cancel();
        super.onStop();
    }

    private void build(String targetText, String advanceText) {
        points = store.load(simulation);
        grid = null;
        log = null;
        serviceHint = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAPER);
        LinearLayout page = column();
        page.setPadding(dp(18), dp(18), dp(18), dp(24));
        scroll.addView(page);
        setContentView(scroll);

        TextView title = text("秒杀助手", 30, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(title);
        clock = text("", 39, INK);
        clock.setTypeface(Typeface.MONOSPACE);
        page.addView(clock);
        page.addView(text("设备本地时间", 13, MUTED));

        LinearLayout tabs = new LinearLayout(this);
        addEqual(tabs, button("网格模拟", simulation, v -> switchTo(true)));
        addEqual(tabs, button("屏幕点击", !simulation, v -> switchTo(false)));
        page.addView(tabs);

        LinearLayout settings = card(page);
        heading(settings, "触发时间");
        settings.addView(text("目标时间（年-月-日 时:分:秒）", 14, MUTED));
        target = input(false, targetText == null ? quickTime() : targetText);
        target.setSingleLine(true);
        settings.addView(target);
        LinearLayout leadRow = new LinearLayout(this);
        leadRow.setGravity(Gravity.CENTER_VERTICAL);
        leadRow.addView(text("提前量（ms，步进 100）", 14, MUTED),
                new LinearLayout.LayoutParams(0, -2, 1));
        advance = input(true, advanceText == null ? String.valueOf(store.advance()) : advanceText);
        advance.setContentDescription("提前量，单位毫秒");
        leadRow.addView(advance, new LinearLayout.LayoutParams(dp(100), -2));
        settings.addView(leadRow);

        LinearLayout adjust = new LinearLayout(this);
        addEqual(adjust, button("−100 ms", false, v -> adjustAdvance(-100)));
        addEqual(adjust, button("+100 ms", false, v -> adjustAdvance(100)));
        addEqual(adjust, button("5 秒后", false, v -> target.setText(quickTime())));
        settings.addView(adjust);
        LinearLayout boundaries = new LinearLayout(this);
        addEqual(boundaries, button("下一个整点", false, v -> selectBoundary(60)));
        addEqual(boundaries, button("下一个半小时刻度", false, v -> selectBoundary(30)));
        settings.addView(boundaries);
        preview = text("", 14, MUTED);
        settings.addView(preview);
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreview();
            }
            @Override public void afterTextChanged(android.text.Editable e) {}
        };
        target.addTextChangedListener(watcher);
        advance.addTextChangedListener(watcher);
        updatePreview();

        repeatControl = new CheckBox(this);
        repeatControl.setText("循环点击，直到手动停止");
        repeatControl.setChecked(repeatEnabled);
        repeatControl.setOnCheckedChangeListener((button, checked) -> repeatEnabled = checked);
        settings.addView(repeatControl);

        LinearLayout controls = new LinearLayout(this);
        addEqual(controls, button(simulation ? "开始模拟" : "安排真实点击", true, v -> start()));
        pauseControl = button("暂停", false, v -> pauseOrResume());
        addEqual(controls, pauseControl);
        addEqual(controls, button("停止", false, v -> cancel()));
        settings.addView(controls);
        status = text("", 15, INK);
        settings.addView(status);

        if (!simulation) addScreenOptions(page);
        if (simulation) addGrid(page);

        LinearLayout pointCard = card(page);
        heading(pointCard, "点击点 · 按列表顺序执行");
        pointCard.addView(text("每轮次数是每个点点几下。点击间隔决定何时发出下一次点击。", 13, MUTED));
        rows = column();
        pointCard.addView(rows);
        refreshPoints();
        if (simulation) {
            LinearLayout logCard = card(page);
            heading(logCard, "最近 10 次网格命中");
            log = text("", 13, MUTED);
            logCard.addView(log);
            showLog();
        }
        updateStatus();
    }

    private void switchTo(boolean next) {
        if (simulation == next) return;
        simulator.cancel();
        String timeText = value(target), lead = value(advance);
        simulation = next;
        build(timeText, lead);
    }

    private void addScreenOptions(LinearLayout page) {
        LinearLayout card = card(page);
        heading(card, "屏幕选点");
        serviceHint = text("", 14, MUTED);
        card.addView(serviceHint);
        card.addView(button("打开无障碍设置", false,
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))));
        card.addView(button("打开悬浮选点工具", false, v -> {
            try {
                service().showToolbar();
                toast("切到目标 App，再用侧栏「加点」");
            } catch (RuntimeException e) {
                toast(e.getMessage() == null ? "无法打开悬浮选点工具" : e.getMessage());
            }
        }));
        card.addView(button("隐藏悬浮工具和点位", false, v -> {
            if (!screenPlanLocked() && TapService.connected != null) TapService.connected.hideOverlays();
        }));
        LinearLayout presets = new LinearLayout(this);
        addEqual(presets, button("保存点位方案", false, v -> savePreset()));
        addEqual(presets, button("载入点位方案", false, v -> loadPreset()));
        card.addView(presets);
        card.addView(text("选点时可拖动已有编号。完成选点后，切回目标 App 可直接在侧栏暂停、继续或停止。", 13, MUTED));
    }

    private void savePreset() {
        List<TapSequence.Point> current = store.load(false);
        if (current.isEmpty()) {
            toast("请先添加点击点");
            return;
        }
        EditText nameInput = input(false, "");
        nameInput.setSingleLine(true);
        nameInput.setHint("例如：商品详情页");
        LinearLayout fields = column();
        fields.setPadding(dp(20), 0, dp(20), 0);
        fields.addView(nameInput);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("保存点位方案").setView(fields)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = value(nameInput);
                    if (name.isEmpty() || name.length() > 40) {
                        toast("请输入 1–40 个字符的方案名称");
                        return;
                    }
                    Runnable save = () -> {
                        store.savePreset(name, current);
                        toast("已保存 · " + name);
                        dialog.dismiss();
                    };
                    if (store.presetNames().contains(name)) {
                        new AlertDialog.Builder(this).setTitle("覆盖同名方案？")
                                .setNegativeButton("取消", null)
                                .setPositiveButton("覆盖", (d, which) -> save.run()).show();
                    } else {
                        save.run();
                    }
                }));
        dialog.show();
    }

    private void loadPreset() {
        if (screenPlanLocked()) return;
        List<String> names = store.presetNames();
        if (names.isEmpty()) {
            toast("还没有保存的点位方案");
            return;
        }
        new AlertDialog.Builder(this).setTitle("载入点位方案")
                .setItems(names.toArray(new String[0]), (dialog, index) -> {
                    points = store.loadPreset(names.get(index));
                    savePoints();
                    toast("已载入 · " + names.get(index));
                }).setNegativeButton("取消", null).show();
    }

    private void addGrid(LinearLayout page) {
        LinearLayout card = card(page);
        heading(card, "50 × 100 测试网格");
        gridHint = text("", 13, MUTED);
        card.addView(gridHint);
        LinearLayout bar = new LinearLayout(this);
        gridMode = button("", false, v -> {
            recording = !recording;
            updateGridMode();
        });
        addEqual(bar, gridMode);
        addEqual(bar, button("清除命中", false, v -> {
            if (!simulator.isActive()) clearHits();
        }));
        card.addView(bar);
        grid = new TapGrid(this, points, hits, this::onGridTap);
        card.addView(grid, new LinearLayout.LayoutParams(-1, dp(400)));
        updateGridMode();
    }

    private void updateGridMode() {
        gridMode.setText(recording ? "切换到接收触摸" : "切换到添加点");
        gridHint.setText(recording ? "添加点模式 · 轻触网格添加位置" : "接收模式 · 记录真实触摸的格子");
    }

    private void onGridTap(int col, int row, long uptime) {
        if (simulator.isActive()) return;
        if (!recording) {
            long wall = System.currentTimeMillis() - (SystemClock.uptimeMillis() - uptime);
            hit(col, row, wall, "触摸抬起");
        } else if (points.size() >= TapSequence.MAX_POINTS) {
            toast("已达到 30 个点击点上限");
        } else {
            points.add(new TapSequence.Point(col, row, 0, 0, PointStore.DEFAULT_INTERVAL, 1));
            savePoints();
        }
    }

    private void start() {
        try {
            int lead = number(advance);
            long first = TapSequence.firstPress(TaskTime.parse(value(target)), lead);
            if (first <= System.currentTimeMillis()) {
                throw new IllegalArgumentException("首击时间已过，请重新设置时间");
            }
            if (simulation) {
                if (simulator.isActive()) throw new IllegalStateException("请先取消当前模拟");
                List<TapSequence.Step> plan = TapSequence.plan(points);
                simulator.start(plan, first, repeatEnabled, (step, due, callback) -> {
                    long wall = System.currentTimeMillis();
                    long deviation = SystemClock.uptimeMillis() - due;
                    hit(step.point.x, step.point.y, wall, String.format(java.util.Locale.US,
                            "点 %d · %+d ms", step.pointIndex + 1, deviation));
                    callback.done(null);
                }, failure -> {
                    simulationStatus = failure == null ? "已完成 · " + plan.size() + " 次命中" : failure;
                    updateStatus();
                });
                clearHits();
                simulationStatus = (repeatEnabled ? "循环 · " : "") + "已安排 · 首击 "
                        + TaskTime.format(first, "MM-dd HH:mm:ss.SSS");
            } else {
                if (first - System.currentTimeMillis() < 1000) {
                    throw new IllegalArgumentException("请至少预留 1 秒，用于切换到目标界面");
                }
                points = store.load(false);
                service().arm(points, first, repeatEnabled);
                refreshPoints();
            }
            store.saveAdvance(lead);
            updateStatus();
        } catch (IllegalArgumentException | IllegalStateException e) {
            toast(e.getMessage());
        }
    }

    private void pauseOrResume() {
        if (simulation && simulator.isActive()) {
            if (simulator.isPaused()) {
                simulator.resume();
                simulationStatus = "已继续";
            } else {
                simulator.pause();
                simulationStatus = "已暂停";
            }
        } else if (!simulation && TapService.connected != null) {
            TapService.connected.togglePause();
        }
        updateStatus();
    }

    private void cancel() {
        if (simulation) simulator.cancel();
        else if (TapService.connected != null) TapService.connected.cancel();
        updateStatus();
    }

    private TapService service() {
        if (TapService.connected == null) throw new IllegalStateException("请先开启「秒杀助手」无障碍服务");
        return TapService.connected;
    }

    private void updateStatus() {
        TapService service = TapService.connected;
        status.setText(simulation ? simulationStatus : service == null ? "无障碍服务未连接" : service.status());
        boolean active = simulation ? simulator.isActive() : service != null && service.isActive();
        boolean paused = simulation ? simulator.isPaused() : service != null && service.isPaused();
        pauseControl.setEnabled(active);
        pauseControl.setText(paused ? "继续" : "暂停");
        repeatControl.setEnabled(!active);
        if (serviceHint != null) serviceHint.setText(service == null
                ? "需要启用「秒杀助手」无障碍服务" : "无障碍服务已连接");
    }

    private void clearHits() {
        events.clear();
        hitCount = 0;
        grid.clearHits();
        showLog();
    }

    private void hit(int col, int row, long wall, String details) {
        grid.hit(col, row);
        hitCount++;
        if (events.size() == 10) events.removeLast();
        events.addFirst(TaskTime.format(wall, "HH:mm:ss.SSS") + "  ·  列 " + (col + 1) + " 行 "
                + (row + 1) + "  ·  " + details);
        showLog();
    }

    private void showLog() {
        if (log == null) return;
        StringBuilder lines = new StringBuilder("累计 ").append(hitCount).append(" 次");
        for (String event : events) lines.append('\n').append(event);
        log.setText(lines);
    }

    private void updatePreview() {
        try {
            long first = TapSequence.firstPress(TaskTime.parse(value(target)), number(advance));
            preview.setText("计划首击  " + TaskTime.format(first, "MM-dd HH:mm:ss.SSS"));
        } catch (IllegalArgumentException e) {
            preview.setText("请填写有效时间和提前量");
        }
    }

    private void adjustAdvance(int delta) {
        int old;
        try {
            old = number(advance);
        } catch (IllegalArgumentException e) {
            old = 0;
        }
        advance.setText(String.valueOf(Math.max(0L, Math.min(60_000L, (long) old + delta))));
    }

    private void selectBoundary(int minutes) {
        long next = TaskTime.nextBoundary(System.currentTimeMillis(), minutes);
        target.setText(TaskTime.format(next, "yyyy-MM-dd HH:mm:ss"));
    }

    private String quickTime() {
        long futureSecond = ((System.currentTimeMillis() + 5999) / 1000) * 1000;
        return TaskTime.format(futureSecond, "yyyy-MM-dd HH:mm:ss");
    }

    private void refreshPoints() {
        if (grid != null) grid.setPoints(points);
        rows.removeAllViews();
        if (points.isEmpty()) {
            rows.addView(text(simulation ? "轻触网格添加第一个点" : "使用悬浮工具添加第一个点", 14, MUTED));
            return;
        }
        for (int i = 0; i < points.size(); i++) {
            final int index = i;
            TapSequence.Point p = points.get(i);
            String position = simulation ? "列 " + (p.x + 1) + " / 行 " + (p.y + 1) : p.x + ", " + p.y + " px";
            rows.addView(text((i + 1) + ".  " + position + "  ·  " + p.count + " 次  ·  " + p.interval + " ms",
                    15, INK));
            LinearLayout actions = new LinearLayout(this);
            addEqual(actions, button("设置", false, v -> editPoint(index)));
            Button up = button("上移", false, v -> {
                if (screenPlanLocked()) return;
                Collections.swap(points, index - 1, index);
                savePoints();
            });
            up.setEnabled(i > 0);
            addEqual(actions, up);
            addEqual(actions, button("移除", false, v -> {
                if (screenPlanLocked()) return;
                points.remove(index);
                savePoints();
            }));
            rows.addView(actions);
        }
    }

    private void savePoints() {
        store.save(simulation, points);
        if (!simulation && TapService.connected != null) TapService.connected.refreshMarkers();
        refreshPoints();
    }

    private boolean screenPlanLocked() {
        TapService service = TapService.connected;
        if (simulation || service == null || !service.isActive()) return false;
        toast("请先取消当前屏幕点击任务");
        return true;
    }

    private void editPoint(int index) {
        if (screenPlanLocked()) return;
        TapSequence.Point p = points.get(index);
        LinearLayout fields = column();
        fields.setPadding(dp(20), 0, dp(20), 0);
        fields.addView(text("每轮点击次数（1–100）", 14, MUTED));
        EditText count = input(true, String.valueOf(p.count));
        fields.addView(count);
        fields.addView(text("点击间隔（100–60000 ms）", 14, MUTED));
        EditText interval = input(true, String.valueOf(p.interval));
        fields.addView(interval);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("第 " + (index + 1) + " 个点击点")
                .setView(fields).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                points.set(index, p.withTiming(number(interval), number(count)));
                savePoints();
                dialog.dismiss();
            } catch (IllegalArgumentException e) {
                toast("请输入有效的点击次数和间隔");
            }
        }));
        dialog.show();
    }

    private EditText input(boolean numeric, String contents) {
        EditText view = new EditText(this);
        view.setInputType(numeric ? InputType.TYPE_CLASS_NUMBER
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        view.setText(contents);
        view.setTextSize(16);
        return view;
    }

    private String value(EditText field) {
        return field.getText().toString().trim();
    }

    private int number(EditText field) {
        try {
            return Integer.parseInt(value(field));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("请输入有效的整数");
        }
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout card(LinearLayout page) {
        LinearLayout card = column();
        GradientDrawable background = new GradientDrawable();
        background.setColor(WHITE);
        background.setCornerRadius(dp(16));
        card.setBackground(background);
        card.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(12);
        page.addView(card, params);
        return card;
    }

    private void heading(LinearLayout parent, String title) {
        TextView view = text(title, 19, INK);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, 0, 0, dp(5));
        parent.addView(view);
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(size);
        return view;
    }

    private Button button(String label, boolean primary, View.OnClickListener listener) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(label);
        view.setTextColor(primary ? WHITE : BLUE);
        view.setBackgroundTintList(ColorStateList.valueOf(primary ? BLUE : 0xffe6edff));
        view.setMinimumHeight(dp(46));
        view.setOnClickListener(listener);
        return view;
    }

    private void addEqual(LinearLayout row, Button button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (row.getChildCount() != 0) params.leftMargin = dp(5);
        row.addView(button, params);
    }

    private void toast(String value) {
        Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
