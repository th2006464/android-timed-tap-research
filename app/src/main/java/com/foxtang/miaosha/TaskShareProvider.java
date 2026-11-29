package com.foxtang.miaosha;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/** Serves only snapshots created for Android Sharesheet. */
public final class TaskShareProvider extends ContentProvider {
    static final String MIME_TYPE = "application/octet-stream";
    private static final String CACHE_DIR = "task-shares";
    private static final Pattern ID = Pattern.compile("[0-9a-f-]{36}" + Pattern.quote(SharedTask.SUFFIX));

    static Uri createShare(Context context, SharedTask task) throws IOException {
        byte[] data = task.encode();
        File directory = new File(context.getCacheDir(), CACHE_DIR);
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建分享文件");
        String id = UUID.randomUUID() + SharedTask.SUFFIX;
        File file = new File(directory, id);
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(data);
        } catch (IOException failedWrite) {
            file.delete();
            throw new IOException("无法写入分享文件", failedWrite);
        }
        return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".taskshare")
                .appendPath(id).appendQueryParameter("name", displayName(task.name)).build();
    }

    private static String displayName(String name) {
        return name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_") + SharedTask.SUFFIX;
    }

    @Override public boolean onCreate() { return true; }

    @Override public String getType(Uri uri) { return MIME_TYPE; }

    @Override public Cursor query(Uri uri, String[] projection, String selection,
                                  String[] selectionArgs, String sortOrder) {
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor result = new MatrixCursor(columns, 1);
        File file;
        try {
            file = fileFor(uri);
        } catch (FileNotFoundException missing) {
            return result;
        }
        Object[] values = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                String name = uri.getQueryParameter("name");
                values[i] = name == null ? file.getName() : name;
            } else if (OpenableColumns.SIZE.equals(columns[i])) {
                values[i] = file.length();
            }
        }
        result.addRow(values);
        return result;
    }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("Task snapshots are read-only");
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    private File fileFor(Uri uri) throws FileNotFoundException {
        String id = uri.getLastPathSegment();
        if (uri.getPathSegments().size() != 1 || id == null || !ID.matcher(id).matches()) {
            throw new FileNotFoundException("Invalid task snapshot URI");
        }
        File file = new File(new File(getContext().getCacheDir(), CACHE_DIR), id);
        if (!file.isFile()) throw new FileNotFoundException("Task snapshot expired");
        return file;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues values, String where, String[] args) { throw new UnsupportedOperationException(); }
}
