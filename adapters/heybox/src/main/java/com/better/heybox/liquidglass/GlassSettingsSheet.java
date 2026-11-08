package com.better.heybox.liquidglass;

import android.app.Activity;
import android.content.Intent;
import android.widget.Toast;
import com.better.heybox.compat.LegacyModule;

/** The appearance panel belongs to LiquidTab; the host panel owns feature options. */
public final class GlassSettingsSheet {
    private GlassSettingsSheet() { }
    public static void show(Activity activity, boolean ignored) {
        try {
            activity.startActivity(new Intent().setClassName(LegacyModule.MODULE_PACKAGE,
                    "io.github.offlineglass.MainActivity"));
        } catch (RuntimeException unavailable) {
            Toast.makeText(activity, "请打开 LiquidTab 小黑盒版调整底栏", Toast.LENGTH_LONG).show();
        }
    }
}
