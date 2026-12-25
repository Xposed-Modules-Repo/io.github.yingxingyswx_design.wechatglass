package com.wechatglass;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/**
 * Entry points for sending an existing debug log to QQ, Telegram or email.
 * Logs are copied into the app cache first so FileProvider can hand out a
 * temporary content URI without exposing a raw /sdcard path.
 */
final class FeedbackShare {

    private interface Callback {
        void onSelected(int index);
    }

    static final int REQUEST_PICK_LOG = 0x51A7;
    private static final String MIME = "application/octet-stream";
    private static final String EMAIL = "paw.pixel195@gmail.com";
    private static final String QQ_GROUP = "2154041285";
    private static final String TELEGRAM_GROUP = "https://t.me/+FFsi7Ust7Oc4MWQx";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static boolean pendingWechat;

    private FeedbackShare() {
    }

    // ---------------------------------------------------------------------
    // Menus
    // ---------------------------------------------------------------------

    static void showSourceMenu(final Activity activity, final boolean wechat) {
        showOptionMenu(activity,
                wechat ? "发送微信日志" : "发送模块日志",
                "请选择日志来源",
                new String[]{"最新日志", "选择日志"},
                new Callback() {
                    @Override
                    public void onSelected(int index) {
                        if (index == 0) {
                            sendLatest(activity, wechat);
                        } else {
                            pickLog(activity, wechat);
                        }
                    }
                });
    }

    private static void showTargetMenu(final Activity activity, final File file,
                                       final boolean wechat) {
        showOptionMenu(activity, "发送日志", file.getName(),
                new String[]{"发送到QQ群", "发送到Telegram群", "发送到邮箱"},
                new Callback() {
                    @Override
                    public void onSelected(int index) {
                        if (index == 0) {
                            sendToQq(activity, file, wechat);
                        } else if (index == 1) {
                            sendToTelegram(activity, file, wechat);
                        } else {
                            sendToEmail(activity, file, wechat);
                        }
                    }
                });
    }

    private static void showOptionMenu(Activity activity, String title, String subtitle,
                                       String[] options, final Callback callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (Miuix.enabled(activity)) {
            MiuixDialogs.showOptionList(activity, title, subtitle, options,
                    new OnOptionSelected() {
                        @Override
                        public void onSelected(int index) {
                            callback.onSelected(index);
                        }
                    }, true);
            return;
        }
        com.wechatglass.m3.M3ColorScheme scheme =
                com.wechatglass.m3.M3Theme.colors(activity);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView subtitleView = new TextView(activity);
            com.wechatglass.m3.M3Type.apply(subtitleView,
                    com.wechatglass.m3.M3Type.BODY_SMALL);
            subtitleView.setText(subtitle);
            subtitleView.setTextColor(scheme.onSurfaceVariant);
            subtitleView.setPadding(dp(activity, 12), 0, dp(activity, 12), dp(activity, 8));
            content.addView(subtitleView, new LinearLayout.LayoutParams(-1, -2));
        }
        final android.app.Dialog[] holder = new android.app.Dialog[1];
        for (int i = 0; i < options.length; i++) {
            final int index = i;
            TextView row = new TextView(activity);
            com.wechatglass.m3.M3Type.apply(row, com.wechatglass.m3.M3Type.BODY_LARGE);
            row.setText(options[i]);
            row.setTextColor(scheme.onSurface);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(activity, 12), dp(activity, 12),
                    dp(activity, 12), dp(activity, 12));
            row.setClickable(true);
            row.setFocusable(true);
            row.setBackground(com.wechatglass.m3.M3Drawable.ripple(activity,
                    scheme.primary,
                    com.wechatglass.m3.M3Drawable.fill(activity, Color.TRANSPARENT,
                            com.wechatglass.m3.M3Shape.MEDIUM),
                    com.wechatglass.m3.M3Shape.MEDIUM));
            row.setOnClickListener(v -> {
                if (holder[0] != null) {
                    holder[0].dismiss();
                }
                callback.onSelected(index);
            });
            content.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        android.app.Dialog dialog = com.wechatglass.m3.M3EDialog.show(
                activity, title, content, null, null, null, null,
                "取消", null, false, true);
        holder[0] = dialog;
    }

    // ---------------------------------------------------------------------
    // Log file sources
    // ---------------------------------------------------------------------

    private static void pickLog(Activity activity, boolean wechat) {
        pendingWechat = wechat;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Uri downloads = DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "primary:Download");
                intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, downloads);
            } catch (Throwable ignored) {
            }
        }
        try {
            activity.startActivityForResult(intent, REQUEST_PICK_LOG);
        } catch (Throwable throwable) {
            toast(activity, "无法打开文件选择器：" + throwable);
        }
    }

    static void onActivityResult(Activity activity, int requestCode, int resultCode,
                                 Intent data) {
        if (requestCode != REQUEST_PICK_LOG || resultCode != Activity.RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        final boolean wechat = pendingWechat;
        toast(activity, "正在准备日志…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File file = copyUriToCache(activity, uri);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (file == null) {
                            toast(activity, "无法读取所选文件");
                        } else {
                            showTargetMenu(activity, file, wechat);
                        }
                    }
                });
            }
        }, "wxglass-share-read").start();
    }

    private static void sendLatest(Activity activity, boolean wechat) {
        toast(activity, "正在查找最新日志…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                final File file = findLatest(activity, wechat);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) {
                            return;
                        }
                        if (file == null) {
                            toast(activity, "没有找到日志，请先采集或选择日志文件");
                        } else {
                            showTargetMenu(activity, file, wechat);
                        }
                    }
                });
            }
        }, "wxglass-share-latest").start();
    }

    private static File findLatest(Activity activity, boolean wechat) {
        try {
            File download = Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS);
            String dir = download == null ? "/sdcard/Download"
                    : download.getAbsolutePath();
            String prefix = wechat ? "wechat_" : "newUI_";
            String command = "ls -t " + shellQuote(dir) + "/" + prefix
                    + "*.log 2>/dev/null | head -n 1";
            String output = runSu(command);
            if (output == null) {
                return null;
            }
            String path = null;
            for (String line : output.split("\n")) {
                String value = line.trim();
                if (value.startsWith("/") && value.endsWith(".log")) {
                    path = value;
                    break;
                }
            }
            if (path == null) {
                return null;
            }
            File source = new File(path);
            String name = source.getName();
            if (name.isEmpty()) {
                return null;
            }
            File dirFile = debugDir(activity);
            if (!dirFile.exists() && !dirFile.mkdirs()) {
                return null;
            }
            File target = new File(dirFile, name);
            String copy = "mkdir -p " + shellQuote(dirFile.getAbsolutePath())
                    + " && cp " + shellQuote(path) + " "
                    + shellQuote(target.getAbsolutePath())
                    + " && chmod 644 " + shellQuote(target.getAbsolutePath());
            runSu(copy);
            if (target.exists() && target.length() > 0) {
                return target;
            }
            return null;
        } catch (Throwable throwable) {
            android.util.Log.w("WeChatGlassShare", "find latest failed", throwable);
            return null;
        }
    }

    private static File copyUriToCache(Activity activity, Uri uri) {
        InputStream input = null;
        FileOutputStream output = null;
        try {
            ContentResolver resolver = activity.getContentResolver();
            String name = null;
            try (Cursor cursor = resolver.query(uri,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) {
                    int index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                    if (index >= 0) {
                        name = cursor.getString(index);
                    }
                }
            } catch (Throwable ignored) {
            }
            if (name == null || name.trim().isEmpty()) {
                String last = uri.getLastPathSegment();
                name = last == null || last.trim().isEmpty() ? "selected.log" : last;
            }
            name = safeFileName(name);
            File dir = debugDir(activity);
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            File target = new File(dir, name);
            input = resolver.openInputStream(uri);
            if (input == null) {
                return null;
            }
            output = new FileOutputStream(target);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                output.write(buffer, 0, read);
            }
            output.flush();
            return target.length() > 0 ? target : null;
        } catch (Throwable throwable) {
            android.util.Log.w("WeChatGlassShare", "copy uri failed", throwable);
            return null;
        } finally {
            try {
                if (input != null) {
                    input.close();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (output != null) {
                    output.close();
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static File debugDir(Activity activity) {
        File dir = new File(activity.getCacheDir(), "debug_logs");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    // ---------------------------------------------------------------------
    // Destinations
    // ---------------------------------------------------------------------

    private static void sendToQq(Activity activity, File file, boolean wechat) {
        String hint = "接收 QQ 群：" + QQ_GROUP;
        Intent intent = shareIntent(activity, file, wechat, hint);
        intent.setPackage("com.tencent.mobileqq");
        if (launch(activity, intent)) {
            return;
        }
        toast(activity, "未找到 QQ，已打开系统分享");
        fallbackChooser(activity, file, wechat, hint, false);
    }

    private static void sendToTelegram(Activity activity, File file, boolean wechat) {
        String hint = "接收 Telegram 群：" + TELEGRAM_GROUP;
        Intent intent = shareIntent(activity, file, wechat, hint);
        intent.setPackage("org.telegram.messenger");
        if (launch(activity, intent)) {
            return;
        }
        toast(activity, "未找到 Telegram，已打开系统分享");
        fallbackChooser(activity, file, wechat, hint, false);
    }

    private static void sendToEmail(Activity activity, File file, boolean wechat) {
        String hint = "接收邮箱：" + EMAIL;
        Intent intent = shareIntent(activity, file, wechat, hint);
        intent.putExtra(Intent.EXTRA_EMAIL, new String[]{EMAIL});
        intent.setPackage("com.google.android.gm");
        if (launch(activity, intent)) {
            return;
        }
        toast(activity, "未找到 Gmail，已打开系统分享");
        fallbackChooser(activity, file, wechat, hint, true);
    }

    private static Intent shareIntent(Activity activity, File file, boolean wechat,
                                      String destination) {
        Uri uri = FileProvider.getUriForFile(activity,
                activity.getPackageName() + ".fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType(MIME);
        intent.putExtra(Intent.EXTRA_SUBJECT,
                "WeChat-NewUI Bug Report - " + file.getName());
        intent.putExtra(Intent.EXTRA_TEXT, feedbackText(file, wechat, destination));
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.setClipData(ClipData.newUri(activity.getContentResolver(),
                file.getName(), uri));
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return intent;
    }

    private static String feedbackText(File file, boolean wechat, String destination) {
        return "微信NewUI Bug 反馈\n"
                + "App 版本：" + ModuleVersion.NAME + "\n"
                + "日志类型：" + (wechat ? "微信调试日志" : "模块 App 日志") + "\n"
                + destination + "\n"
                + "手机系统（ROM）与 Android 版本：\n"
                + "日志文件：" + file.getName() + "\n"
                + "请查收附件，谢谢。";
    }

    private static boolean launch(Activity activity, Intent intent) {
        try {
            activity.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException ignored) {
            return false;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void fallbackChooser(Activity activity, File file, boolean wechat,
                                        String destination, boolean email) {
        try {
            Intent intent = shareIntent(activity, file, wechat, destination);
            if (email) {
                intent.putExtra(Intent.EXTRA_EMAIL, new String[]{EMAIL});
            }
            activity.startActivity(Intent.createChooser(intent, "发送日志"));
        } catch (Throwable throwable) {
            toast(activity, "无法打开分享：" + throwable);
        }
    }

    // ---------------------------------------------------------------------
    // Utilities
    // ---------------------------------------------------------------------

    private static String runSu(String command) {
        Process process = null;
        try {
            process = new ProcessBuilder("su", "-c", command)
                    .redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (out.length() < 4096) {
                        out.append(line).append('\n');
                    }
                }
            }
            process.waitFor(15L, TimeUnit.SECONDS);
            if (process.isAlive()) {
                process.destroy();
            }
            return out.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static String safeFileName(String value) {
        String name = new File(value).getName();
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean bad = c == '/' || c == '\\' || c == ':' || c == '*'
                    || c == '?' || c == '"' || c == '<' || c == '>' || c == '|'
                    || Character.isISOControl(c);
            out.append(bad ? '_' : c);
        }
        return out.length() == 0 ? "selected.log" : out.toString();
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static int dp(Activity activity, int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static void toast(Activity activity, String message) {
        if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
            Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
        }
    }
}
