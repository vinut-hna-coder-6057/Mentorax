package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.config.LocalTestDatabaseGuard;
import com.alumni.alumni_connect.dto.LocalTestPreflightRequest;
import com.alumni.alumni_connect.dto.LocalTestPreflightRequest.DatasetAccountIdentity;
import org.junit.jupiter.api.Test;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LocalTestPreflightControllerTest {
    @Test
    void acceptsOnlyStrongMatchingVerificationToken() {
        String configured = "local-verification-token-that-is-long-enough-for-tests";
        assertTrue(LocalTestPreflightController.constantTimeTokenMatch(configured, configured));
        assertFalse(LocalTestPreflightController.constantTimeTokenMatch(configured, "wrong-token"));
        assertFalse(LocalTestPreflightController.constantTimeTokenMatch(configured, null));
    }

    @Test
    void requiresLoopbackRemoteAddress() {
        assertTrue(LocalTestPreflightController.isLoopback("127.0.0.1"));
        assertTrue(LocalTestPreflightController.isLoopback("::1"));
        assertFalse(LocalTestPreflightController.isLoopback("203.0.113.8"));
        assertFalse(LocalTestPreflightController.isLoopback("not-an-ip"));
    }

    @Test
    void validatesExactlyFiftySyntheticAlumniAndRejectsDuplicates() {
        var valid = LocalTestPreflightController.validateDataset(
                new LocalTestPreflightRequest(accounts()));
        assertEquals(50, valid.size());

        List<DatasetAccountIdentity> duplicateEmails = accounts();
        duplicateEmails.set(49, new DatasetAccountIdentity("SYN_ALUMNI_050", "Changed Name",
                "alumni001@example.com", "ALUMNI", true));
        assertThrows(Exception.class, () -> LocalTestPreflightController.validateDataset(
                new LocalTestPreflightRequest(duplicateEmails)));

        List<DatasetAccountIdentity> nonSynthetic = accounts();
        nonSynthetic.set(0, new DatasetAccountIdentity("SYN_ALUMNI_001", "Synthetic Person",
                "alumni001@example.com", "ALUMNI", false));
        assertThrows(Exception.class, () -> LocalTestPreflightController.validateDataset(
                new LocalTestPreflightRequest(nonSynthetic)));
    }

    @Test
    void rejectsMissingOrWrongTokenBeforeUsingDatasource() {
        String token = "local-verification-token-that-is-long-enough-for-tests";
        var controller = new LocalTestPreflightController(null, null, null, token);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        ResponseStatusException missing = assertThrows(ResponseStatusException.class,
                () -> controller.preflight(null, new LocalTestPreflightRequest(accounts()), request));
        assertEquals(401, missing.getStatusCode().value());

        ResponseStatusException wrong = assertThrows(ResponseStatusException.class,
                () -> controller.preflight("wrong-token", new LocalTestPreflightRequest(accounts()), request));
        assertEquals(401, wrong.getStatusCode().value());
    }

    @Test
    void rejectsNonLoopbackRequestEvenWithValidToken() {
        String token = "local-verification-token-that-is-long-enough-for-tests";
        var controller = new LocalTestPreflightController(null, null, null, token);
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("203.0.113.12");

        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> controller.preflight(token, new LocalTestPreflightRequest(accounts()), request));
        assertEquals(404, failure.getStatusCode().value());
    }

    private static List<DatasetAccountIdentity> accounts() {
        List<DatasetAccountIdentity> accounts = new ArrayList<>();
        for (int index = 1; index <= 50; index++) {
            accounts.add(new DatasetAccountIdentity(
                    "SYN_ALUMNI_%03d".formatted(index),
                    "Synthetic Person %d".formatted(index),
                    "alumni%03d@example.com".formatted(index),
                    "ALUMNI",
                    true));
        }
        return accounts;
    }
}
