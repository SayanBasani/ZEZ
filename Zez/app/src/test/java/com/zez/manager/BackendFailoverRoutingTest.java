package com.zez.manager;

import com.zez.manager.util.BackendFailoverManager;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;

public class BackendFailoverRoutingTest {

    @Test
    public void orderCandidateUrls_keepsBuiltInsLastAsEmergencyFallbackWhenDynamicPopulated() {
        List<String> dynamic = Arrays.asList(
                "https://dynamic-primary.onrender.com",
                "https://dynamic-backup.onrender.com"
        );
        List<String> custom = Collections.singletonList("https://custom.example.com");
        List<String> builtIn = Arrays.asList(
                "https://zez-backend.sayanbasani1.workers.dev",
                "https://zez-chat-backend.onrender.com"
        );

        List<String> ordered = BackendFailoverManager.orderCandidateUrls(
                "https://dynamic-primary.onrender.com",
                dynamic,
                custom,
                builtIn
        );

        assertEquals(Arrays.asList(
                "https://dynamic-primary.onrender.com",
                "https://dynamic-backup.onrender.com",
                "https://custom.example.com",
                "https://zez-backend.sayanbasani1.workers.dev",
                "https://zez-chat-backend.onrender.com"
        ), ordered);
    }

    @Test
    public void orderCandidateUrls_usesBuiltInsImmediatelyWhenDynamicEmpty() {
        List<String> builtIn = Arrays.asList(
                "https://zez-backend.sayanbasani1.workers.dev",
                "https://zez-chat-backend.onrender.com"
        );

        List<String> ordered = BackendFailoverManager.orderCandidateUrls(
                "https://zez-backend.sayanbasani1.workers.dev",
                Collections.emptyList(),
                Collections.emptyList(),
                builtIn
        );

        assertEquals(builtIn, ordered);
    }
}
