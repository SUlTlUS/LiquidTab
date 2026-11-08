package com.better.heybox.compat;

import java.util.Arrays;
import java.util.List;
import com.better.heybox.compat.XposedInterface.Chain;
import com.better.heybox.compat.XposedInterface.Interceptor;

/** One original invocation per proceed, with argument edits shared across interceptors. */
public final class HookChain implements Chain {
    public interface Original { Object invoke(Object[] args) throws Throwable; }
    private final Object self;
    private final Object[] args;
    private final List<Interceptor> callbacks;
    private final int index;
    private final Original original;

    public HookChain(Object self, Object[] args, List<Interceptor> callbacks, Original original) {
        this(self, args, callbacks, 0, original);
    }
    private HookChain(Object self, Object[] args, List<Interceptor> callbacks, int index, Original original) {
        this.self = self;
        this.args = args;
        this.callbacks = callbacks;
        this.index = index;
        this.original = original;
    }
    @Override public Object getThisObject() { return self; }
    @SuppressWarnings("unchecked")
    @Override public <T> T getArg(int index) { return (T) args[index]; }
    @Override public List<Object> getArgs() { return Arrays.asList(args); }
    @Override public Object proceed() throws Throwable {
        if (index == callbacks.size()) return original.invoke(args);
        return callbacks.get(index).intercept(new HookChain(self, args, callbacks, index + 1, original));
    }
    @Override public Object proceed(Object[] replacement) throws Throwable {
        if (replacement.length != args.length) throw new IllegalArgumentException("Argument count changed");
        return new HookChain(self, replacement, callbacks, index, original).proceed();
    }
}
