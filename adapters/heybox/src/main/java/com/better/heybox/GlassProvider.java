package com.better.heybox;

import android.content.Context;

/** LiquidTab is the single provider for this flavor. Old backup keys are retained for reading. */
public final class GlassProvider {
    public static final String PROVIDER_OWN = "betterheybox";
    public static final String PROVIDER_HBMOD = "hbmod";
    private GlassProvider() { }
    public static boolean isHbmodInstalled(Context ignored) { return false; }
    public static boolean prefersHbmod(MainModule ignored) { return false; }
    public static String providerLabel(String ignored) { return "LiquidTab"; }
}
