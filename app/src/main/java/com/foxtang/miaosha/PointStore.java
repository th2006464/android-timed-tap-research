package com.foxtang.miaosha;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class PointStore {
    static final int DEFAULT_INTERVAL = 100;
    static final String SCREEN_POINTS = "screen";
    private static final String PRESET_PREFIX = "screenPreset:";
    private static final String STOP_PREFIX = "presetStop:";
    private static final String TASK_PREFIX = "taskSettings:";
    private static final String DRAFT = "taskDraft";
    private static final String SELECTED = "selectedTask";
    private final SharedPreferences prefs;

    PointStore(Context context) {
        prefs = context.getSharedPreferences("presets", Context.MODE_PRIVATE);
    }

    List<TapSequence.Point> load() {
        return loadPoints(SCREEN_POINTS);
    }

    private List<TapSequence.Point> loadPoints(String key) {
        List<TapSequence.Point> points = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < rows.length() && i < TapSequence.MAX_POINTS; i++) {
                points.add(decodePoint(rows.getJSONArray(i)));
            }
        } catch (JSONException | IllegalArgumentException badPreset) {
            points.clear();
        }
        return points;
    }

    void save(List<TapSequence.Point> points) {
        prefs.edit().putString(SCREEN_POINTS, encodePoints(points).toString()).apply();
    }

    static TapSequence.Point decodePoint(JSONArray p) throws JSONException {
        return new TapSequence.Point(p.getInt(0), p.getInt(1), p.getInt(2), p.getInt(3),
                p.getInt(4), p.getInt(5));
    }

    static JSONArray encodePoints(List<TapSequence.Point> points) {
        JSONArray rows = new JSONArray();
        for (TapSequence.Point p : points) {
            rows.put(new JSONArray().put(p.x).put(p.y).put(p.width).put(p.height)
                    .put(p.interval).put(p.count));
        }
        return rows;
    }

    List<String> presetNames() {
        List<String> names = new ArrayList<>();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(PRESET_PREFIX)) names.add(key.substring(PRESET_PREFIX.length()));
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    boolean hasPreset(String name) {
        return prefs.contains(PRESET_PREFIX + name);
    }

    TaskDraft loadDraft() {
        String data = prefs.getString(DRAFT, null);
        if (data == null) return null;
        try {
            JSONArray fields = new JSONArray(data);
            return new TaskDraft(fields.getString(0), fields.getBoolean(1), fields.getString(2),
                    fields.getString(3), fields.getString(4));
        } catch (JSONException invalidDraft) {
            return null;
        }
    }

    void saveDraft(TaskDraft draft) {
        prefs.edit().putString(DRAFT, encodeDraft(draft)).apply();
    }

    void openDraft(TaskDraft draft, List<TapSequence.Point> points, String selected) {
        prefs.edit().putString(DRAFT, encodeDraft(draft))
                .putString(SCREEN_POINTS, encodePoints(points).toString()).putString(SELECTED, selected).apply();
    }

    private String encodeDraft(TaskDraft draft) {
        return new JSONArray().put(draft.name).put(draft.timed).put(draft.target)
                .put(draft.advance).put(draft.stop).toString();
    }

    void savePreset(String name, List<TapSequence.Point> points, TapTask task) {
        SharedPreferences.Editor edit = writePreset(name, points, task).putString(SELECTED, name);
        if (task.timed) edit.putInt("advance", task.advance);
        edit.apply();
    }

    String importPreset(SharedTask shared) {
        TaskDraft draft = loadDraft();
        String name = SharedTask.availableName(shared.name,
                candidate -> hasPreset(candidate) || (draft != null && draft.name.equals(candidate)));
        writePreset(name, shared.points, shared.task).apply();
        return name;
    }

    private SharedPreferences.Editor writePreset(String name, List<TapSequence.Point> points, TapTask task) {
        JSONArray settings = new JSONArray().put(task.timed).put(task.target)
                .put(task.advance);
        return prefs.edit()
                .putString(PRESET_PREFIX + name, encodePoints(points).toString())
                .putString(STOP_PREFIX + name, task.stop)
                .putString(TASK_PREFIX + name, settings.toString());
    }

    TapTask loadTask(String name) {
        String stop = prefs.getString(STOP_PREFIX + name, "");
        try {
            JSONArray config = new JSONArray(prefs.getString(TASK_PREFIX + name, "[]"));
            boolean timed = config.getBoolean(0);
            String target = config.getString(1);
            return new TapTask(timed, timed ? TaskTime.fromStoredTime(target) : target,
                    config.getInt(2), timed ? TaskTime.fromStoredTime(stop)
                            : stop.matches("[0-9]+") ? stop : "");
        } catch (JSONException ignored) {
            return new TapTask(false, "", advance(), "");
        }
    }

    void deleteTask(String name) {
        SharedPreferences.Editor edit = prefs.edit().remove(PRESET_PREFIX + name)
                .remove(STOP_PREFIX + name).remove(TASK_PREFIX + name);
        boolean selected = name.equals(selectedTask());
        if (selected) edit.remove(SELECTED);
        TaskDraft draft = loadDraft();
        if (draft == null ? selected : name.equals(draft.name)) edit.remove(DRAFT).remove(SCREEN_POINTS);
        edit.apply();
    }

    String selectedTask() {
        return prefs.getString(SELECTED, "");
    }

    boolean hasCurrentTask() {
        return loadDraft() != null || !selectedTask().isEmpty();
    }

    List<TapSequence.Point> loadPreset(String name) {
        return loadPoints(PRESET_PREFIX + name);
    }

    boolean matchesPreset(String name, List<TapSequence.Point> points, TapTask task) {
        if (!encodePoints(points).toString().equals(prefs.getString(PRESET_PREFIX + name, null))) return false;
        TapTask saved = loadTask(name);
        return saved.timed == task.timed && saved.stop.equals(task.stop)
                && (!task.timed || (saved.advance == task.advance && saved.target.equals(task.target)));
    }

    static boolean savedTasksChanged(String key) {
        return key != null && (key.equals(SELECTED) || key.startsWith(PRESET_PREFIX)
                || key.startsWith(STOP_PREFIX) || key.startsWith(TASK_PREFIX));
    }

    void watchChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    void unwatchChanges(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    int advance() {
        return prefs.getInt("advance", 100);
    }
}
