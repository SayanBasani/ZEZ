package com.zez.manager.assistant.api;

import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link AssistantModule} failure-tolerant initialization.
 */
public class AssistantModuleTest {

    @After
    public void tearDown() {
        AssistantModule.resetForTesting();
    }

    @Test
    public void initWithNullContextFallsBackSafelyToNoOpEntryPoint() {
        AssistantModule.init(null);

        AssistantEntryPoint entryPoint = AssistantModule.getEntryPoint();
        assertNotNull(entryPoint);
        assertTrue(entryPoint instanceof NoOpAssistantEntryPoint);
        assertFalse(entryPoint.isAvailable());
    }
}
