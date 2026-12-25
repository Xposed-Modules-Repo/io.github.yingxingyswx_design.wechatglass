package com.wechatglass;

/**
 * App usage prerequisite: root plus a working LSPosed module scope.
 *
 * <p>Scope is verified the same way the "other" page already detects
 * injection: WeChat's injected module sends STATE back to the App. LSPosed's
 * lspctl refuses developer commands from an App's root shell, so it cannot be
 * used here even though it works from an adb shell.
 */
final class PrerequisiteGuard {

    static final class Status {
        boolean root;
        boolean injected;

        boolean ok() {
            return root && injected;
        }
    }

    private PrerequisiteGuard() {
    }

    static Status check(boolean injected) {
        Status status = new Status();
        status.root = ConflictGuard.hasRoot();
        status.injected = injected;
        android.util.Log.i("WeChatGlassPrereq",
                "root=" + status.root + " injected=" + status.injected);
        return status;
    }

    static String summary(Status status) {
        if (!status.root) {
            return "未授予 Root 权限";
        }
        if (!status.injected) {
            return "未检测到注入（请打开微信）";
        }
        return "已注入微信";
    }

    static String blockingMessage(Status status) {
        if (!status.root) {
            return "本模块 App 必须获得 Root 权限才能使用。\n"
                    + "请在 Root 管理器中给「微信NewUI」授予 Root 权限，然后点击“重试”。";
        }
        return "未检测到微信中的模块注入，无法确认 LSPosed 作用域已生效。\n"
                + "请先在 LSPosed 中启用「微信NewUI」并给本模块勾选微信作用域，"
                + "然后打开微信，再回到本应用点击“重试”。";
    }
}
