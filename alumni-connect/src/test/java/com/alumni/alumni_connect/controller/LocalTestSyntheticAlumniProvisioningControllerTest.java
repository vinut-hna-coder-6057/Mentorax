package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.dto.LocalTestPreflightRequest;
import com.alumni.alumni_connect.dto.LocalTestPreflightResponse;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningRequest;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningRequest.SyntheticAlumni;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningResponse;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.UserRepository;
import com.alumni.alumni_connect.service.DatasetV2OwnerRegistry;
import com.alumni.alumni_connect.service.SignupTransactionService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LocalTestSyntheticAlumniProvisioningControllerTest {
    private static final String READ_TOKEN = "local-read-token-placeholder-012345678901234567";
    private static final String WRITE_TOKEN = "local-provision-token-placeholder-012345678901234567";

    @Test
    void provisionsOnlyThePinnedFiftySequentiallyWithoutReturningPasswords() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var registry = mock(DatasetV2OwnerRegistry.class);
        var accounts = accounts(true);
        var request = request(accounts);
        when(preflight.preflight(any(), any(), any())).thenReturn(ResponseEntity.ok(emptyDatabase(accounts)));
        var controller = controller(preflight, signups, accounts, registry);
        var servletRequest = loopbackRequest();

        ResponseEntity<LocalTestSyntheticAlumniProvisioningResponse> response =
                controller.provision(WRITE_TOKEN, request, servletRequest);

        assertEquals(200, response.getStatusCode().value());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        assertEquals(50, response.getBody().created());
        assertEquals(0, response.getBody().failed());
        verify(signups, org.mockito.Mockito.times(50))
                .createSyntheticAlumniForLocalTest(any());
        verify(registry, org.mockito.Mockito.times(50)).registerOwner(
                org.mockito.ArgumentMatchers.eq(
                        LocalTestSyntheticAlumniProvisioningController.computeFingerprint(accounts)),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyLong());
        String safeRequestText = request.toString();
        assertFalse(safeRequestText.contains("A".repeat(43)));
    }

    @Test
    void rejectsWrongTokenRemoteCallAndSourceIdentityBeforeAnyAccountServiceCall() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        var controller = controller(preflight, signups, accounts);

        ResponseStatusException badToken = assertThrows(ResponseStatusException.class,
                () -> controller.provision("wrong-token", request(accounts), loopbackRequest()));
        assertEquals(401, badToken.getStatusCode().value());

        HttpServletRequest remote = mock(HttpServletRequest.class);
        when(remote.getRemoteAddr()).thenReturn("203.0.113.10");
        ResponseStatusException nonLoopback = assertThrows(ResponseStatusException.class,
                () -> controller.provision(WRITE_TOKEN, request(accounts), remote));
        assertEquals(404, nonLoopback.getStatusCode().value());

        List<SyntheticAlumni> changed = new ArrayList<>(accounts);
        SyntheticAlumni first = changed.get(0);
        changed.set(0, new SyntheticAlumni(first.syntheticId(), first.name(), first.email(), first.role(),
                first.synthetic(), first.company(), first.jobRole(), "arbitrary bio", first.password()));
        ResponseStatusException wrongSource = assertThrows(ResponseStatusException.class,
                () -> controller.provision(WRITE_TOKEN, request(changed), loopbackRequest()));
        assertEquals(400, wrongSource.getStatusCode().value());
        verify(preflight, never()).preflight(any(), any(), any());
        verify(signups, never()).createSyntheticAlumniForLocalTest(any());
    }

    @Test
    void rejectsExistingAccountsThatAreNotVerifiedAndApprovedWithoutOverwritingThem() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        var incompleteExisting = new LocalTestPreflightResponse.ExistingDatasetAccount(
                accounts.get(0).email(), "ALUMNI", "PENDING", false, true, true, "PENDING");
        when(preflight.preflight(any(), any(), any())).thenReturn(
                ResponseEntity.ok(preflightWithOneExisting(accounts, incompleteExisting)));
        var controller = controller(preflight, signups, accounts);

        ResponseStatusException blocked = assertThrows(ResponseStatusException.class,
                () -> controller.provision(WRITE_TOKEN, requestWithNullExistingPassword(accounts, 0),
                        loopbackRequest()));

        assertEquals(409, blocked.getStatusCode().value());
        verify(signups, never()).createSyntheticAlumniForLocalTest(any());
    }

    @Test
    void stopsOnFirstFailureAndReturnsSanitizedResumeInformation() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        when(preflight.preflight(any(), any(), any())).thenReturn(ResponseEntity.ok(emptyDatabase(accounts)));
        final int[] calls = {0};
        doAnswer(invocation -> {
            if (++calls[0] == 3) throw new IllegalStateException("sensitive database detail");
            return null;
        }).when(signups).createSyntheticAlumniForLocalTest(any());
        var controller = controller(preflight, signups, accounts);

        var response = controller.provision(WRITE_TOKEN, request(accounts), loopbackRequest()).getBody();

        assertEquals(2, response.created());
        assertEquals(1, response.failed());
        assertEquals(47, response.notProcessed());
        assertTrue(response.outcomes().stream().noneMatch(outcome ->
                "sensitive database detail".equals(outcome.failureType())));
    }

    @Test
    void rerunSkipsCompletedAccountsAndContinuesOnlyMissingRows() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        when(preflight.preflight(any(), any(), any())).thenReturn(
                ResponseEntity.ok(emptyDatabase(accounts)),
                ResponseEntity.ok(preflightWithExisting(accounts, 2)));
        final int[] calls = {0};
        doAnswer(invocation -> {
            if (++calls[0] == 3) throw new IllegalStateException("simulated transaction failure");
            return null;
        }).when(signups).createSyntheticAlumniForLocalTest(any());
        var controller = controller(preflight, signups, accounts);

        var first = controller.provision(WRITE_TOKEN, request(accounts), loopbackRequest()).getBody();
        var resumedRequest = requestWithNullExistingPasswords(accounts, 2);
        var resumed = controller.provision(WRITE_TOKEN, resumedRequest, loopbackRequest()).getBody();

        assertEquals(2, first.created());
        assertEquals(1, first.failed());
        assertEquals(48, resumed.created());
        assertEquals(2, resumed.skippedExisting());
        assertEquals(0, resumed.failed());
        assertEquals(0, resumed.notProcessed());
    }

    @Test
    void routeControllerIsNotRegisteredOutsideLocalTestProfile() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("production");
            context.register(LocalTestSyntheticAlumniProvisioningController.class);
            context.refresh();
            assertFalse(context.containsBean("localTestSyntheticAlumniProvisioningController"));
        }
    }

    @Test
    void rejectsWrongDatasourceOrTlsPreflightBeforeCreatingAccounts() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        var wrong = emptyDatabase(accounts);
        wrong = new LocalTestPreflightResponse("production", "shared.example", 3306, "defaultdb",
                false, true, "27", 21, 0, 0, 50, List.of(), emails(accounts), List.of(), List.of(), List.of());
        when(preflight.preflight(any(), any(), any())).thenReturn(ResponseEntity.ok(wrong));
        var controller = controller(preflight, signups, accounts);

        ResponseStatusException blocked = assertThrows(ResponseStatusException.class,
                () -> controller.provision(WRITE_TOKEN, request(accounts), loopbackRequest()));

        assertEquals(409, blocked.getStatusCode().value());
        verify(signups, never()).createSyntheticAlumniForLocalTest(any());
    }

    @Test
    void rejectsV26PreflightBeforeCreatingAccounts() {
        var preflight = mock(LocalTestPreflightController.class);
        var signups = mock(SignupTransactionService.class);
        var accounts = accounts(true);
        LocalTestPreflightResponse v26 = new LocalTestPreflightResponse(
                "local-test", "127.0.0.1", 3309, "mentorax_test", true, true,
                "26", 20, 0, 0, 50, List.of(), emails(accounts), List.of(), List.of(), List.of());
        when(preflight.preflight(any(), any(), any())).thenReturn(ResponseEntity.ok(v26));
        var controller = controller(preflight, signups, accounts);

        ResponseStatusException failure = assertThrows(ResponseStatusException.class,
                () -> controller.provision(WRITE_TOKEN, request(accounts), loopbackRequest()));

        assertEquals(409, failure.getStatusCode().value());
        verify(signups, never()).createSyntheticAlumniForLocalTest(any());
    }

    private static LocalTestSyntheticAlumniProvisioningController controller(
            LocalTestPreflightController preflight, SignupTransactionService signups,
            List<SyntheticAlumni> accounts) {
        return controller(preflight, signups, accounts, mock(DatasetV2OwnerRegistry.class));
    }

    private static LocalTestSyntheticAlumniProvisioningController controller(
            LocalTestPreflightController preflight, SignupTransactionService signups,
            List<SyntheticAlumni> accounts, DatasetV2OwnerRegistry registry) {
        UserRepository users = mock(UserRepository.class);
        for (int index = 0; index < accounts.size(); index++) {
            SyntheticAlumni account = accounts.get(index);
            User user = mock(User.class);
            when(user.getId()).thenReturn(index + 1L);
            when(users.findByEmailIgnoreCase(account.email())).thenReturn(java.util.Optional.of(user));
        }
        return new LocalTestSyntheticAlumniProvisioningController(
                preflight, signups, users, registry, READ_TOKEN, WRITE_TOKEN,
                LocalTestSyntheticAlumniProvisioningController.computeFingerprint(accounts));
    }

    private static HttpServletRequest loopbackRequest() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        return request;
    }

    private static List<SyntheticAlumni> accounts(boolean includePasswords) {
        List<SyntheticAlumni> accounts = new ArrayList<>();
        for (int index = 1; index <= 50; index++) {
            accounts.add(new SyntheticAlumni(
                    "SYN_ALUMNI_%03d".formatted(index),
                    "Synthetic Person %03d".formatted(index),
                    "synthetic%03d@example.com".formatted(index),
                    "ALUMNI", true, "Example", "Engineer", "Synthetic fixture biography",
                    includePasswords ? "A".repeat(43) : null));
        }
        return accounts;
    }

    private static LocalTestSyntheticAlumniProvisioningRequest request(List<SyntheticAlumni> accounts) {
        return new LocalTestSyntheticAlumniProvisioningRequest(
                LocalTestSyntheticAlumniProvisioningController.computeFingerprint(accounts), accounts);
    }

    private static LocalTestSyntheticAlumniProvisioningRequest requestWithNullExistingPassword(
            List<SyntheticAlumni> source, int existingIndex) {
        List<SyntheticAlumni> copy = new ArrayList<>(source);
        SyntheticAlumni account = copy.get(existingIndex);
        copy.set(existingIndex, new SyntheticAlumni(account.syntheticId(), account.name(), account.email(),
                account.role(), account.synthetic(), account.company(), account.jobRole(), account.bio(), null));
        return request(copy);
    }

    private static LocalTestSyntheticAlumniProvisioningRequest requestWithNullExistingPasswords(
            List<SyntheticAlumni> source, int existingCount) {
        List<SyntheticAlumni> copy = new ArrayList<>(source);
        for (int index = 0; index < existingCount; index++) {
            SyntheticAlumni account = copy.get(index);
            copy.set(index, new SyntheticAlumni(account.syntheticId(), account.name(), account.email(),
                    account.role(), account.synthetic(), account.company(), account.jobRole(), account.bio(), null));
        }
        return request(copy);
    }

    private static List<String> emails(List<SyntheticAlumni> accounts) {
        return accounts.stream().map(SyntheticAlumni::email).toList();
    }

    private static LocalTestPreflightResponse emptyDatabase(List<SyntheticAlumni> accounts) {
        return new LocalTestPreflightResponse("local-test", "127.0.0.1", 3309,
                "mentorax_test", true, true, "27", 21, 0, 0, 50,
                List.of(), emails(accounts), List.of(), List.of(), List.of());
    }

    private static LocalTestPreflightResponse preflightWithOneExisting(
            List<SyntheticAlumni> accounts, LocalTestPreflightResponse.ExistingDatasetAccount existing) {
        List<String> missing = new ArrayList<>(emails(accounts));
        missing.remove(existing.email());
        return new LocalTestPreflightResponse("local-test", "127.0.0.1", 3309,
                "mentorax_test", true, true, "27", 21, 0, 1, 50,
                List.of(existing), missing, List.of(), List.of(), List.of());
    }

    private static LocalTestPreflightResponse preflightWithExisting(
            List<SyntheticAlumni> accounts, int existingCount) {
        List<LocalTestPreflightResponse.ExistingDatasetAccount> existing = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (int index = 0; index < accounts.size(); index++) {
            SyntheticAlumni account = accounts.get(index);
            if (index < existingCount) {
                existing.add(new LocalTestPreflightResponse.ExistingDatasetAccount(
                        account.email(), "ALUMNI", "APPROVED", true, true, true, "APPROVED"));
            } else {
                missing.add(account.email());
            }
        }
        return new LocalTestPreflightResponse("local-test", "127.0.0.1", 3309,
                "mentorax_test", true, true, "27", 21, 0, existingCount, 50,
                existing, missing, List.of(), List.of(), List.of());
    }
}
