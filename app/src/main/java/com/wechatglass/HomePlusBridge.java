package com.wechatglass;

import android.app.Activity;
import android.graphics.drawable.Drawable;

/**
 * Cross-package bridge between the liquid bottom bar and HomeGlassHook's
 * native top-right plus. No new Xposed hook: the bottom plus reuses the
 * existing native view and its click action.
 */
public final class HomePlusBridge {

    private HomePlusBridge() {
    }

    public static Drawable plusIcon(Activity activity) {
        return HomeGlassHook.plusIcon(activity);
    }

    public static void performPlus(Activity activity) {
        HomeGlassHook.performHomePlus(activity);
    }
}
