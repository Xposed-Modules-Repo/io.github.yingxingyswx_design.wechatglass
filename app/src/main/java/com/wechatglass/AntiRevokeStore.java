package com.wechatglass;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/**
 * Read-only access to WeChat is done through the native MsgInfoStorage API in
 * AntiRevokeHook. This class owns the separate module-owned table that keeps a
 * persistent snapshot of messages that were recalled. We never write to
 * WeChat's own message table.
 */
final class AntiRevokeStore {

    private static final String DB_NAME = "wechatglass_antirevoke.db";
    private static final String TABLE = "recalled_messages";
    private static final String SEPARATOR = "\u001F";

    private static SQLiteDatabase db;
    private static Context appContext;
    private static final Set<String> RECALLED = new HashSet<>();
    private static boolean loaded;

    private AntiRevokeStore() {
    }

    static synchronized void setContext(Context context) {
        if (context == null) {
            return;
        }
        Context application = context.getApplicationContext();
        if (application != null) {
            appContext = application;
        }
    }

    static synchronized Context context() {
        if (appContext != null) {
            return appContext;
        }
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThread.getMethod("currentApplication");
            Object application = currentApplication.invoke(null);
            if (application instanceof Context) {
                Context context = (Context) application;
                appContext = context.getApplicationContext() != null
                        ? context.getApplicationContext() : context;
                return appContext;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static synchronized SQLiteDatabase database() {
        if (db != null && db.isOpen()) {
            return db;
        }
        Context context = context();
        if (context == null) {
            return null;
        }
        try {
            File file = new File(context.getFilesDir(), DB_NAME);
            db = SQLiteDatabase.openOrCreateDatabase(file, null);
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " ("
                    + "talker TEXT NOT NULL,"
                    + "msg_svr_id INTEGER NOT NULL,"
                    + "msg_id INTEGER,"
                    + "type INTEGER,"
                    + "content TEXT,"
                    + "create_time INTEGER,"
                    + "is_send INTEGER,"
                    + "saved_at INTEGER,"
                    + "PRIMARY KEY (talker, msg_svr_id))");
            return db;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlassAntiRevoke",
                    "failed to open module table", throwable);
            db = null;
            return null;
        }
    }

    private static synchronized void ensureLoaded() {
        if (loaded) {
            return;
        }
        SQLiteDatabase database = database();
        if (database == null) {
            return;
        }
        RECALLED.clear();
        try (Cursor cursor = database.rawQuery(
                "SELECT talker, msg_svr_id FROM " + TABLE, null)) {
            while (cursor.moveToNext()) {
                RECALLED.add(key(cursor.getString(0), cursor.getLong(1)));
            }
            loaded = true;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlassAntiRevoke",
                    "failed to load recalled keys", throwable);
        }
    }

    static synchronized boolean isRecalled(Context context, String talker, long svrId) {
        setContext(context);
        ensureLoaded();
        return RECALLED.contains(key(talker, svrId));
    }

    static synchronized boolean isRecalledKey(Context context, String key) {
        setContext(context);
        ensureLoaded();
        return key != null && RECALLED.contains(key);
    }

    static synchronized boolean remember(Context context, String talker, long svrId,
                                         long msgId, int type, String content,
                                         long createTime, boolean isSend) {
        setContext(context);
        SQLiteDatabase database = database();
        if (database == null || talker == null || talker.isEmpty() || svrId == 0L) {
            return false;
        }
        try {
            ContentValues values = new ContentValues();
            values.put("talker", talker);
            values.put("msg_svr_id", svrId);
            values.put("msg_id", msgId);
            values.put("type", type);
            values.put("content", content == null ? "" : content);
            values.put("create_time", createTime);
            values.put("is_send", isSend ? 1 : 0);
            values.put("saved_at", System.currentTimeMillis());
            database.insertWithOnConflict(TABLE, null, values,
                    SQLiteDatabase.CONFLICT_REPLACE);
            ensureLoaded();
            RECALLED.add(key(talker, svrId));
            return true;
        } catch (Throwable throwable) {
            android.util.Log.e("WeChatGlassAntiRevoke",
                    "failed to save recalled message", throwable);
            return false;
        }
    }

    static String key(String talker, long svrId) {
        return (talker == null ? "" : talker) + SEPARATOR + svrId;
    }
}
