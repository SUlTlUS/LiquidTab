package com.better.heybox.compat;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import com.better.heybox.HeyboxPrefs;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import java.lang.reflect.Member;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/** Uses the project's legacy LSPosed entry; no second framework API is packaged. */
public abstract class LegacyModule {
    public static final String MODULE_PACKAGE = "io.github.liquidtab.heybox";
    private static final Map<Member, CopyOnWriteArrayList<XposedInterface.Interceptor>> HOOKS = new HashMap<>();
    private Context context;
    protected final void initialize(Context context) { this.context = context; }
    public final SharedPreferences getRemotePreferences(String ignored) { return HeyboxPrefs.get(); }
    public final ApplicationInfo getModuleApplicationInfo() {
        try { return context.getPackageManager().getApplicationInfo(MODULE_PACKAGE, 0); }
        catch (Exception ignored) {
            ApplicationInfo info = new ApplicationInfo();
            info.packageName = MODULE_PACKAGE;
            return info;
        }
    }
    public final void log(int level, String tag, String message) { Log.println(level, tag, message); }
    public final void log(int level, String tag, String message, Throwable failure) {
        Log.println(level, tag, message + "\n" + Log.getStackTraceString(failure));
    }
    public final HookBuilder hook(Member member) { return new HookBuilder(member); }

    public static final class HookBuilder {
        private final Member member;
        private HookBuilder(Member member) { this.member = member; }
        public void intercept(XposedInterface.Interceptor interceptor) {
            synchronized (HOOKS) {
                CopyOnWriteArrayList<XposedInterface.Interceptor> callbacks = HOOKS.get(member);
                if (callbacks == null) {
                    callbacks = new CopyOnWriteArrayList<>();
                    final CopyOnWriteArrayList<XposedInterface.Interceptor> installed = callbacks;
                    XposedBridge.hookMethod(member, new XC_MethodHook() {
                        @Override protected void beforeHookedMethod(MethodHookParam param) {
                            try {
                                Object value = new HookChain(param.thisObject, param.args,
                                        new ArrayList<>(installed), args -> {
                                            try {
                                                return XposedBridge.invokeOriginalMethod(member, param.thisObject, args);
                                            } catch (InvocationTargetException wrapped) {
                                                throw wrapped.getCause();
                                            }
                                        }).proceed();
                                param.setResult(value);
                            } catch (Throwable failure) { param.setThrowable(failure); }
                        }
                    });
                    HOOKS.put(member, callbacks);
                }
                callbacks.add(interceptor);
            }
        }
    }
}
