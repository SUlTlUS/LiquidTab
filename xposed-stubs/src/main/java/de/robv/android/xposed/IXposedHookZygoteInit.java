package de.robv.android.xposed;

/** Compile-only declaration; LSPosed provides the real API at runtime. */
public interface IXposedHookZygoteInit {
    void initZygote(StartupParam startupParam) throws Throwable;

    final class StartupParam {
        public String modulePath;
        public boolean startsSystemServer;
    }
}
