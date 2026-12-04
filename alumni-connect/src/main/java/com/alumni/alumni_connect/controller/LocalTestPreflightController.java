package com.alumni.alumni_connect.controller;

import com.alumni.alumni_connect.config.LocalTestDatabaseGuard;
import com.alumni.alumni_connect.config.LocalTestFlywayVersion;
import com.alumni.alumni_connect.dto.LocalTestPreflightRequest;
import com.alumni.alumni_connect.dto.LocalTestPreflightRequest.DatasetAccountIdentity;
import com.alumni.alumni_connect.dto.LocalTestPreflightResponse;
import com.alumni.alumni_connect.dto.LocalTestPreflightResponse.ExistingDatasetAccount;
import com.alumni.alumni_connect.dto.LocalTestPreflightResponse.UnexpectedExistingUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;

import javax.sql.DataSource;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Read-only, token-protected account and datasource preflight available only locally. */
@RestController
@Profile("local-test")
@RequestMapping("/__local-test")
public class LocalTestPreflightController {
    static final String TOKEN_HEADER = "X-Mentorax-Local-Verification";
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private final DataSource dataSource;
    private final Flyway flyway;
    private final Environment environment;
    private final String verificationToken;

    public LocalTestPreflightController(
            DataSource dataSource,
            Flyway flyway,
            Environment environment,
            @org.springframework.beans.factory.annotation.Value("${app.local-test-verification.token}")
            String verificationToken) {
        this.dataSource = dataSource;
        this.flyway = flyway;
        this.environment = environment;
        this.verificationToken = verificationToken;
    }

    @PostMapping("/preflight")
    public ResponseEntity<LocalTestPreflightResponse> preflight(
            @RequestHeader(name = TOKEN_HEADER, required = false) String suppliedToken,
            @RequestBody LocalTestPreflightRequest request,
            HttpServletRequest servletRequest) {
        if (!isLoopback(servletRequest.getRemoteAddr())) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Not found");
        }
        if (!constantTimeTokenMatch(verificationToken, suppliedToken)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Verification required");
        }
        Map<String, DatasetAccountIdentity> expectedAccounts = validateDataset(request);

        try (Connection connection = dataSource.getConnection()) {
            verifyActiveConfiguration(connection);

            String cipher;
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SHOW SESSION STATUS LIKE 'Ssl_cipher'")) {
                if (!result.next()) throw new IllegalStateException("Could not verify local database TLS");
                cipher = result.getString(2);
            }
            if (cipher == null || cipher.isBlank()) {
                throw new IllegalStateException("The local database connection is not using TLS");
            }

            flyway.validate();
            MigrationInfo current = flyway.info().current();
            if (!LocalTestFlywayVersion.isCurrent(current)) {
                throw new IllegalStateException("Local test database migrations are not at the required version");
            }
            int pendingMigrations = flyway.info().pending().length;
            int appliedMigrations = flyway.info().applied().length;
            if (pendingMigrations != 0) {
                throw new IllegalStateException("Local test database has pending migrations");
            }

            List<ExistingDatasetAccount> matching = new ArrayList<>();
            List<UnexpectedExistingUser> unexpected = new ArrayList<>();
            Set<String> seenEmails = new HashSet<>();
            List<String> identityMismatches = new ArrayList<>();
            int totalUsers = 0;
            try (Statement statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery(
                         "SELECT u.id,u.name,u.email,u.role,u.status,u.email_verified,"
                                 + "u.company,u.job_role,u.bio,ap.user_id AS alumni_profile_user_id,"
                                 + "ap.approval_status,ap.company AS profile_company,"
                                 + "ap.job_title AS profile_job_title,ap.bio AS profile_bio "
                                 + "FROM users u LEFT JOIN alumni_profiles ap ON ap.user_id=u.id ORDER BY u.id")) {
                while (rows.next()) {
                    totalUsers++;
                    long id = rows.getLong("id");
                    String name = rows.getString("name");
                    String email = normalizeEmail(rows.getString("email"));
                    String role = rows.getString("role");
                    String status = rows.getString("status");
                    DatasetAccountIdentity expected = expectedAccounts.get(email);
                    if (expected == null) {
                        unexpected.add(new UnexpectedExistingUser(id, role, status));
                        continue;
                    }
                    seenEmails.add(email);
                    boolean identityMatches = expected.name().trim().equals(name == null ? "" : name.trim())
                            && "ALUMNI".equalsIgnoreCase(role)
                            && matchesOptional(expected.company(), rows.getString("company"))
                            && matchesOptional(expected.jobRole(), rows.getString("job_role"))
                            && matchesOptional(expected.bio(), rows.getString("bio"))
                            && matchesOptional(expected.company(), rows.getString("profile_company"))
                            && matchesOptional(expected.jobRole(), rows.getString("profile_job_title"))
                            && matchesOptional(expected.bio(), rows.getString("profile_bio"));
                    if (!identityMatches) identityMismatches.add(email);
                    boolean profileExists = rows.getObject("alumni_profile_user_id") != null;
                    matching.add(new ExistingDatasetAccount(
                            email, role, status, rows.getBoolean("email_verified"), identityMatches,
                            profileExists, rows.getString("approval_status")));
                }
            }

            List<String> missing = expectedAccounts.keySet().stream()
                    .filter(email -> !seenEmails.contains(email))
                    .sorted()
                    .toList();
            List<String> duplicateEmails = findDuplicates(request.datasetAccounts());
            LocalTestPreflightResponse response = new LocalTestPreflightResponse(
                    "local-test", "127.0.0.1", 3309, "mentorax_test", true, true,
                    current.getVersion().getVersion(), appliedMigrations, pendingMigrations,
                    totalUsers, expectedAccounts.size(), List.copyOf(matching), missing,
                    List.copyOf(unexpected), duplicateEmails, List.copyOf(identityMismatches));
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(response);
        } catch (ResponseStatusException | IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            // Never expose JDBC exception text, which may contain connection details.
            throw new IllegalStateException("Local test database preflight failed", exception);
        }
    }

    static boolean constantTimeTokenMatch(String configured, String supplied) {
        if (configured == null || supplied == null) return false;
        return MessageDigest.isEqual(
                configured.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8));
    }

    private void verifyActiveConfiguration(Connection connection) throws Exception {
        if (!environment.acceptsProfiles(org.springframework.core.env.Profiles.of("local-test"))) {
            throw new IllegalStateException("Local test profile is not active");
        }
        LocalTestDatabaseGuard.validate(environment);
        String actualUrl = connection.getMetaData().getURL();
        if (!LocalTestDatabaseGuard.EXPECTED_URL.equals(actualUrl)
                || !"mentorax_test".equals(connection.getCatalog())) {
            throw new IllegalStateException("Active JDBC connection is outside the pinned local test database");
        }
        if (!Boolean.parseBoolean(environment.getProperty("spring.flyway.enabled", "false"))) {
            throw new IllegalStateException("Flyway is not enabled for the local test database");
        }
    }

    static Map<String, DatasetAccountIdentity> validateDataset(LocalTestPreflightRequest request) {
        if (request == null || request.datasetAccounts() == null || request.datasetAccounts().size() != 50) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Exactly 50 dataset identities are required");
        }
        Map<String, DatasetAccountIdentity> accounts = new HashMap<>();
        Set<String> ids = new HashSet<>();
        for (DatasetAccountIdentity account : request.datasetAccounts()) {
            if (account == null || !account.synthetic() || account.syntheticId() == null
                    || account.syntheticId().isBlank() || account.name() == null || account.name().isBlank()
                    || account.email() == null || !EMAIL.matcher(account.email().trim()).matches()
                    || !"ALUMNI".equals(account.role())) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dataset identity validation failed");
            }
            String id = account.syntheticId().trim();
            String email = normalizeEmail(account.email());
            if (!ids.add(id) || accounts.putIfAbsent(email, account) != null) {
                // Report duplicates in the read-only result; never permit ambiguous identities.
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Dataset contains duplicate identities");
            }
        }
        return accounts;
    }

    private static List<String> findDuplicates(List<DatasetAccountIdentity> accounts) {
        Map<String, Integer> counts = new HashMap<>();
        for (DatasetAccountIdentity account : accounts) {
            counts.merge(normalizeEmail(account.email()), 1, Integer::sum);
        }
        return counts.entrySet().stream().filter(entry -> entry.getValue() > 1)
                .map(Map.Entry::getKey).sorted().toList();
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean matchesOptional(String expected, String actual) {
        return expected == null || expected.equals(actual);
    }

    static boolean isLoopback(String address) {
        try {
            return address != null && InetAddress.getByName(address).isLoopbackAddress();
        } catch (Exception ignored) {
            return false;
        }
    }
}
