package com.better.heybox.hooks;

import org.junit.Test;
import static org.junit.Assert.*;

public class SingleColumnContractTest {
    public static class Candidate {
        public static void X(Object context, String recycler, int a, int b, int c) { }
        public static void X(Object context, String recycler, int a, int b, long c) { }
        public static void other(Object context, String recycler, int a, int b, int c) { }
    }

    @Test public void knownLayoutSignatureIsRecognizedWithoutVersionInput() throws Exception {
        assertTrue(SingleColumnFeedHook.matchesLegacyMethod(Candidate.class.getDeclaredMethod(
                "X", Object.class, String.class, int.class, int.class, int.class), Object.class, String.class));
    }

    @Test public void unrelatedOverloadsAndNamesAreRejected() throws Exception {
        assertFalse(SingleColumnFeedHook.matchesLegacyMethod(Candidate.class.getDeclaredMethod(
                "X", Object.class, String.class, int.class, int.class, long.class), Object.class, String.class));
        assertFalse(SingleColumnFeedHook.matchesLegacyMethod(Candidate.class.getDeclaredMethod(
                "other", Object.class, String.class, int.class, int.class, int.class), Object.class, String.class));
    }
}
