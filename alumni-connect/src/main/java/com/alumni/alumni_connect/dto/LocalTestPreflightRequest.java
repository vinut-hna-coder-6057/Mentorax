package com.alumni.alumni_connect.dto;

import java.util.List;

public record LocalTestPreflightRequest(List<DatasetAccountIdentity> datasetAccounts) {
    public record DatasetAccountIdentity(
            String syntheticId,
            String name,
            String email,
            String role,
            boolean synthetic,
            String company,
            String jobRole,
            String bio) {
        public DatasetAccountIdentity(String syntheticId, String name, String email,
                                      String role, boolean synthetic) {
            this(syntheticId, name, email, role, synthetic, null, null, null);
        }
    }
}
