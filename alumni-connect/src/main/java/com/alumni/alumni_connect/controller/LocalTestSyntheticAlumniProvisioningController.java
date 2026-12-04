package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.dto.LocalTestPreflightRequest;
import com.alumni.alumni_connect.dto.LocalTestPreflightResponse;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningRequest;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningRequest.SyntheticAlumni;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningResponse;
import com.alumni.alumni_connect.dto.LocalTestSyntheticAlumniProvisioningResponse.Outcome;
import com.alumni.alumni_connect.dto.SignupRequest;
import com.alumni.alumni_connect.config.LocalTestFlywayVersion;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.UserRepository;
import com.alumni.alumni_connect.service.DatasetV2OwnerRegistry;
import com.alumni.alumni_connect.service.SignupTransactionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Local-only, token-protected and source-pinned provisioning for Dataset V2 synthetic alumni. */
@RestController
@Profile("local-test")
@RequestMapping("/__local-test")
public final class LocalTestSyntheticAlumniProvisioningController {
    static final String TOKEN_HEADER = "X-Mentorax-Local-Provisioning";
    private static final String APPROVED_EMAIL_DOMAIN = "example.com";
    private static final Pattern GENERATED_PASSWORD = Pattern.compile("^[A-Za-z0-9_-]{43}$");

    private final LocalTestPreflightController preflightController;
    private final SignupTransactionService signupTransactions;
    private final UserRepository users;
    private final DatasetV2OwnerRegistry ownerRegistry;
    private final String verificationToken;
    private final String provisioningToken;
    private final String expectedDatasetFingerprint;

    public LocalTestSyntheticAlumniProvisioningController(
            LocalTestPreflightController preflightController,
            SignupTransactionService signupTransactions,
            UserRepository users,
            DatasetV2OwnerRegistry ownerRegistry,
            @Value("${app.local-test-verification.token}") String verificationToken,
            @Value("${app.local-test-provisioning.token}") String provisioningToken,
            @Value("${app.local-test.dataset-v2-fingerprint}") String expectedDatasetFingerprint) {
        this.preflightController = preflightController;
        this.signupTransactions = signupTransactions;
        this.users = users;
        this.ownerRegistry = ownerRegistry;
        this.verificationToken = verificationToken;
        this.provisioningToken = provisioningToken;
        this.expectedDatasetFingerprint = expectedDatasetFingerprint;
    }

    @PostMapping("/provision-dataset-v2")
    public synchronized ResponseEntity<LocalTestSyntheticAlumniProvisioningResponse> provision(
            @RequestHeader(name = TOKEN_HEADER, required = false) String suppliedToken,
            @RequestBody LocalTestSyntheticAlumniProvisioningRequest request,
            HttpServletRequest servletRequest) {
        if (!LocalTestPreflightController.isLoopback(servletRequest.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
        }
        if (!LocalTestPreflightController.constantTimeTokenMatch(provisioningToken, suppliedToken)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Provisioning authorization required");
        }
        validateExactSource(request);

        List<LocalTestPreflightRequest.DatasetAccountIdentity> identities = request.accounts().stream()
                .map(account -> new LocalTestPreflightRequest.DatasetAccountIdentity(
                        account.syntheticId(), account.name(), account.email(), account.role(),
                        account.synthetic(), account.company(), account.jobRole(), account.bio()))
                .toList();
        LocalTestPreflightResponse preflight = preflightController.preflight(
                verificationToken, new LocalTestPreflightRequest(identities), servletRequest).getBody();
        if (preflight == null || !"local-test".equals(preflight.profile())
                || !"127.0.0.1".equals(preflight.host()) || preflight.port() != 3309
                || !"mentorax_test".equals(preflight.schema())
                || preflight.totalDatasetAccounts() != 50
                || preflight.pendingMigrations() != 0 || !preflight.tlsActive()
                || !preflight.flywayEnabled() || !LocalTestFlywayVersion.EXPECTED.equals(preflight.flywayVersion())
                || preflight.totalDatabaseUsers() != preflight.existingMatchingAccounts().size()
                        + preflight.unexpectedExistingUsers().size()
                || !preflight.unexpectedExistingUsers().isEmpty()
                || !preflight.duplicateDatasetEmails().isEmpty()
                || !preflight.identityMismatchEmails().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Local database preflight did not satisfy provisioning safeguards");
        }

        Map<String, LocalTestPreflightResponse.ExistingDatasetAccount> existing = new HashMap<>();
        Set<String> expectedEmails = new HashSet<>();
        for (SyntheticAlumni account : request.accounts()) expectedEmails.add(normalizeEmail(account.email()));
        for (LocalTestPreflightResponse.ExistingDatasetAccount account : preflight.existingMatchingAccounts()) {
            if (!expectedEmails.contains(normalizeEmail(account.email()))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Database preflight returned an unexpected dataset account");
            }
            if (!account.identityMatches() || !account.emailVerified()
                    || !"APPROVED".equalsIgnoreCase(account.status())
                    || !account.alumniProfileExists()
                    || !"APPROVED".equalsIgnoreCase(account.alumniApprovalStatus())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "An existing dataset account is not in the expected completed test state");
            }
            existing.put(normalizeEmail(account.email()), account);
        }
        Set<String> missingEmails = new HashSet<>();
        for (String email : preflight.notYetRegisteredEmails()) {
            if (!expectedEmails.contains(normalizeEmail(email)) || !missingEmails.add(normalizeEmail(email))) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Database preflight account reconciliation is inconsistent");
            }
        }
        Set<String> reconciledEmails = new HashSet<>(existing.keySet());
        reconciledEmails.addAll(missingEmails);
        if (!java.util.Collections.disjoint(existing.keySet(), missingEmails)
                || !reconciledEmails.equals(expectedEmails)
                || existing.size() + missingEmails.size() != expectedEmails.size()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Database preflight account reconciliation is inconsistent");
        }
        for (SyntheticAlumni account : request.accounts()) {
            boolean missing = missingEmails.contains(normalizeEmail(account.email()));
            if (missing && (account.password() == null
                    || !GENERATED_PASSWORD.matcher(account.password()).matches())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Every new account requires a fresh generated password");
            }
            if (!missing && account.password() != null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Passwords must not be supplied for accounts that already exist");
            }
        }

        List<Outcome> outcomes = new ArrayList<>();
        int created = 0;
        int skipped = 0;
        int failed = 0;
        int notProcessed = 0;
        boolean stopAfterFailure = false;
        for (int index = 0; index < request.accounts().size(); index++) {
            SyntheticAlumni account = request.accounts().get(index);
            String email = normalizeEmail(account.email());
            if (existing.containsKey(email)) {
                registerOwnerMapping(account, email);
                outcomes.add(new Outcome(index + 1, account.syntheticId(), "SKIPPED_EXISTING", null));
                skipped++;
                continue;
            }
            if (stopAfterFailure) {
                outcomes.add(new Outcome(index + 1, account.syntheticId(), "NOT_PROCESSED", null));
                notProcessed++;
                continue;
            }
            try {
                SignupRequest signup = new SignupRequest(
                        account.name(), account.email(), account.password(), "ALUMNI",
                        null, null, null, null, null, account.bio(), null, account.company(),
                        account.jobRole(), null, null, null, null, null);
                signupTransactions.createSyntheticAlumniForLocalTest(signup);
                registerOwnerMapping(account, email);
                outcomes.add(new Outcome(index + 1, account.syntheticId(), "CREATED", null));
                created++;
            } catch (RuntimeException failure) {
                // One transaction per account; stop on the first failure so the caller can safely resume.
                outcomes.add(new Outcome(index + 1, account.syntheticId(), "FAILED", "PROVISIONING_FAILED"));
                failed++;
                stopAfterFailure = true;
            }
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(
                new LocalTestSyntheticAlumniProvisioningResponse(
                        request.accounts().size(), created, skipped, failed, notProcessed, List.copyOf(outcomes)));
    }

    private void registerOwnerMapping(SyntheticAlumni account, String normalizedEmail) {
        User owner = users.findByEmailIgnoreCase(normalizedEmail).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT,
                        "Provisioned Dataset V2 account could not be mapped to an owner"));
        ownerRegistry.registerOwner(expectedDatasetFingerprint,
                account.syntheticId(), normalizedEmail, owner.getId());
    }

    static String computeFingerprint(List<SyntheticAlumni> accounts) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            List<SyntheticAlumni> ordered = accounts.stream()
                    .sorted(Comparator.comparing(SyntheticAlumni::syntheticId)).toList();
            addField(digest, Integer.toString(ordered.size()));
            for (SyntheticAlumni account : ordered) {
                addField(digest, account.syntheticId());
                addField(digest, account.name());
                addField(digest, account.email());
                addField(digest, account.role());
                addField(digest, Boolean.toString(account.synthetic()));
                addField(digest, account.company());
                addField(digest, account.jobRole());
                addField(digest, account.bio());
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static void addField(MessageDigest digest, String value) {
        if (value == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "Dataset V2 source fields must all be present");
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((bytes.length + ":").getBytes(StandardCharsets.US_ASCII));
        digest.update(bytes);
    }

    private void validateExactSource(LocalTestSyntheticAlumniProvisioningRequest request) {
        if (request == null || request.accounts() == null || request.accounts().size() != 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Exactly 50 Dataset V2 synthetic alumni are required");
        }
        if (request.accounts().stream().anyMatch(java.util.Objects::isNull)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dataset contains an invalid identity record");
        }
        if (request.accounts().stream().anyMatch(account -> account.syntheticId() == null
                || account.syntheticId().isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dataset contains an invalid synthetic identity");
        }
        String computed = computeFingerprint(request.accounts());
        if (!constantTimeFingerprintMatch(expectedDatasetFingerprint, request.datasetFingerprint())
                || !constantTimeFingerprintMatch(expectedDatasetFingerprint, computed)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dataset identities do not match the pinned Dataset V2 source");
        }
        Set<String> ids = new HashSet<>();
        Set<String> emails = new HashSet<>();
        for (SyntheticAlumni account : request.accounts()) {
            if (account == null || !account.synthetic() || account.syntheticId() == null
                    || account.name() == null || account.name().isBlank()
                    || account.email() == null || account.role() == null
                    || !"ALUMNI".equals(account.role())
                    || account.company() == null || account.jobRole() == null || account.bio() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Only complete synthetic ALUMNI source records are accepted");
            }
            String email = normalizeEmail(account.email());
            int separator = email.lastIndexOf('@');
            if (separator < 1 || !APPROVED_EMAIL_DOMAIN.equals(email.substring(separator + 1))) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Dataset email is outside the approved synthetic domain");
            }
            if (!ids.add(account.syntheticId()) || !emails.add(email)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Dataset contains duplicate identities");
            }
        }
    }

    private static boolean constantTimeFingerprintMatch(String expected, String supplied) {
        if (expected == null || supplied == null) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),
                supplied.toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

}
