package com.better.heybox.compat;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class HookChainTest {
    @Test public void replacementArgumentsReachLaterHooksAndOriginal() throws Throwable {
        Object[] original = {false};
        HookChain chain = new HookChain(null, original, Arrays.asList(
                next -> next.proceed(new Object[]{true}),
                next -> {
                    assertEquals(Boolean.TRUE, next.getArg(0));
                    return next.proceed();
                }), actual -> actual[0]);
        assertEquals(Boolean.TRUE, chain.proceed());
        assertEquals(Boolean.FALSE, original[0]);
    }

    @Test public void aroundCallbacksShareArgumentEditsAndRunOriginalOnce() throws Throwable {
        List<String> order = new ArrayList<>();
        AtomicInteger originals = new AtomicInteger();
        Object self = new Object();
        Object[] args = {"before"};
        HookChain chain = new HookChain(self, args, Arrays.asList(
                next -> {
                    assertSame(self, next.getThisObject());
                    order.add("outer before");
                    next.getArgs().set(0, "after");
                    Object result = next.proceed();
                    order.add("outer after");
                    return result;
                },
                next -> {
                    order.add("inner before");
                    assertEquals("after", next.getArg(0));
                    Object result = next.proceed();
                    order.add("inner after");
                    return result;
                }), actual -> {
                    originals.incrementAndGet();
                    order.add("original");
                    return actual[0];
                });
        assertEquals("after", chain.proceed());
        assertEquals(1, originals.get());
        assertEquals(Arrays.asList("outer before", "inner before", "original", "inner after", "outer after"), order);
    }

    @Test public void shortCircuitSkipsRemainingCallbacksAndOriginal() throws Throwable {
        HookChain chain = new HookChain(null, new Object[0], Arrays.asList(
                next -> 7,
                next -> { fail("remaining callback"); return null; }),
                args -> { fail("original"); return null; });
        assertEquals(7, chain.proceed());
    }

    @Test public void originalThrowableKeepsIdentityAndCanBeHandled() throws Throwable {
        IllegalStateException expected = new IllegalStateException("target failure");
        HookChain chain = new HookChain(null, new Object[0], Collections.singletonList(next -> {
            try { return next.proceed(); }
            catch (IllegalStateException actual) { assertSame(expected, actual); return "recovered"; }
        }), args -> { throw expected; });
        assertEquals("recovered", chain.proceed());
    }

    @Test public void emptyCallbackListInvokesOriginalWithSameArguments() throws Throwable {
        Object[] arguments = {1, 2};
        HookChain chain = new HookChain(null, arguments, Collections.emptyList(), args -> {
            assertSame(arguments, args);
            return args.length;
        });
        assertEquals(2, chain.proceed());
    }
}
