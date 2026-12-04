package com.alumni.alumni_connect.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;

import java.util.Arrays;

/** Fails closed if the explicitly selected local-test profile is redirected. */
public final class LocalTestDatabaseGuard implements EnvironmentPostProcessor, Ordered {
    public static final String EXPECTED_URL =
            "jdbc:mysql://127.0.0.1:3309/mentorax_test?sslMode=VERIFY_IDENTITY";
    static final String EXPECTED_USERNAME = "mentorax_test_app";
    static final String VERIFICATION_TOKEN_PROPERTY = "app.local-test-verification.token";
    static final String PROVISIONING_TOKEN_PROPERTY = "app.local-test-provisioning.token";
    public static final String EXPECTED_DATASET_FINGERPRINT =
            "cbf96aa9649c823c7c11db2c5512f47420ec50199cf5dbb97a5bf0d62832afdd";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (Arrays.asList(environment.getActiveProfiles()).contains("local-test")) {
            validate(environment);
        }
    }

    public static void validate(org.springframework.core.env.Environment environment) {
        if (!EXPECTED_URL.equals(environment.getProperty("spring.datasource.url"))) {
            throw new IllegalStateException(
                    "The local-test profile requires its pinned loopback mentorax_test datasource with VERIFY_IDENTITY");
        }
        if (!EXPECTED_USERNAME.equals(environment.getProperty("spring.datasource.username"))) {
            throw new IllegalStateException("The local-test profile requires its dedicated test database user");
        }
        if (!"127.0.0.1".equals(environment.getProperty("server.address"))) {
            throw new IllegalStateException("The local-test backend must bind exclusively to IPv4 loopback");
        }
        if (isBlank(environment.getProperty("spring.datasource.password"))) {
            throw new IllegalStateException("DB_PASSWORD is required by the local-test profile");
        }
        if (isBlank(environment.getProperty("DB_CA_PEM_PATH"))) {
            throw new IllegalStateException("DB_CA_PEM_PATH is required by the local-test profile");
        }
        String verificationToken = environment.getProperty(VERIFICATION_TOKEN_PROPERTY);
        if (verificationToken == null || verificationToken.length() < 43) {
            throw new IllegalStateException("A strong local verification token is required by the local-test profile");
        }
        String provisioningToken = environment.getProperty(PROVISIONING_TOKEN_PROPERTY);
        if (isBlank(provisioningToken) || provisioningToken.length() < 43) {
            throw new IllegalStateException("A strong local provisioning token is required by the local-test profile");
        }
        if (!EXPECTED_DATASET_FINGERPRINT.equals(
                environment.getProperty("app.local-test.dataset-v2-fingerprint"))) {
            throw new IllegalStateException("The local-test profile requires the pinned Dataset V2 source fingerprint");
        }
        if (!"example.com".equalsIgnoreCase(
                environment.getProperty("app.local-test.synthetic-email-domain"))) {
            throw new IllegalStateException("The local-test profile requires the approved synthetic email domain");
        }
        if (!isBlank(environment.getProperty("spring.datasource.hikari.jdbc-url"))
                || !isBlank(environment.getProperty("spring.datasource.hikari.data-source-class-name"))
                || !isBlank(environment.getProperty("spring.datasource.jndi-name"))) {
            throw new IllegalStateException("The local-test profile does not allow datasource overrides");
        }
        if (!Boolean.parseBoolean(environment.getProperty("spring.flyway.enabled", "true"))) {
            throw new IllegalStateException("Flyway must remain enabled in the local-test profile");
        }
        if (!Boolean.parseBoolean(environment.getProperty("app.auth.email-verification-required", "false"))) {
            throw new IllegalStateException("Email verification must remain required in the local-test profile");
        }
        if (Boolean.parseBoolean(environment.getProperty("app.email-outbox.enabled", "true"))) {
            throw new IllegalStateException("Email delivery must remain disabled in the local-test profile");
        }
        if (environment.getProperty("spring.flyway.locations") != null) {
            throw new IllegalStateException("The local-test profile does not allow Flyway location overrides");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    @Override
    public int getOrder() {
        // MySqlTlsUrlPostProcessor runs at ORDER + 1 and loads the PEM into a
        // temporary PKCS12 before this guard validates the effective settings.
        return ConfigDataEnvironmentPostProcessor.ORDER + 2;
    }
}
