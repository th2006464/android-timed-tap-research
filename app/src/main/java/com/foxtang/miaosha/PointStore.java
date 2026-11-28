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
    private final SharedPreferences prefs;

    PointStore(Context context) {
        prefs = context.getSharedPreferences("presets", Context.MODE_PRIVATE);
    }

    List<TapSequence.Point> load(boolean simulation) {
        return loadPoints(key(simulation));
    }

    private List<TapSequence.Point> loadPoints(String key) {
        List<TapSequence.Point> points = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < rows.length() && i < TapSequence.MAX_POINTS; i++) {
                JSONArray p = rows.getJSONArray(i);
                points.add(new TapSequence.Point(p.getInt(0), p.getInt(1), p.getInt(2),
                        p.getInt(3), p.getInt(4), p.getInt(5)));
            }
        } catch (JSONException | IllegalArgumentException badPreset) {
            points.clear();
        }
        return points;
    }

    void save(boolean simulation, List<TapSequence.Point> points) {
        savePoints(key(simulation), points);
    }

    private void savePoints(String key, List<TapSequence.Point> points) {
        JSONArray rows = new JSONArray();
        for (TapSequence.Point p : points) {
            rows.put(new JSONArray().put(p.x).put(p.y).put(p.width).put(p.height)
                    .put(p.interval).put(p.count));
        }
        prefs.edit().putString(key, rows.toString()).apply();
    }

    List<String> presetNames() {
        List<String> names = new ArrayList<>();
        for (String key : prefs.getAll().keySet()) {
            if (key.startsWith(PRESET_PREFIX)) names.add(key.substring(PRESET_PREFIX.length()));
        }
        Collections.sort(names, String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    void savePreset(String name, List<TapSequence.Point> points) {
        savePoints(PRESET_PREFIX + name, points);
    }

    List<TapSequence.Point> loadPreset(String name) {
        return loadPoints(PRESET_PREFIX + name);
    }

    void watchScreenPoints(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.registerOnSharedPreferenceChangeListener(listener);
    }

    void unwatchScreenPoints(SharedPreferences.OnSharedPreferenceChangeListener listener) {
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
    }

    int advance() {
        return prefs.getInt("advance", 100);
    }

    void saveAdvance(int advance) {
        prefs.edit().putInt("advance", advance).apply();
    }

    private String key(boolean simulation) {
        return simulation ? "grid" : SCREEN_POINTS;
    }
}
