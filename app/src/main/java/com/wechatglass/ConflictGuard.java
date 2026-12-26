package com.wechatglass;

import android.content.Context;
import android.content.pm.PackageManager;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * Detects the original WeChat-LiquidGlass module and removes only its
 * {@code com.tencent.mm} scope, leaving every other target (QQ) untouched.
 *
 * <p>Disabling the whole module would break users who also run it on QQ, so the
 * guard never calls {@code module disable}. It reads the LSPosed module and
 * scope tables through the debug CLI, removes only the WeChat entry, and lets
 * the user restart WeChat.
 */
final class ConflictGuard {

    static final String ORIGINAL = "io.github.liuran001.mmliquidglass";
    private static final String WECHAT = "com.tencent.mm";
    private static final String QQ = "com.tencent.mobileqq";

    private static final String[] LSPCTL_PATHS = {
            "/data/adb/ksu/bin/lspctl",
            "/data/adb/ap/bin/lspctl",
            "/data/adb/modules/zygisk_lsposed/lspctl",
            "/data/adb/modules/riru_lsposed/lspctl",
            "/data/adb/modules/lsposed/lspctl",
            "/data/adb/lspd/lspctl",
            "/data/adb/bin/lspctl",
            "/data/adb/magisk/lspctl"
    };

    static final class Status {
        boolean installed;
        boolean root;
        boolean enabled0;
        boolean enabled10;
        boolean wechat0;
        boolean wechat10;
        boolean qq0;
        boolean qq10;
        String lspctl;
        String raw = "";

        boolean conflict() {
            return (enabled0 && wechat0) || (enabled10 && wechat10);
        }

        boolean wechatScope() {
            return wechat0 || wechat10;
        }
    }

    private ConflictGuard() {
    }

    static boolean installed(Context context) {
        try {
            context.getPackageManager().getPackageInfo(ORIGINAL, 0);
            return true;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static boolean hasRoot() {
        String id = su("id");
        return id != null && id.contains("uid=0");
    }

    static Status detect(Context context) {
        Status s = new Status();
        s.root = hasRoot();
        s.installed = installed(context);
        if (!s.installed) {
            return s;
        }
        if (!s.root) {
            android.util.Log.i("WeChatGlass", "conflict detect: no root from module app");
            return s;
        }
        s.lspctl = findLspctl();
        if (s.lspctl == null) {
            return s;
        }
        String modules = su(s.lspctl + " module list");
        s.raw = modules == null ? "" : modules;
        if (modules != null) {
            for (String line : modules.split("\n")) {
                String[] c = line.trim().split("\\s+");
                if (c.length < 3 || !ORIGINAL.equals(c[2])) {
                    continue;
                }
                int user = parseInt(c[1]);
                boolean on = "enabled".equals(c[0]);
                if (user == 0) {
                    s.enabled0 = on;
                } else if (user == 10) {
                    s.enabled10 = on;
                }
            }
        }
        readScope(s, 0);
        readScope(s, 10);
        android.util.Log.i("WeChatGlass", "conflict detect installed=" + s.installed
                + " lspctl=" + s.lspctl + " root=" + s.root
                + " enabled=" + s.enabled0 + "/" + s.enabled10
                + " wechat=" + s.wechat0 + "/" + s.wechat10
                + " qq=" + s.qq0 + "/" + s.qq10);
        return s;
    }

    private static void readScope(Status s, int user) {
        if (s.lspctl == null) {
            return;
        }
        String out = su(s.lspctl + " scope list " + ORIGINAL + " --user=" + user);
        if (out == null) {
            return;
        }
        for (String line : out.split("\n")) {
            String t = line.trim();
            if (t.endsWith("\t" + WECHAT) || t.endsWith(" " + WECHAT)) {
                if (user == 0) {
                    s.wechat0 = true;
                } else {
                    s.wechat10 = true;
                }
            }
            if (t.endsWith("\t" + QQ) || t.endsWith(" " + QQ)) {
                if (user == 0) {
                    s.qq0 = true;
                } else {
                    s.qq10 = true;
                }
            }
        }
    }

    /**
     * Remove only the WeChat scope from the original module. QQ and any other
     * target stay exactly as the user configured them.
     */
    static boolean disableWeChatScope(Context context) {
        String lspctl = findLspctl();
        if (lspctl == null) {
            return false;
        }
        boolean any = false;
        for (int user : new int[]{0, 10}) {
            String out = su(lspctl + " scope remove --user=" + user + " "
                    + ORIGINAL + " " + WECHAT);
            if (out != null && out.toLowerCase().contains("updated")) {
                any = true;
            }
        }
        return any;
    }

    private static int parseInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /**
     * Finds an lspctl that can actually run developer commands. Some setups
     * ship a LSPosed module lspctl that refuses non-ADB callers; KernelSU's
     * /data/adb/ksu/bin/lspctl is the working one there, so test candidates.
     */
    static String findLspctl() {
        StringBuilder script = new StringBuilder("for p in");
        for (String p : LSPCTL_PATHS) {
            script.append(' ').append(p);
        }
        script.append("; do if [ -x \"$p\" ]; then echo \"$p\"; fi; done");
        script.append("; P=$(command -v lspctl 2>/dev/null); "
                + "if [ -n \"$P\" ]; then echo \"$P\"; fi");
        script.append("; find /data/adb -maxdepth 4 -type f -name lspctl "
                + "2>/dev/null | head -5");
        String out = su(script.toString());
        if (out == null) {
            return null;
        }
        for (String line : out.split("\n")) {
            String path = line.trim();
            if (!path.startsWith("/")) {
                continue;
            }
            String modules = su(path + " module list");
            if (modules == null
                    || modules.contains("developer commands are only allowed")) {
                continue;
            }
            if (modules.contains("enabled") || modules.contains("disabled")) {
                return path;
            }
        }
        return null;
    }

    static String su(String command) {
        return su(command, 8000L);
    }

    static String su(String command, long timeoutMs) {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{"su", "-c", command});
            final StringBuilder out = new StringBuilder();
            final StringBuilder err = new StringBuilder();
            final int[] exit = new int[]{Integer.MIN_VALUE};
            final Process running = process;
            Thread outReader = new Thread(new Runnable() {
                @Override
                public void run() {
                    readStream(running.getInputStream(), out);
                }
            }, "wxglass-su-out");
            Thread errReader = new Thread(new Runnable() {
                @Override
                public void run() {
                    readStream(running.getErrorStream(), err);
                }
            }, "wxglass-su-err");
            Thread waiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        exit[0] = running.waitFor();
                    } catch (Throwable ignored) {
                    }
                }
            }, "wxglass-su-wait");
            outReader.setDaemon(true);
            errReader.setDaemon(true);
            waiter.setDaemon(true);
            // Drain stdout and stderr together; the old sequential read could
            // deadlock when lspctl filled the stderr pipe.
            outReader.start();
            errReader.start();
            waiter.start();
            waiter.join(timeoutMs);
            boolean finished = !waiter.isAlive();
            if (!finished) {
                running.destroy();
                android.util.Log.w("WeChatGlass",
                        "conflict su timeout [" + command + "]");
            }
            outReader.join(1000L);
            errReader.join(1000L);
            String result = out.toString();
            if (err.length() > 0) {
                result += err.toString();
            }
            android.util.Log.i("WeChatGlass", "conflict su [" + command
                    + "] exit=" + exit[0] + " => " + result);
            return result;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static void readStream(InputStream input, final StringBuilder target) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input))) {
            String line;
            while ((line = reader.readLine()) != null) {
                target.append(line).append('\n');
            }
        } catch (Throwable ignored) {
        }
    }
}
