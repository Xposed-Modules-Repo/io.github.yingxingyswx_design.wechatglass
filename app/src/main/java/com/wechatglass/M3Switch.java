package com.wechatglass;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.google.android.material.materialswitch.MaterialSwitch;

/**
 * Material-mode switch uses the real Material 3 Expressive component; the
 * Miuix-mode switch keeps the project's custom drawing.
 *
 * <p>The wrapper stays clickable while its child is not, so the existing
 * {@code setOnClickListener} sites keep their manual toggle contract.
 */
public class M3Switch extends FrameLayout {

    private final M3SwitchCore core;
    private final MaterialSwitch materialSwitch;
    private final View impl;

    public M3Switch(Context c) {
        super(c);
        if (Miuix.enabled(c)) {
            core = new M3SwitchCore(c);
            materialSwitch = null;
            impl = core;
        } else {
            core = null;
            materialSwitch = new MaterialSwitch(c);
            impl = materialSwitch;
            com.wechatglass.m3.M3ColorScheme scheme =
                    com.wechatglass.m3.M3Theme.colors(c);
            int[][] states = new int[][]{
                    new int[]{android.R.attr.state_checked},
                    new int[0]
            };
            materialSwitch.setTrackTintList(new ColorStateList(states,
                    new int[]{scheme.primary, scheme.surfaceContainerHighest}));
            materialSwitch.setThumbTintList(new ColorStateList(states,
                    new int[]{scheme.onPrimary, scheme.outline}));
            materialSwitch.setClickable(false);
            materialSwitch.setFocusable(false);
        }
        impl.setClickable(false);
        impl.setFocusable(false);
        addView(impl, new LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        setClickable(true);
        setFocusable(true);
    }

    public boolean isChecked() {
        return materialSwitch != null ? materialSwitch.isChecked() : core.isChecked();
    }

    public void setCheckedNoAnim(boolean v) {
        if (materialSwitch != null) {
            materialSwitch.setChecked(v);
            materialSwitch.jumpDrawablesToCurrentState();
        } else {
            core.setCheckedNoAnim(v);
        }
    }

    public void setChecked(boolean v) {
        if (materialSwitch != null) {
            materialSwitch.setChecked(v);
        } else {
            core.setCheckedAnimated(v);
        }
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (impl != null) {
            impl.setEnabled(enabled);
        }
    }
}
