package com.wechatglass;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.TreeSet;

/**
 * App usage prerequisite: root plus an enabled LSPosed module whose scope
 * includes WeChat.
 *
 * <p>Scope is read from LSPosed's own configuration, not inferred only from a
 * STATE reply from the WeChat process. That reply is still positive evidence,
 * but when WeChat is not running a scope that is already checked must not be
 * reported as missing.
 */
final class PrerequisiteGuard {

    private static final String MODULE = "io.github.yingxingyswx_design.wechatglass";
    private static final String WECHAT = "com.tencent.mm";
    private static final String LSPOSED_DB =
            "/data/adb/lspd/config/modules_config.db";

    static final class Status {
        boolean root;
        boolean injected;
        /** True when LSPosed has this module enabled for at least one user. */
        boolean scope;
        /** True when a scope source answered with a conclusive result. */
        boolean scopeChecked;
        /** True when the module itself is enabled in LSPosed. */
        boolean scopeEnabled;
        String scopeUsers = "";
        String scopeSource = "";
        String lspctl = "";

        boolean ok() {
            return root && scope;
        }
    }

    private static final class ScopeProbe {
        boolean checked;
        boolean enabled;
        boolean scope;
        String users = "";
        String source = "";
        String lspctl = "";
    }

    private PrerequisiteGuard() {
    }

    static Status check(Context context, boolean injected) {
        Status status = new Status();
        status.injected = injected;
        status.root = ConflictGuard.hasRoot();
        if (status.root) {
            ScopeProbe probe = probeScope(context);
            status.scopeChecked = probe.checked;
            status.scopeEnabled = probe.enabled;
            status.scope = probe.scope;
            status.scopeUsers = probe.users;
            status.scopeSource = probe.source;
            status.lspctl = probe.lspctl;
        }
        if (status.injected) {
            // WeChat answering STATE proves the module is injected for this
            // user even if neither scope source was readable.
            status.scope = true;
        }
        android.util.Log.i("WeChatGlassPrereq",
                "root=" + status.root
                        + " currentUser=" + (android.os.Process.myUid() / 100000)
                        + " source=" + status.scopeSource
                        + " scopeChecked=" + status.scopeChecked
                        + " scopeEnabled=" + status.scopeEnabled
                        + " scope=" + status.scope
                        + " users=" + status.scopeUsers
                        + " lspctl=" + status.lspctl
                        + " injected=" + status.injected);
        return status;
    }

    private static ScopeProbe probeScope(Context context) {
        ScopeProbe db = probeDatabase(context);
        if (db.checked && db.scope) {
            return db;
        }
        ScopeProbe cli = probeLspctl();
        if (cli.checked && cli.scope) {
            return cli;
        }
        if (db.checked && db.enabled) {
            return db;
        }
        if (cli.checked && cli.enabled) {
            return cli;
        }
        return db.checked ? db : cli;
    }

    /**
     * Reads LSPosed's SQLite configuration directly. Root is already required,
     * so this works even when lspctl refuses non-ADB callers.
     */
    private static ScopeProbe probeDatabase(Context context) {
        ScopeProbe probe = new ScopeProbe();
        probe.source = "database";
        if (context == null) {
            return probe;
        }
        File dir = new File(context.getCacheDir(), "lspd_scope");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return probe;
        }
        File dbFile = new File(dir, "modules_config.db");
        File walFile = new File(dir, "modules_config.db-wal");
        File shmFile = new File(dir, "modules_config.db-shm");
        File journalFile = new File(dir, "modules_config.db-journal");
        deleteQuietly(dbFile);
        deleteQuietly(walFile);
        deleteQuietly(shmFile);
        deleteQuietly(journalFile);
        if (!copyRootFile(LSPOSED_DB, dbFile)) {
            return probe;
        }
        copyRootFile(LSPOSED_DB + "-wal", walFile);

        SQLiteDatabase db = null;
        Cursor modules = null;
        Cursor scopes = null;
        try {
            db = SQLiteDatabase.openDatabase(dbFile.getAbsolutePath(), null,
                    SQLiteDatabase.OPEN_READWRITE);
            probe.checked = true;
            modules = db.rawQuery(
                    "SELECT enabled FROM modules WHERE module_pkg_name=?",
                    new String[]{MODULE});
            if (modules.moveToFirst()) {
                probe.enabled = modules.getInt(0) == 1;
            }
            if (probe.enabled) {
                scopes = db.rawQuery(
                        "SELECT s.user_id FROM scope s "
                                + "INNER JOIN modules m ON s.mid=m.mid "
                                + "WHERE m.module_pkg_name=? AND m.enabled=1 "
                                + "AND s.app_pkg_name=?",
                        new String[]{MODULE, WECHAT});
                TreeSet<Integer> users = new TreeSet<>();
                while (scopes.moveToNext()) {
                    users.add(scopes.getInt(0));
                }
                if (!users.isEmpty()) {
                    probe.scope = true;
                    StringBuilder sb = new StringBuilder();
                    for (Integer user : users) {
                        if (sb.length() > 0) {
                            sb.append(' ');
                        }
                        sb.append(user);
                    }
                    probe.users = sb.toString();
                }
            }
            return probe;
        } catch (Throwable ignored) {
            probe.checked = false;
            probe.enabled = false;
            probe.scope = false;
            probe.users = "";
            return probe;
        } finally {
            closeQuietly(modules);
            closeQuietly(scopes);
            closeQuietly(db);
            deleteQuietly(dbFile);
            deleteQuietly(walFile);
            deleteQuietly(shmFile);
            deleteQuietly(journalFile);
        }
    }

    private static ScopeProbe probeLspctl() {
        ScopeProbe probe = new ScopeProbe();
        probe.source = "lspctl";
        String lspctl = ConflictGuard.findLspctl();
        probe.lspctl = lspctl == null ? "" : lspctl;
        if (lspctl == null) {
            return probe;
        }
        String modules = ConflictGuard.su(lspctl + " module list");
        if (modules == null || modules.contains("developer commands are only allowed")
                || modules.trim().isEmpty()) {
            return probe;
        }
        probe.checked = true;
        TreeSet<Integer> users = new TreeSet<>();
        for (String line : modules.split("\n")) {
            String[] columns = line.trim().split("\\s+");
            if (columns.length < 3 || !"enabled".equals(columns[0])
                    || !MODULE.equals(columns[2])) {
                continue;
            }
            int user = parseInt(columns[1]);
            if (user >= 0) {
                users.add(user);
            }
        }
        probe.enabled = !users.isEmpty();
        if (!probe.enabled) {
            return probe;
        }
        StringBuilder matched = new StringBuilder();
        for (int user : users) {
            String out = ConflictGuard.su(
                    lspctl + " scope list " + MODULE + " --user=" + user);
            if (out == null) {
                continue;
            }
            for (String line : out.split("\n")) {
                String t = line.trim();
                if (t.endsWith("\t" + WECHAT) || t.endsWith(" " + WECHAT)) {
                    probe.scope = true;
                    if (matched.length() > 0) {
                        matched.append(' ');
                    }
                    matched.append(user);
                    break;
                }
            }
        }
        probe.users = matched.toString();
        return probe;
    }

    private static boolean copyRootFile(String source, File destination) {
        Process process = null;
        InputStream in = null;
        OutputStream out = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{
                    "su", "-c", "cat '" + source + "' 2>/dev/null"});
            in = process.getInputStream();
            out = new FileOutputStream(destination);
            byte[] buffer = new byte[8192];
            int read;
            long total = 0;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
                total += read;
            }
            out.flush();
            InputStream err = process.getErrorStream();
            byte[] errBuffer = new byte[1024];
            while (err.read(errBuffer) > 0) {
                // Drain su's stderr so the process cannot block.
            }
            int code = process.waitFor();
            if (code != 0 || total <= 0) {
                deleteQuietly(destination);
                return false;
            }
            return true;
        } catch (Throwable ignored) {
            deleteQuietly(destination);
            return false;
        } finally {
            closeQuietly(in);
            closeQuietly(out);
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static void closeQuietly(Cursor cursor) {
        if (cursor != null) {
            try {
                cursor.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(SQLiteDatabase db) {
        if (db != null) {
            try {
                db.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void closeQuietly(OutputStream stream) {
        if (stream != null) {
            try {
                stream.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void deleteQuietly(File file) {
        if (file != null) {
            try {
                file.delete();
            } catch (Throwable ignored) {
            }
        }
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static String summary(Status status) {
        if (!status.root) {
            return "未授予 Root 权限";
        }
        if (status.scope) {
            return "已勾选微信作用域";
        }
        if (!status.scopeChecked) {
            return "无法读取作用域";
        }
        if (!status.scopeEnabled) {
            return "模块未启用";
        }
        return "未勾选微信作用域";
    }

    static String blockingMessage(Status status) {
        if (!status.root) {
            return "本模块 App 必须获得 Root 权限才能使用。\n"
                    + "请在 Root 管理器中给「微信NewUI」授予 Root 权限，然后点击“重试”。";
        }
        if (!status.scopeChecked) {
            return "无法读取 LSPosed 的模块作用域。\n"
                    + "请确认 LSPosed 已正常安装并启用，然后在 LSPosed 中启用本模块并勾选微信作用域；"
                    + "如果已经勾选，请打开微信后再点击“重试”。";
        }
        if (!status.scopeEnabled) {
            return "LSPosed 中未启用「微信NewUI」。\n"
                    + "请在 LSPosed 模块列表中启用本模块，并给本模块勾选微信作用域，然后点击“重试”。";
        }
        return "未检测到「微信NewUI」已勾选微信作用域。\n"
                + "请在 LSPosed 中为本模块勾选微信，然后点击“重试”。";
    }
}
