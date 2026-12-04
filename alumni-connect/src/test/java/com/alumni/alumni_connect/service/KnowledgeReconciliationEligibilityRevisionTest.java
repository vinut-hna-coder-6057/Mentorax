package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.VerifyOtpRequest;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.AlumniProfileRepository;
import com.alumni.alumni_connect.repository.UserRepository;
import com.alumni.alumni_connect.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class KnowledgeReconciliationEligibilityRevisionTest {
    @Test
    void administratorAlumniApprovalAdvancesRevision() {
        UserRepository users = mock(UserRepository.class);
        AlumniProfileRepository profiles = mock(AlumniProfileRepository.class);
        KnowledgeReconciliationRevisionService revision = mock(KnowledgeReconciliationRevisionService.class);
        User alumnus = new User("Synthetic", "alumni@example.test", "hash", "ALUMNI", "PENDING");
        ReflectionTestUtils.setField(alumnus, "id", 12L);
        when(users.findById(12L)).thenReturn(Optional.of(alumnus));
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        when(profiles.findById(12L)).thenReturn(Optional.empty());

        AuthService auth = new AuthService(users, new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder(),
                mock(JwtUtil.class), profiles, mock(SignupTransactionService.class));
        ReflectionTestUtils.setField(auth, "reconciliationRevision", revision);

        User approved = auth.approveUser(12L);

        assertTrue("APPROVED".equals(approved.getStatus()));
        verify(revision).advanceForRelevantMutation();
        verify(profiles).save(any(com.alumni.alumni_connect.entity.AlumniProfile.class));
    }

    @Test
    void alumniEmailVerificationAdvancesRevision() {
        UserRepository users = mock(UserRepository.class);
        OtpService otp = mock(OtpService.class);
        EmailOutboxService outbox = mock(EmailOutboxService.class);
        KnowledgeReconciliationRevisionService revision = mock(KnowledgeReconciliationRevisionService.class);
        User alumnus = new User("Synthetic", "alumni@example.test", "hash", "ALUMNI", "APPROVED");
        alumnus.setEmailVerified(false);
        when(users.findByEmailIgnoreCase("alumni@example.test")).thenReturn(Optional.of(alumnus));
        when(otp.verifyOtp("alumni@example.test", "123456", "EMAIL_VERIFICATION")).thenReturn(true);
        when(users.save(any(User.class))).thenAnswer(call -> call.getArgument(0));
        EmailVerificationService verification = new EmailVerificationService(users, otp, outbox);
        ReflectionTestUtils.setField(verification, "reconciliationRevision", revision);

        VerifyOtpRequest request = new VerifyOtpRequest();
        request.setEmail("alumni@example.test");
        request.setOtp("123456");
        verification.verify(request);

        assertTrue(alumnus.isEmailVerified());
        verify(revision).advanceForRelevantMutation();
    }
}
