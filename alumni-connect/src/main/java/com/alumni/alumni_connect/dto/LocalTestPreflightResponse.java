package com.alumni.alumni_connect.dto;

import java.util.List;

public record LocalTestPreflightResponse(
        String profile,
        String host,
        int port,
        String schema,
        boolean tlsActive,
        boolean flywayEnabled,
        String flywayVersion,
        int appliedMigrations,
        int pendingMigrations,
        int totalDatabaseUsers,
        int totalDatasetAccounts,
        List<ExistingDatasetAccount> existingMatchingAccounts,
        List<String> notYetRegisteredEmails,
        List<UnexpectedExistingUser> unexpectedExistingUsers,
        List<String> duplicateDatasetEmails,
        List<String> identityMismatchEmails) {

    public record ExistingDatasetAccount(
            String email,
            String role,
            String status,
            boolean emailVerified,
            boolean identityMatches,
            boolean alumniProfileExists,
            String alumniApprovalStatus) { }

    public record UnexpectedExistingUser(long userId, String role, String status) { }
}
