package com.better.heybox.compat;

import java.util.List;

/** Narrow source adapter for BetterHeybox's around-hook callbacks. */
public interface XposedInterface {
    interface Chain {
        Object getThisObject();
        <T> T getArg(int index);
        List<Object> getArgs();
        Object proceed() throws Throwable;
        Object proceed(Object[] args) throws Throwable;
    }
    interface Interceptor {
        Object intercept(Chain chain) throws Throwable;
    }
}
