
package com.alumni.alumni_connect.service;

import com.alumni.alumni_connect.dto.SignupRequest;
import com.alumni.alumni_connect.entity.AlumniProfile;
import com.alumni.alumni_connect.entity.StudentProfile;
import com.alumni.alumni_connect.entity.User;
import com.alumni.alumni_connect.repository.AlumniProfileRepository;
import com.alumni.alumni_connect.repository.StudentProfileRepository;
import com.alumni.alumni_connect.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class SignupTransactionService {

    private final UserRepository repository;
    private final PasswordEncoder encoder;
    private final StudentProfileRepository studentProfileRepository;
    private final AlumniProfileRepository alumniProfileRepository;
    private final OtpService otpService;
    private final EmailOutboxService emailOutboxService;
    private final Environment environment;
    private KnowledgeReconciliationRevisionService reconciliationRevision;
    @Value("${app.auth.email-verification-required:true}")
    private boolean emailVerificationRequired = true;

    @Autowired
    public SignupTransactionService(
            UserRepository repository,
            PasswordEncoder encoder,
            StudentProfileRepository studentProfileRepository,
            AlumniProfileRepository alumniProfileRepository,
            OtpService otpService,
            EmailOutboxService emailOutboxService,
            Environment environment
    ) {
        this.repository = repository;
        this.encoder = encoder;
        this.studentProfileRepository = studentProfileRepository;
        this.alumniProfileRepository = alumniProfileRepository;
        this.otpService = otpService;
        this.emailOutboxService = emailOutboxService;
        this.environment = environment;
    }

    @Autowired
    void setReconciliationRevision(KnowledgeReconciliationRevisionService revision) {
        this.reconciliationRevision = revision;
    }

    /** Keeps direct callers used by existing tests source compatible. */
    public SignupTransactionService(
            UserRepository repository,
            PasswordEncoder encoder,
            StudentProfileRepository studentProfileRepository,
            AlumniProfileRepository alumniProfileRepository,
            OtpService otpService,
            EmailOutboxService emailOutboxService) {
        this(repository, encoder, studentProfileRepository, alumniProfileRepository,
                otpService, emailOutboxService, null);
    }

    @Transactional
    public void createAccount(SignupRequest request) {
        createAccount(request, false);
    }

    /**
     * Explicit synthetic-alumni lifecycle for the isolated local-test profile only.
     * The ordinary signup path below remains verification-required and unchanged.
     */
    @Transactional
    public void createSyntheticAlumniForLocalTest(SignupRequest request) {
        if (environment == null || !environment.acceptsProfiles(Profiles.of("local-test"))) {
            throw new IllegalStateException("Synthetic alumni provisioning is available only in local-test");
        }
        com.alumni.alumni_connect.config.LocalTestDatabaseGuard.validate(environment);
        if (request == null || !"ALUMNI".equals(request.role())
                || request.email() == null
                || !request.email().toLowerCase(java.util.Locale.ROOT).endsWith("@example.com")) {
            throw new IllegalArgumentException("Only approved synthetic Dataset V2 alumni can be provisioned");
        }
        createAccount(request, true);
    }

    private void createAccount(SignupRequest request, boolean localSyntheticProvisioning) {
        User user = request.toUser();

        if (!"STUDENT".equalsIgnoreCase(user.getRole())
                && !"ALUMNI".equalsIgnoreCase(user.getRole())) {
            throw new IllegalArgumentException(
                    "Only STUDENT and ALUMNI self-registration is allowed"
            );
        }

        if (user.getPassword() == null
                || user.getPassword().length() < 8
                || user.getPassword().length() > 128) {
            throw new IllegalArgumentException(
                    "Password does not meet requirements"
            );
        }

        User existing = repository.findByEmailIgnoreCase(user.getEmail()).orElse(null);
        if (existing != null) {
            throw emailAlreadyExists();
        }

        user.setPassword(encoder.encode(user.getPassword()));
        // The temporary mode skips verification without claiming that the email was verified.
        user.setEmailVerified(localSyntheticProvisioning);
        user.setStatus(localSyntheticProvisioning
                ? "APPROVED"
                : (!emailVerificationRequired && "STUDENT".equalsIgnoreCase(user.getRole())
                    ? "APPROVED"
                    : "PENDING"));

        User savedUser = repository.save(user);
        if (reconciliationRevision != null) reconciliationRevision.advanceForRelevantMutation();

        if ("STUDENT".equalsIgnoreCase(savedUser.getRole())) {
            StudentProfile profile = new StudentProfile(savedUser);
            profile.copyLegacyFields(savedUser);
            studentProfileRepository.save(profile);
        } else {
            AlumniProfile profile = new AlumniProfile(savedUser);
            profile.copyLegacyFields(savedUser);
            if (localSyntheticProvisioning) {
                profile.setApprovalStatus("APPROVED");
                profile.setApprovedAt(java.time.LocalDateTime.now());
            }
            alumniProfileRepository.save(profile);
        }

        if (emailVerificationRequired && !localSyntheticProvisioning) {
            String otp = otpService.generateOtp(savedUser.getEmail(), "EMAIL_VERIFICATION");
            emailOutboxService.enqueueOtp(savedUser.getEmail(), "EMAIL_VERIFICATION", otp);
        }
    }

    private ResponseStatusException emailAlreadyExists() {
        return new ResponseStatusException(
                HttpStatus.CONFLICT,
                "Email already exists.");
    }
}
