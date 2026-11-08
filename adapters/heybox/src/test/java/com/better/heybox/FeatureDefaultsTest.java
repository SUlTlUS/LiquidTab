package com.better.heybox;

import org.junit.Test;
import static org.junit.Assert.*;

public class FeatureDefaultsTest {
    @Test public void outboundAutomationRemainsExplicitlyOptIn() {
        for (String key : new String[] {App.KEY_DAILY_TASK_ENABLED, App.KEY_MY_TASK_ENABLED,
                App.KEY_MY_TASK_AUTO_POST, App.KEY_WATCH_ENABLED, App.KEY_WATCH_PUSH_ENABLED,
                App.KEY_POST_AI_ENABLED}) {
            assertEquals(key, Boolean.FALSE, App.BOOLEAN_DEFAULTS.get(key));
        }
    }

    @Test public void verificationEvidenceIncludesProvidedVersion() {
        assertTrue(MainModule.VERIFIED_HEYBOX_VERSIONS.contains("1.3.399"));
    }
}
