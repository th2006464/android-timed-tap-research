package com.foxtang.miaosha;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import java.util.ArrayList;
import java.util.List;

final class PointStore {
    static final int DEFAULT_INTERVAL = 100;
    private final SharedPreferences prefs;

    PointStore(Context context) {
        prefs = context.getSharedPreferences("presets", Context.MODE_PRIVATE);
    }

    List<TapSequence.Point> load(boolean simulation) {
        List<TapSequence.Point> points = new ArrayList<>();
        try {
            JSONArray rows = new JSONArray(prefs.getString(key(simulation), "[]"));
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
        JSONArray rows = new JSONArray();
        for (TapSequence.Point p : points) {
            rows.put(new JSONArray().put(p.x).put(p.y).put(p.width).put(p.height)
                    .put(p.interval).put(p.count));
        }
        prefs.edit().putString(key(simulation), rows.toString()).apply();
    }

    int advance() {
        return prefs.getInt("advance", 100);
    }

    void saveAdvance(int advance) {
        prefs.edit().putInt("advance", advance).apply();
    }

    private String key(boolean simulation) {
        return simulation ? "grid" : "screen";
    }
}
