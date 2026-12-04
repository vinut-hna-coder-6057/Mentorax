package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.SignupRequest;
import com.alumni.alumni_connect.entity.AlumniProfile;
import com.alumni.alumni_connect.entity.StudentProfile;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.AlumniProfileRepository;
import com.alumni.alumni_connect.repository.StudentProfileRepository;
import com.alumni.alumni_connect.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.eq;

class LocalTestSyntheticAlumniSignupLifecycleTest {
    private UserRepository users;
    private StudentProfileRepository students;
    private AlumniProfileRepository alumni;
    private OtpService otp;
    private EmailOutboxService outbox;
    private BCryptPasswordEncoder encoder;
    private SignupTransactionService signup;

    @BeforeEach
    void setUp() {
        users = mock(UserRepository.class);
        students = mock(StudentProfileRepository.class);
        alumni = mock(AlumniProfileRepository.class);
        otp = mock(OtpService.class);
        outbox = mock(EmailOutboxService.class);
        encoder = new BCryptPasswordEncoder();
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        signup = new SignupTransactionService(users, encoder, students, alumni, otp, outbox,
                validLocalEnvironment());
    }

    @Test
    void localSyntheticAlumniUsesHashedPasswordAndApprovedVerifiedProfileWithoutOtp() {
        signup.createSyntheticAlumniForLocalTest(request("ALUMNI", "synthetic@example.com"));

        var user = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(users).save(user.capture());
        assertEquals("ALUMNI", user.getValue().getRole());
        assertEquals("APPROVED", user.getValue().getStatus());
        assertTrue(user.getValue().isEmailVerified());
        assertTrue(encoder.matches("FixtureFreshPassword123", user.getValue().getPassword()));
        assertFalse("FixtureFreshPassword123".equals(user.getValue().getPassword()));
        var profile = org.mockito.ArgumentCaptor.forClass(AlumniProfile.class);
        verify(alumni).save(profile.capture());
        assertEquals("APPROVED", profile.getValue().getApprovalStatus());
        assertNotNull(profile.getValue().getApprovedAt());
        assertEquals(null, profile.getValue().getApprovedBy());
        verify(students, never()).save(any(StudentProfile.class));
        verify(otp, never()).generateOtp(anyString(), anyString());
        verify(outbox, never()).enqueueOtp(anyString(), anyString(), anyString());
    }

    @Test
    void localSyntheticSignupAdvancesTheReconciliationRevision() {
        KnowledgeReconciliationRevisionService revision = mock(KnowledgeReconciliationRevisionService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(signup, "reconciliationRevision", revision);

        signup.createSyntheticAlumniForLocalTest(request("ALUMNI", "synthetic@example.com"));

        verify(revision).advanceForRelevantMutation();
    }

    @Test
    void provisioningMethodRejectsNonLocalProfileRoleAndEmailDomain() {
        MockEnvironment productionEnvironment = new MockEnvironment();
        productionEnvironment.setActiveProfiles("production");
        SignupTransactionService production = new SignupTransactionService(
                users, encoder, students, alumni, otp, outbox, productionEnvironment);
        assertThrows(IllegalStateException.class,
                () -> production.createSyntheticAlumniForLocalTest(
                        request("ALUMNI", "synthetic@example.com")));

        assertThrows(IllegalArgumentException.class,
                () -> signup.createSyntheticAlumniForLocalTest(
                        request("STUDENT", "synthetic@example.com")));
        assertThrows(IllegalArgumentException.class,
                () -> signup.createSyntheticAlumniForLocalTest(
                        request("ALUMNI", "real-person@outside.test")));
        verify(users, never()).save(any(User.class));
        verify(alumni, never()).save(any(AlumniProfile.class));
    }

    @Test
    void duplicateDatasetEmailIsRejectedAndNeverOverwritten() {
        User existing = new User();
        existing.setEmail("synthetic@example.com");
        existing.setPassword("existing-hash");
        when(users.findByEmailIgnoreCase("synthetic@example.com")).thenReturn(Optional.of(existing));

        assertThrows(ResponseStatusException.class,
                () -> signup.createSyntheticAlumniForLocalTest(
                        request("ALUMNI", "synthetic@example.com")));
        verify(users, never()).save(any(User.class));
        verify(alumni, never()).save(any(AlumniProfile.class));
    }

    @Test
    void ordinaryProductionSignupStillRequiresOtpAndLeavesAlumniPending() {
        SignupTransactionService production = new SignupTransactionService(
                users, encoder, students, alumni, otp, outbox);
        when(otp.generateOtp("ordinary@example.com", "EMAIL_VERIFICATION")).thenReturn("654321");

        production.createAccount(request("ALUMNI", "ordinary@example.com"));

        var user = org.mockito.ArgumentCaptor.forClass(User.class);
        verify(users).save(user.capture());
        assertEquals("PENDING", user.getValue().getStatus());
        assertFalse(user.getValue().isEmailVerified());
        verify(otp).generateOtp("ordinary@example.com", "EMAIL_VERIFICATION");
        verify(outbox).enqueueOtp(eq("ordinary@example.com"), eq("EMAIL_VERIFICATION"), eq("654321"));
    }

    private static MockEnvironment validLocalEnvironment() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("local-test");
        return environment
                .withProperty("spring.datasource.url",
                        "jdbc:mysql://127.0.0.1:3309/mentorax_test?sslMode=VERIFY_IDENTITY")
                .withProperty("spring.datasource.username", "mentorax_test_app")
                .withProperty("spring.datasource.password", "local-only-test-value")
                .withProperty("server.address", "127.0.0.1")
                .withProperty("DB_CA_PEM_PATH", "local_test_data/mysql-tls/ca.pem")
                .withProperty("app.local-test-verification.token",
                        "local-verification-token-fixture-value-0123456789")
                .withProperty("app.local-test-provisioning.token",
                        "local-provisioning-token-fixture-value-0123456789")
                .withProperty("app.local-test.dataset-v2-fingerprint",
                        "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd")
                .withProperty("app.local-test.synthetic-email-domain", "example.com")
                .withProperty("app.auth.email-verification-required", "true")
                .withProperty("app.email-outbox.enabled", "false")
                .withProperty("spring.flyway.enabled", "true");
    }

    private static SignupRequest request(String role, String email) {
        return new SignupRequest("Synthetic Test User", email, "FixtureFreshPassword123", role,
                null, null, null, null, null, "Synthetic fixture biography", null,
                "Example", "Engineer", null, null, null, null, null);
    }
}
