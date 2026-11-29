package com.foxtang.miaosha;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

final class SharedTask {
    static final String SUFFIX = ".miaosha.json";
    private static final String FORMAT = "com.foxtang.miaosha.task";
    private static final int VERSION = 1;
    private static final int MAX_BYTES = 16 * 1024;

    final String name;
    final TapTask task;
    final List<TapSequence.Point> points;

    SharedTask(String name, TapTask task, List<TapSequence.Point> points) {
        this.name = name;
        this.task = task;
        this.points = points;
    }

    byte[] encode() throws IOException {
        if (points.isEmpty()) throw new IOException("该任务没有可分享的点击点");
        try {
            JSONObject file = new JSONObject();
            file.put("format", FORMAT).put("version", VERSION).put("name", name)
                    .put("timed", task.timed).put("target", task.target).put("advance", task.advance)
                    .put("stop", task.stop).put("points", PointStore.encodePoints(points));
            return file.toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException invalid) {
            throw new IOException("无法生成分享文件", invalid);
        }
    }

    static SharedTask read(InputStream stream) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[1024];
        for (int count; (count = stream.read(buffer)) != -1; ) {
            if (bytes.size() + count > MAX_BYTES) throw new IOException("配置文件太大，无法导入");
            bytes.write(buffer, 0, count);
        }
        try {
            JSONTokener reader = new JSONTokener(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            Object root = reader.nextValue();
            if (!(root instanceof JSONObject) || reader.nextClean() != 0) throw invalidFormat();
            JSONObject file = (JSONObject) root;
            if (!FORMAT.equals(file.opt("format"))) throw invalidFormat();
            if (!Integer.valueOf(VERSION).equals(file.opt("version"))) {
                throw new IOException("此配置文件版本不受支持");
            }
            String name = string(file, "name").trim();
            if (name.isEmpty() || name.length() > TaskDraft.MAX_NAME_LENGTH) {
                throw new IOException("配置中的任务名称无效");
            }
            Object timed = file.get("timed");
            Object advance = file.get("advance");
            if (!(timed instanceof Boolean) || !(advance instanceof Integer)) throw invalidFormat();
            TapTask task = new TaskDraft(name, (Boolean) timed, string(file, "target"),
                    advance.toString(), string(file, "stop").trim()).settings((Integer) advance);
            task.stopAt(task.timed ? task.plannedFirst(System.currentTimeMillis()) : 0);

            JSONArray rows = file.getJSONArray("points");
            if (rows.length() == 0 || rows.length() > TapSequence.MAX_POINTS) {
                throw new IOException("配置中应包含 1–" + TapSequence.MAX_POINTS + " 个点击点");
            }
            List<TapSequence.Point> points = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                if (row.length() != 6) throw invalidFormat();
                for (int j = 0; j < row.length(); j++) {
                    if (!(row.get(j) instanceof Integer)) throw invalidFormat();
                }
                points.add(PointStore.decodePoint(row));
            }
            return new SharedTask(name, task, points);
        } catch (JSONException | StackOverflowError malformed) {
            throw invalidFormat();
        }
    }

    static String availableName(String name, Predicate<String> exists) {
        String candidate = name;
        for (int copy = 2; exists.test(candidate); copy++) {
            String suffix = " (" + copy + ")";
            int end = Math.min(name.length(), TaskDraft.MAX_NAME_LENGTH - suffix.length());
            if (end < name.length() && Character.isLowSurrogate(name.charAt(end))) end--;
            candidate = name.substring(0, end) + suffix;
        }
        return candidate;
    }

    private static String string(JSONObject file, String field) throws JSONException, IOException {
        Object value = file.get(field);
        if (!(value instanceof String)) throw invalidFormat();
        return (String) value;
    }

    private static IOException invalidFormat() {
        return new IOException("请选择有效的秒杀助手配置文件");
    }
}
