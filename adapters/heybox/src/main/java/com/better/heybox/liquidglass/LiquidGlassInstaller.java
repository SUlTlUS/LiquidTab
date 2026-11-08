package com.better.heybox.liquidglass;

import android.app.Activity;
import android.content.Context;

/** Compatibility boundary only. Actual rendering is the current project's Heybox adapter. */
public final class LiquidGlassInstaller {
    private static volatile boolean active;
    private LiquidGlassInstaller() { }
    public static boolean isGlassBarActive() { return active; }
    public static void setGlassBarActive(boolean value) { active = value; }
    public static boolean isMiuixEnabled(Context context) { return false; }
    public static boolean isLiquidGlassEnabled(Context context) { return active; }
    // Native visibility is polled by the ordinary glass host; no second installer runs here.
    public static void syncTabVisibility() { }
    public static void refreshGlassWith(Activity activity) { activity.getWindow().getDecorView().invalidate(); }
    public static void applyGlassStyle(Activity activity) { refreshGlassWith(activity); }
    public static void applyGlassEnabled(Activity activity) { refreshGlassWith(activity); }
}
