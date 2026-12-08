package com.foxtang.miaosha;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.ContentObserver;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.EditorInfo;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff2f5fa;
    private static final int INK = 0xff18283a;
    private static final int MUTED = 0xff455971;
    private static final int BLUE = 0xff254fc2;
    private static final int WHITE = 0xffffffff;
    private static final int IMPORT_TASK = 71;
    private static final String AUTO_ENABLE_ACCESSIBILITY = "autoEnableAccessibility";
    private enum Page { SCREEN, GRID, SETTINGS }

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final TapGrid.Hits hits = new TapGrid.Hits();
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private List<TapSequence.Point> points;
    private PointStore store;
    private Page page = Page.SCREEN;
    private Page workPage = Page.SCREEN;
    private boolean accessibilityEnabled;
    private boolean autoEnableAccessibility;
    private boolean autoEnableAttempted;
    private int taskMode = -1;
    private String taskName = "";
    private LinearLayout taskList, currentTaskCard, taskEditor, timedSettings, stopShortcuts;
    private TextView taskModeLabel, stopLabel;
    private LinearLayout pointPanel, saveBar;
    private TextView saveState;
    private String draftTarget, draftAdvance, draftStop;
    private long lastBoundarySelection;
    private int testScroll, screenScroll;
    private int hitCount;
    private TextView clock, status, serviceHint, preview, log;
    private EditText target, advance, stopTime;
    private Button autoAdvance;
    private TextView advanceProbeStatus;
    private long taskEditorRevision;
    private Button accessibilitySettings;
    private Button overlayToggle;
    private Button adbEnable;
    private TextView settingsServiceStatus, adbProgress;
    private LinearLayout accessibilityBanner;
    private ScrollView scroll;
    private ClockBadge floatingClock;
    private LinearLayout rows;
    private TapGrid grid;

    private final ContentObserver accessibilityChanges = new ContentObserver(ui) {
        @Override public void onChange(boolean selfChange) {
            accessibilityEnabled = isTapServiceEnabled();
        }
    };

    private final Runnable savedTasksUpdate = () -> {
        if (page != Page.SCREEN) return;
        refreshSavedTasks();
        updateSaveBar();
    };

    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener taskChanges =
            (prefs, key) -> {
                if (page != Page.SCREEN) return;
                if (PointStore.SCREEN_POINTS.equals(key)) {
                    points = store.load();
                    refreshPoints();
                } else if (PointStore.savedTasksChanged(key)) {
                    ui.removeCallbacks(savedTasksUpdate);
                    ui.post(savedTasksUpdate);
                }
            };

    private final Runnable update = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            TapService service = TapService.connected;
            if (service != null && !AdbAccessibility.progress().message.isEmpty()) {
                AdbAccessibility.clearResult();
            }
            tryAutoEnableAccessibility();
            if (page == Page.SCREEN) {
                clock.setText(TaskTime.clockText(now));
                floatingClock.update(now, service == null ? 0 : service.scheduledFirstPress(),
                        service == null ? "" : service.clockStatus());
                updateFloatingClock();
                updateStatus();
            } else if (page == Page.SETTINGS) {
                updateSettingsStatus();
            }
            ui.postDelayed(this, 100 - now % 100);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new PointStore(this);
        autoEnableAccessibility = getPreferences(MODE_PRIVATE).getBoolean(AUTO_ENABLE_ACCESSIBILITY, false);
        TaskDraft draft = store.loadDraft();
        draftTarget = draft == null ? quickTime() : draft.target;
        draftAdvance = draft == null ? String.valueOf(store.advance()) : draft.advance;
        draftStop = draft == null ? "" : draft.stop;
        if (draft != null) {
            taskName = draft.name;
            taskMode = draft.timed ? 1 : 0;
        }
        if (state != null) {
            workPage = state.getBoolean("testing") ? Page.GRID : Page.SCREEN;
            page = state.getBoolean("settings") ? Page.SETTINGS : workPage;
            testScroll = state.getInt("testScroll");
            screenScroll = state.getInt("screenScroll");
            lastBoundarySelection = state.getLong("lastBoundarySelection");
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(PAPER);
        getWindow().setNavigationBarColor(PAPER);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | (android.os.Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0));
        build();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        rememberPage();
        state.putBoolean("testing", workPage == Page.GRID);
        state.putBoolean("settings", page == Page.SETTINGS);
        state.putInt("testScroll", testScroll);
        state.putInt("screenScroll", screenScroll);
        state.putLong("lastBoundarySelection", lastBoundarySelection);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        getContentResolver().registerContentObserver(Settings.Secure.getUriFor(
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, accessibilityChanges);
        accessibilityEnabled = isTapServiceEnabled();
        TapService.setAppForeground(true);
        store.watchChanges(taskChanges);
        if (page == Page.SCREEN) {
            points = store.load();
            refreshSavedTasks();
            refreshPoints();
        }
        update.run();
    }

    @Override protected void onStart() {
        super.onStart();
        autoEnableAttempted = false;
    }

    @Override protected void onPause() {
        ui.removeCallbacks(update);
        ui.removeCallbacks(savedTasksUpdate);
        getContentResolver().unregisterContentObserver(accessibilityChanges);
        TapService.setAppForeground(false);
        store.unwatchChanges(taskChanges);
        super.onPause();
    }

    private void build() {
        grid = null;
        log = null;
        serviceHint = null;
        LinearLayout shell = column();
        shell.setBackgroundColor(PAPER);
        if (page == Page.SCREEN) addAccessibilityStatus(shell);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(18), dp(6), dp(18), 0);
        addEqual(tabs, button("屏幕点击", page == Page.SCREEN, v -> switchTo(Page.SCREEN)));
        addEqual(tabs, button("测试网格", page == Page.GRID, v -> switchTo(Page.GRID)));
        addEqual(tabs, button("设置", page == Page.SETTINGS, v -> switchTo(Page.SETTINGS)));
        shell.addView(tabs);
        if (page == Page.SCREEN) addOverlayToggle(shell);

        FrameLayout content = new FrameLayout(this);
        shell.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        if (page == Page.SCREEN) addSaveBar(shell);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout body = column();
        body.setPadding(dp(18), dp(8), dp(18), dp(20));
        scroll.addView(body);
        setContentView(shell);

        if (page == Page.GRID) {
            addGrid(body);
        } else if (page == Page.SETTINGS) {
            addSettingsPage(body);
        } else {
            buildScreenPage(body);
            floatingClock = new ClockBadge(this);
            FrameLayout.LayoutParams chip = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.RIGHT);
            chip.setMargins(0, dp(6), dp(12), 0);
            floatingClock.setVisibility(View.GONE);
            content.addView(floatingClock, chip);
            scroll.setOnScrollChangeListener((v, x, y, oldX, oldY) -> updateFloatingClock());
        }
        ScrollView current = scroll;
        int offset = page == Page.GRID ? testScroll : page == Page.SCREEN ? screenScroll : 0;
        if (offset > 0) current.post(() -> current.scrollTo(0, offset));
    }

    private void addSaveBar(LinearLayout shell) {
        saveBar = new LinearLayout(this);
        saveBar.setGravity(Gravity.CENTER_VERTICAL);
        saveBar.setPadding(dp(18), dp(5), dp(18), dp(5));
        saveBar.setBackgroundColor(WHITE);
        saveBar.setElevation(dp(5));
        saveState = text("", 14, MUTED);
        saveState.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        saveBar.addView(saveState, new LinearLayout.LayoutParams(0, -2, 1));
        saveBar.addView(button("保存任务", true, v -> savePreset()));
        shell.addView(saveBar);
    }

    private void addAccessibilityStatus(LinearLayout shell) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(3), dp(8), dp(3));
        serviceHint = text("", 15, MUTED);
        serviceHint.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        serviceHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        row.addView(serviceHint, new LinearLayout.LayoutParams(0, -2, 1));
        accessibilitySettings = button("启用选项", false, v -> switchTo(Page.SETTINGS));
        row.addView(accessibilitySettings);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(18), dp(7), dp(18), 0);
        shell.addView(row, params);
        accessibilityBanner = row;
    }

    private void addOverlayToggle(LinearLayout shell) {
        overlayToggle = button("", false, v -> {
            TapService service = TapService.connected;
            if (service != null && service.overlaysVisible()) {
                if (screenPlanLocked()) return;
                service.hideOverlays();
            } else {
                openPointTools();
            }
            updateOverlayToggle();
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(dp(18), 0, dp(18), 0);
        shell.addView(overlayToggle, params);
        updateOverlayToggle();
    }

    private void updateOverlayToggle() {
        TapService service = TapService.connected;
        String label = service != null && service.overlaysVisible()
                ? "隐藏悬浮工具和点位" : "显示悬浮工具和点位";
        if (!android.text.TextUtils.equals(overlayToggle.getText(), label)) overlayToggle.setText(label);
    }

    private boolean isTapServiceEnabled() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName expected = new ComponentName(this, TapService.class);
        for (String component : enabled.split(":")) {
            if (expected.equals(ComponentName.unflattenFromString(component))) return true;
        }
        return false;
    }

    private void tryAutoEnableAccessibility() {
        if (!autoEnableAccessibility || autoEnableAttempted || accessibilityEnabled
                || TapService.connected != null) return;
        autoEnableAttempted = true;
        AdbAccessibility.start();
    }

    private void addSettingsPage(LinearLayout body) {
        LinearLayout accessibility = card(body);
        heading(accessibility, "无障碍服务");
        settingsServiceStatus = text("", 15, MUTED);
        settingsServiceStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        accessibility.addView(settingsServiceStatus);
        adbEnable = button("通过本机 ADB 开启", true, v -> {
            AdbAccessibility.start();
            updateSettingsStatus();
        });
        int[][] states = {{-android.R.attr.state_enabled}, {}};
        adbEnable.setBackgroundTintList(new ColorStateList(states, new int[]{0xffe6edf6, BLUE}));
        adbEnable.setTextColor(new ColorStateList(states, new int[]{MUTED, WHITE}));
        accessibility.addView(adbEnable, new LinearLayout.LayoutParams(-1, -2));
        accessibility.addView(text("连接 " + LocalAdb.ENDPOINT + "。首次连接时在系统弹窗中允许调试。", 13, MUTED));
        adbProgress = text("", 14, INK);
        adbProgress.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        accessibility.addView(adbProgress);

        Switch automatic = new Switch(this);
        automatic.setText("自动开启无障碍服务");
        automatic.setTextColor(INK);
        automatic.setTextSize(16);
        automatic.setMinHeight(dp(48));
        automatic.setChecked(autoEnableAccessibility);
        automatic.setOnCheckedChangeListener((view, checked) -> {
            autoEnableAccessibility = checked;
            getPreferences(MODE_PRIVATE).edit().putBoolean(AUTO_ENABLE_ACCESSIBILITY, checked).apply();
            if (checked) {
                autoEnableAttempted = false;
                tryAutoEnableAccessibility();
            }
            updateSettingsStatus();
        });
        accessibility.addView(automatic, new LinearLayout.LayoutParams(-1, -2));
        accessibility.addView(text("打开或返回秒杀助手时，若服务未启用，会通过本机 ADB 尝试一次。", 13, MUTED));
        accessibility.addView(button("打开系统无障碍设置", false,
                v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))),
                new LinearLayout.LayoutParams(-1, -2));

        LinearLayout about = card(body);
        heading(about, "关于秒杀助手");
        String version = "未知";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            // The package manager normally has the manifest for this process.
        }
        about.addView(text("版本 " + version, 15, MUTED));
        updateSettingsStatus();
    }

    private void updateSettingsStatus() {
        boolean connected = TapService.connected != null;
        String state = accessibilityStatus(connected);
        if (!android.text.TextUtils.equals(settingsServiceStatus.getText(), state)) {
            settingsServiceStatus.setText(state);
            settingsServiceStatus.setTextColor(connected ? 0xff176744 : accessibilityEnabled ? MUTED : 0xffa22521);
        }
        AdbAccessibility.Progress progress = AdbAccessibility.progress();
        adbEnable.setEnabled(!connected && !progress.running);
        if (!android.text.TextUtils.equals(adbProgress.getText(), progress.message)) {
            adbProgress.setText(progress.message);
        }
        adbProgress.setVisibility(progress.message.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void buildScreenPage(LinearLayout page) {
        points = store.load();
        TextView title = text("秒杀助手", 30, INK);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        page.addView(title);
        clock = text(TaskTime.clockText(System.currentTimeMillis()), 39, INK);
        clock.setTypeface(Typeface.MONOSPACE);
        page.addView(clock);
        page.addView(text("设备本地时间", 13, MUTED));

        LinearLayout saved = card(page);
        LinearLayout savedHeader = new LinearLayout(this);
        savedHeader.setGravity(Gravity.CENTER_VERTICAL);
        heading(savedHeader, "已保存的任务").setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        savedHeader.addView(taskAction("导入", false, v -> chooseTaskFile()));
        savedHeader.addView(button("＋ 创建任务", true, v -> createTask()));
        saved.addView(savedHeader);
        taskList = column();
        saved.addView(taskList);

        currentTaskCard = card(page);
        heading(currentTaskCard, "当前任务");
        taskEditor = column();
        currentTaskCard.addView(taskEditor);
        taskModeLabel = text("", 17, INK);
        taskEditor.addView(taskModeLabel);
        timedSettings = column();
        taskEditor.addView(timedSettings);
        timedSettings.addView(text("目标时间（时:分或时:分:秒）", 14, MUTED));
        target = input(false, draftTarget);
        setupTimeInput(target, false);
        timedSettings.addView(target);
        LinearLayout leadRow = new LinearLayout(this);
        leadRow.setGravity(Gravity.CENTER_VERTICAL);
        leadRow.addView(text("提前量（ms）", 14, MUTED),
                new LinearLayout.LayoutParams(0, -2, 1));
        advance = input(true, draftAdvance);
        advance.setContentDescription("提前量，单位毫秒");
        leadRow.addView(advance, new LinearLayout.LayoutParams(dp(100), -2));
        timedSettings.addView(leadRow);

        LinearLayout adjust = new LinearLayout(this);
        addEqual(adjust, taskAction("−100 ms", false, v -> adjustAdvance(-100)));
        addEqual(adjust, taskAction("−50 ms", false, v -> adjustAdvance(-TapSequence.ADVANCE_STEP_MS)));
        addEqual(adjust, taskAction("+50 ms", false, v -> adjustAdvance(TapSequence.ADVANCE_STEP_MS)));
        addEqual(adjust, taskAction("+100 ms", false, v -> adjustAdvance(100)));
        timedSettings.addView(adjust);
        autoAdvance = button("自动匹配提前量", false, v -> matchAdvance());
        timedSettings.addView(autoAdvance);
        advanceProbeStatus = text("", 14, MUTED);
        advanceProbeStatus.setVisibility(View.GONE);
        timedSettings.addView(advanceProbeStatus);
        LinearLayout boundaries = new LinearLayout(this);
        addEqual(boundaries, button("下一分钟", false, v -> selectBoundary(1)));
        addEqual(boundaries, button("下半小时", false, v -> selectBoundary(30)));
        addEqual(boundaries, button("下一小时", false, v -> selectBoundary(60)));
        timedSettings.addView(boundaries);
        preview = text("", 14, MUTED);
        timedSettings.addView(preview);
        android.text.TextWatcher watcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreview();
                if (taskMode >= 0) store.saveDraft(draftFromFields());
                updateSaveBar();
            }
            @Override public void afterTextChanged(android.text.Editable e) {
                if (e == advance.getText() && autoAdvance.isEnabled()) {
                    advanceProbeStatus.setVisibility(View.GONE);
                }
            }
        };
        stopLabel = text("", 14, MUTED);
        taskEditor.addView(stopLabel);
        stopTime = input(false, draftStop);
        setupTimeInput(stopTime, true);
        taskEditor.addView(stopTime);
        target.addTextChangedListener(watcher);
        advance.addTextChangedListener(watcher);
        stopTime.addTextChangedListener(watcher);
        updatePreview();
        stopShortcuts = new LinearLayout(this);
        addEqual(stopShortcuts, button("10 秒后", false, v -> setStopShortcut(10)));
        addEqual(stopShortcuts, button("30 秒后", false, v -> setStopShortcut(30)));
        addEqual(stopShortcuts, button("1 分钟后", false, v -> setStopShortcut(60)));
        taskEditor.addView(stopShortcuts);

        taskEditor.addView(text("切到目标 App，点侧栏 ▶ 保存并启动。", 13, MUTED));
        status = text("", 15, INK);
        currentTaskCard.addView(status);
        pointPanel = card(page);
        heading(pointPanel, "点击点 · 按列表顺序执行");
        pointPanel.addView(text("次数填 0 时，该点持续点击，后续点位不会执行。", 13, MUTED));
        rows = column();
        pointPanel.addView(rows);
        refreshTaskPanel();
        refreshPoints();
        updateStatus();
    }

    private void switchTo(Page next) {
        if (page == next) return;
        rememberPage();
        page = next;
        if (next != Page.SETTINGS) workPage = next;
        build();
    }

    @Override public void onBackPressed() {
        if (page == Page.SETTINGS) switchTo(workPage);
        else super.onBackPressed();
    }

    private void rememberPage() {
        if (page == Page.GRID) {
            testScroll = scroll.getScrollY();
        } else if (page == Page.SCREEN) {
            screenScroll = scroll.getScrollY();
            draftTarget = value(target);
            draftAdvance = value(advance);
            draftStop = value(stopTime);
        }
    }

    private void updateFloatingClock() {
        boolean visible = scroll.getScrollY() >= clock.getBottom() && clock.getHeight() > 0;
        floatingClock.setVisibility(visible ? View.VISIBLE : View.GONE);
    }

    private void openPointTools() {
        try {
            service().showToolbar();
        } catch (RuntimeException error) {
            toast(error.getMessage() == null ? "无法显示悬浮点和侧栏" : error.getMessage());
        }
    }

    private void createTask() {
        if (screenPlanLocked()) return;
        LinearLayout fields = column();
        fields.setPadding(dp(24), 0, dp(24), 0);
        EditText nameInput = input(false, "");
        nameInput.setSingleLine(true);
        nameInput.setHint("任务名称（留空使用创建时间）");
        fields.addView(nameInput);
        RadioGroup modes = new RadioGroup(this);
        RadioButton manual = new RadioButton(this);
        manual.setId(View.generateViewId());
        manual.setText("手动运行");
        RadioButton timed = new RadioButton(this);
        timed.setId(View.generateViewId());
        timed.setText("定时开始");
        modes.addView(manual);
        modes.addView(timed);
        modes.check(manual.getId());
        fields.addView(modes);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("创建任务").setView(fields)
                .setNegativeButton("取消", null).setPositiveButton("创建", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    if (screenPlanLocked()) return;
                    String name;
                    try {
                        name = TaskDraft.creationName(value(nameInput), System.currentTimeMillis(),
                                store::hasPreset);
                    } catch (IllegalArgumentException invalidName) {
                        nameInput.setError(invalidName.getMessage());
                        return;
                    }
                    boolean timedStart = modes.getCheckedRadioButtonId() == timed.getId();
                    dialog.dismiss();
                    beginNewTask(name, timedStart);
                }));
        dialog.show();
    }

    private void beginNewTask(String name, boolean timed) {
        openTaskEditor(new TaskDraft(name, timed, quickTime(), String.valueOf(store.advance()), ""),
                new ArrayList<>(), "");
    }

    private void refreshSavedTasks() {
        taskList.removeAllViews();
        List<String> names = store.presetNames();
        if (names.isEmpty()) taskList.addView(text("尚未保存任务", 14, MUTED));
        String selectedTask = store.selectedTask();
        for (String name : names) {
            TapTask task = store.loadTask(name);
            boolean selected = name.equals(selectedTask);
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout summary = column();
            TextView label = text(name, 15, selected ? BLUE : INK);
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            summary.addView(label);
            String details = task.label() + " · " + store.loadPreset(name).size() + " 个点";
            if (task.timed) {
                try {
                    long first = task.plannedFirst(System.currentTimeMillis());
                    details += " · 首击 " + TaskTime.format(first, "HH:mm:ss.SSS");
                } catch (IllegalArgumentException invalidTime) {
                    details += " · 待设置时间";
                }
            }
            summary.addView(text(details, 12, MUTED));
            if (selected) summary.addView(text("当前侧栏任务", 12, BLUE));
            row.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(taskAction("加载", selected, v -> selectSavedTask(name)));
            row.addView(taskAction("分享", false, v -> sharePreset(name)));
            row.addView(taskAction("删除", false, v -> deleteTask(name)));
            taskList.addView(row);
        }
    }

    private void sharePreset(String name) {
        if (screenPlanLocked()) return;
        try {
            Uri file = TaskShareProvider.createShare(this,
                    new SharedTask(name, store.loadTask(name), store.loadPreset(name)));
            Intent send = new Intent(Intent.ACTION_SEND).setType(TaskShareProvider.MIME_TYPE)
                    .putExtra(Intent.EXTRA_STREAM, file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            send.setClipData(ClipData.newRawUri(name, file));
            startActivity(Intent.createChooser(send, "分享任务配置"));
        } catch (IOException error) {
            toast(error.getMessage());
        } catch (ActivityNotFoundException error) {
            toast("系统中没有可分享文件的应用");
        }
    }

    private void chooseTaskFile() {
        if (screenPlanLocked()) return;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try {
            startActivityForResult(pick, IMPORT_TASK);
        } catch (ActivityNotFoundException error) {
            toast("系统文件选择器不可用");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != IMPORT_TASK || result != RESULT_OK || data == null) return;
        Uri file = data.getData();
        if (file == null || !"content".equals(file.getScheme())) {
            toast("无法读取所选文件");
            return;
        }
        new Thread(() -> importTaskFile(file), "import-task-file").start();
    }

    private void importTaskFile(Uri file) {
        SharedTask task;
        try (InputStream input = getContentResolver().openInputStream(file)) {
            if (input == null) throw new IOException("无法打开所选文件");
            task = SharedTask.read(input);
        } catch (IOException | IllegalArgumentException | SecurityException error) {
            String message = error instanceof SecurityException || error.getMessage() == null
                    ? "无法读取所选文件" : error.getMessage();
            ui.post(() -> showImportResult(message));
            return;
        }
        ui.post(() -> showImportResult("已导入 · " + store.importPreset(task)));
    }

    private void showImportResult(String message) {
        if (!isFinishing() && !isDestroyed()) toast(message);
    }

    private void refreshTaskPanel() {
        refreshSavedTasks();
        int editorVisibility = taskMode < 0 ? View.GONE : View.VISIBLE;
        currentTaskCard.setVisibility(editorVisibility);
        pointPanel.setVisibility(editorVisibility);
        saveBar.setVisibility(editorVisibility);
        timedSettings.setVisibility(taskMode == 1 ? View.VISIBLE : View.GONE);
        stopLabel.setText(taskMode == 1 ? "自动停止时间（快捷项从计划首击算起）" : "运行时长（秒，可留空）");
        stopShortcuts.setVisibility(taskMode == 1 ? View.VISIBLE : View.GONE);
        stopTime.setInputType(taskMode == 1
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                : InputType.TYPE_CLASS_NUMBER);
        stopTime.setHint(taskMode == 1 ? "时:分或时:分:秒，可留空" : "留空时按点位次数执行");
        stopTime.setSingleLine(true);
        taskModeLabel.setText(taskName + (taskMode == 1 ? " · 定时开始" : " · 手动运行"));
        updateSaveBar();
    }

    private void deleteTask(String name) {
        if (screenPlanLocked()) return;
        new AlertDialog.Builder(this).setTitle("删除任务？").setMessage(name)
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (dialog, which) -> {
                    if (screenPlanLocked()) return;
                    store.deleteTask(name);
                    if (name.equals(taskName)) {
                        taskName = "";
                        taskMode = -1;
                    }
                    if (TapService.connected != null) TapService.connected.refreshTaskOverlays();
                    refreshTaskPanel();
                }).show();
    }

    private void selectSavedTask(String name) {
        if (screenPlanLocked()) return;
        TapTask config = store.loadTask(name);
        openTaskEditor(new TaskDraft(name, config.timed,
                config.target.isEmpty() ? quickTime() : config.target,
                String.valueOf(config.advance), config.stop), store.loadPreset(name), name);
    }

    private void openTaskEditor(TaskDraft draft, List<TapSequence.Point> newPoints, String selected) {
        taskEditorRevision++;
        autoAdvance.setEnabled(true);
        advanceProbeStatus.setVisibility(View.GONE);
        taskMode = -1;
        lastBoundarySelection = 0;
        target.setText(draft.target);
        advance.setText(draft.advance);
        stopTime.setText(draft.stop);
        taskName = draft.name;
        taskMode = draft.timed ? 1 : 0;
        points = newPoints;
        store.openDraft(draft, newPoints, selected);
        if (TapService.connected != null) TapService.connected.refreshTaskOverlays();
        refreshPoints();
        refreshTaskPanel();
        openPointTools();
        ScrollView editorScroll = scroll;
        View editor = currentTaskCard;
        editorScroll.post(() -> {
            if (scroll == editorScroll) editorScroll.smoothScrollTo(0, editor.getTop());
        });
    }

    private TaskDraft draftFromFields() {
        return new TaskDraft(taskName, taskMode == 1, value(target), value(advance), value(stopTime));
    }

    private void updateSaveBar() {
        if (page != Page.SCREEN || taskMode < 0 || stopTime == null) return;
        boolean saved = store.hasPreset(taskName);
        boolean dirty = true;
        if (saved) {
            try {
                dirty = !store.matchesPreset(taskName, points, draftFromFields().settings(store.advance()));
            } catch (IllegalArgumentException invalidInput) {
                // An unfinished field remains unsaved.
            }
        }
        String state = !saved ? "新任务 · 未保存" : dirty ? "未保存的改动" : "已保存";
        if (!android.text.TextUtils.equals(saveState.getText(), state)) {
            saveState.setText(state);
            saveState.setTextColor(dirty ? 0xffa04a18 : 0xff176744);
        }
    }

    private void savePreset() {
        if (screenPlanLocked()) return;
        List<TapSequence.Point> current = store.load();
        if (current.isEmpty()) {
            toast("请先添加点击点");
            return;
        }
        TapTask task;
        try {
            task = draftFromFields().settings(store.advance());
            long first = task.timed ? task.plannedFirst(System.currentTimeMillis()) : 0;
            task.stopAt(first);
            if (task.timed) {
                target.setText(task.target);
                stopTime.setText(task.stop);
            }
        } catch (IllegalArgumentException error) {
            toast(error.getMessage());
            return;
        }
        store.savePreset(taskName, current, task);
        updateSaveBar();
        toast("已保存 · " + taskName);
    }

    private void addGrid(LinearLayout page) {
        grid = new TapGrid(this, hits, this::onGridTap);
        int viewport = getResources().getConfiguration().screenHeightDp;
        page.addView(grid, new LinearLayout.LayoutParams(-1, dp(Math.max(220, Math.min(440, viewport - 235)))));
        LinearLayout logCard = card(page);
        log = text("", 14, MUTED);
        logCard.addView(log);
        showLog();
    }

    private void onGridTap(int col, int row, long uptime) {
        long wall = System.currentTimeMillis() - (SystemClock.uptimeMillis() - uptime);
        grid.hit(col, row);
        hitCount++;
        if (events.size() == 10) events.removeLast();
        events.addFirst(hitCount + "  ·  " + TaskTime.format(wall, "HH:mm:ss.SSS"));
        showLog();
    }

    private TapService service() {
        if (TapService.connected == null) throw new IllegalStateException("请先开启「秒杀助手」无障碍服务");
        return TapService.connected;
    }

    private void updateStatus() {
        TapService service = TapService.connected;
        status.setText(service == null ? "无障碍服务未连接" : service.status());
        if (serviceHint != null) updateAccessibilityStatus(service != null);
        updateOverlayToggle();
    }

    private void updateAccessibilityStatus(boolean connected) {
        boolean enabling = !connected && !accessibilityEnabled && autoEnableAttempted
                && AdbAccessibility.progress().running;
        boolean warning = !connected && !accessibilityEnabled && !enabling;
        String state = enabling ? "无障碍 · 正在通过 ADB 启用" : accessibilityStatus(connected);
        if (android.text.TextUtils.equals(state, serviceHint.getText())) return;

        serviceHint.setText(state);
        serviceHint.setTextColor(warning ? 0xffa22521 : connected ? 0xff176744 : MUTED);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(12));
        background.setColor(warning ? 0xffffe8e5 : connected ? 0xffe7f4ec : 0xffe8eef7);
        if (warning) background.setStroke(dp(1), 0xffdf8e85);
        accessibilityBanner.setBackground(background);
        accessibilitySettings.setVisibility(connected ? View.GONE : View.VISIBLE);
        accessibilitySettings.setTextColor(warning ? WHITE : BLUE);
        accessibilitySettings.setBackgroundTintList(ColorStateList.valueOf(warning ? 0xffa22521 : 0xffe6edff));
    }

    private String accessibilityStatus(boolean connected) {
        if (connected) return "无障碍 · 已启用";
        return accessibilityEnabled ? "无障碍 · 正在连接" : "⚠ 无障碍未启用";
    }

    private void showLog() {
        if (log == null) return;
        StringBuilder lines = new StringBuilder("累计 ").append(hitCount).append(" 次");
        for (String event : events) lines.append('\n').append(event);
        log.setText(lines);
    }

    private void updatePreview() {
        try {
            long first = plannedFirst();
            preview.setText("计划首击  " + TaskTime.plannedClock(first, System.currentTimeMillis()));
        } catch (IllegalArgumentException e) {
            preview.setText("请填写有效时间和提前量");
        }
    }

    private long plannedFirst() {
        return TapSequence.firstPress(TaskTime.occurrence(value(target), System.currentTimeMillis()),
                number(advance));
    }

    private void setStopShortcut(int seconds) {
        try {
            stopTime.setText(TaskTime.stopShortcut(plannedFirst(), seconds));
        } catch (IllegalArgumentException invalidStart) {
            toast("请先填写有效的目标时间和提前量");
        }
    }

    private void adjustAdvance(int delta) {
        int old;
        try {
            old = number(advance);
        } catch (IllegalArgumentException e) {
            old = 0;
        }
        advance.setText(String.valueOf(Math.max(0L, Math.min(TapSequence.MAX_ADVANCE_MS, (long) old + delta))));
    }

    private void matchAdvance() {
        if (screenPlanLocked()) return;
        Button button = autoAdvance;
        long revision = taskEditorRevision;
        String original = value(advance);
        button.setEnabled(false);
        advanceProbeStatus.setText("正在测量网络延迟…");
        advanceProbeStatus.setVisibility(View.VISIBLE);
        new Thread(() -> {
            long delay = AdvanceProbe.measureMillis();
            ui.post(() -> {
                if (isDestroyed() || page != Page.SCREEN || button != autoAdvance
                        || revision != taskEditorRevision) return;
                button.setEnabled(true);
                if (taskMode != 1 || !value(advance).equals(original) || screenPlanLocked()) {
                    advanceProbeStatus.setVisibility(View.GONE);
                    return;
                }
                if (delay < 0 || delay > TapSequence.MAX_ADVANCE_MS) {
                    advanceProbeStatus.setText("延迟测量失败，已保留当前提前量");
                    return;
                }
                advance.setText(String.valueOf(delay));
                advanceProbeStatus.setText("网络延迟 " + delay + " ms · 已填入提前量");
                advanceProbeStatus.setVisibility(View.VISIBLE);
            });
        }, "advance-probe").start();
    }

    private void selectBoundary(int minutes) {
        long previous = lastBoundarySelection;
        if (previous != 0 && !value(target).equals(TaskTime.format(previous, "HH:mm:ss"))) previous = 0;
        try {
            lastBoundarySelection = TaskTime.advanceBoundary(System.currentTimeMillis(), previous, minutes);
            target.setText(TaskTime.format(lastBoundarySelection, "HH:mm:ss"));
        } catch (IllegalArgumentException invalidTime) {
            toast(invalidTime.getMessage());
        }
    }

    private String quickTime() {
        return TaskTime.format(TaskTime.nextBoundary(System.currentTimeMillis(), 1), "HH:mm:ss");
    }

    private void setupTimeInput(EditText field, boolean stopField) {
        field.setSingleLine(true);
        field.setImeOptions(EditorInfo.IME_ACTION_DONE);
        field.setOnFocusChangeListener((view, focused) -> {
            if (!focused) completeTime(field, stopField);
        });
        field.setOnEditorActionListener((view, action, event) -> {
            if (action == EditorInfo.IME_ACTION_DONE) completeTime(field, stopField);
            return false;
        });
    }

    private void completeTime(EditText field, boolean stopField) {
        if (stopField && taskMode != 1) return;
        String current = value(field);
        if (current.isEmpty()) return;
        try {
            String completed = TaskTime.normalizeTime(current);
            if (!completed.equals(current)) field.setText(completed);
        } catch (IllegalArgumentException unfinishedInput) {
            // Leave invalid or unfinished text available for correction.
        }
    }

    private void refreshPoints() {
        updateSaveBar();
        rows.removeAllViews();
        if (points.isEmpty()) {
            rows.addView(text("显示悬浮工具后，点侧栏 ＋ 添加第一个点", 14, MUTED));
            return;
        }
        for (int i = 0; i < points.size(); i++) {
            final int index = i;
            TapSequence.Point p = points.get(i);
            String pointLabel = "第 " + (i + 1) + " 个点击点";
            LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(-1, -2);
            summaryParams.topMargin = dp(i == 0 ? 8 : 12);
            rows.addView(pointSummary(i + 1, pointLabel, p), summaryParams);
            LinearLayout actions = new LinearLayout(this);
            Button edit = button("设置", false, v -> editPoint(index));
            edit.setContentDescription("设置" + pointLabel);
            addEqual(actions, edit);
            Button up = button("上移", false, v -> {
                if (screenPlanLocked()) return;
                Collections.swap(points, index - 1, index);
                savePoints();
            });
            up.setContentDescription("上移" + pointLabel);
            up.setEnabled(i > 0);
            addEqual(actions, up);
            Button remove = button("移除", false, v -> {
                if (screenPlanLocked()) return;
                points.remove(index);
                savePoints();
            });
            remove.setContentDescription("移除" + pointLabel);
            addEqual(actions, remove);
            rows.addView(actions);
        }
    }

    private LinearLayout pointSummary(int number, String pointLabel, TapSequence.Point point) {
        LinearLayout summary = new LinearLayout(this);
        summary.setGravity(Gravity.CENTER_VERTICAL);
        TextView badge = text(String.valueOf(number), 17, WHITE);
        badge.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        badge.setContentDescription(pointLabel);
        badge.setGravity(Gravity.CENTER);
        badge.setMinWidth(dp(34));
        badge.setMinHeight(dp(34));
        badge.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable background = new GradientDrawable();
        background.setColor(BLUE);
        background.setCornerRadius(dp(17));
        badge.setBackground(background);
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
        badgeParams.rightMargin = dp(12);
        summary.addView(badge, badgeParams);

        LinearLayout details = column();
        details.addView(text("坐标 " + point.x + ", " + point.y + " px", 15, INK));
        String count = point.count == 0 ? "持续点击" : "点击 " + point.count + " 次";
        details.addView(text(count + " · 间隔 " + point.interval + " ms", 13, MUTED));
        summary.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        return summary;
    }

    private void savePoints() {
        store.save(points);
        if (TapService.connected != null) TapService.connected.refreshMarkers();
        refreshPoints();
    }

    private boolean screenPlanLocked() {
        TapService service = TapService.connected;
        if (service == null || !service.isActive()) return false;
        toast("请先取消当前屏幕点击任务");
        return true;
    }

    private void editPoint(int index) {
        if (screenPlanLocked()) return;
        TapSequence.Point p = points.get(index);
        LinearLayout fields = column();
        fields.setPadding(dp(20), 0, dp(20), 0);
        fields.addView(text("点击次数（0–100，0 为持续点击）", 14, MUTED));
        EditText count = input(true, String.valueOf(p.count));
        fields.addView(count);
        LinearLayout intervalLabel = new LinearLayout(this);
        intervalLabel.addView(text("点击间隔（ms）", 14, MUTED), new LinearLayout.LayoutParams(0, -2, 1));
        intervalLabel.addView(text("1 秒 = 1000 ms", 13, MUTED));
        fields.addView(intervalLabel);
        EditText interval = input(true, String.valueOf(p.interval));
        fields.addView(interval);
        LinearLayout fast = new LinearLayout(this);
        addEqual(fast, button("1 秒 5 次", false, v -> interval.setText("200")));
        addEqual(fast, button("1 秒 10 次", false, v -> interval.setText("100")));
        fields.addView(fast);
        LinearLayout slow = new LinearLayout(this);
        addEqual(slow, button("10 秒 1 次", false, v -> interval.setText("10000")));
        addEqual(slow, button("30 秒 1 次", false, v -> interval.setText("30000")));
        fields.addView(slow);
        ScrollView editor = new ScrollView(this);
        editor.addView(fields);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("第 " + (index + 1) + " 个点击点")
                .setView(editor).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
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

    private TextView heading(LinearLayout parent, String title) {
        TextView view = text(title, 19, INK);
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        view.setPadding(0, 0, 0, dp(5));
        parent.addView(view);
        return view;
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

    private Button taskAction(String label, boolean primary, View.OnClickListener listener) {
        Button action = button(label, primary, listener);
        action.setMinWidth(dp(52));
        action.setMinimumWidth(dp(52));
        action.setPadding(dp(7), action.getPaddingTop(), dp(7), action.getPaddingBottom());
        return action;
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
