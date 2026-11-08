package de.robv.android.xposed;

import java.util.Collections;
import java.util.Set;
import java.lang.reflect.Member;

public final class XposedBridge {
    private XposedBridge() {}
    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> hookClass, String methodName, XC_MethodHook callback) {
        return Collections.emptySet();
    }
    public static void log(String text) {}
    public static XC_MethodHook.Unhook hookMethod(Member method, XC_MethodHook callback) { return null; }
    public static Object invokeOriginalMethod(Member method, Object receiver, Object[] args) throws Throwable { return null; }
}
