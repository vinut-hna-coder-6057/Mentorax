package com.alumni.alumni_connect.dto;

import java.util.List;

/** Request used only by the local-test Dataset V2 provisioning route. */
public record LocalTestSyntheticAlumniProvisioningRequest(
        String datasetFingerprint,
        List<SyntheticAlumni> accounts) {

    @Override
    public String toString() {
        return "LocalTestSyntheticAlumniProvisioningRequest[datasetFingerprint=<redacted>, accountCount="
                + (accounts == null ? 0 : accounts.size()) + "]";
    }

    public record SyntheticAlumni(
            String syntheticId,
            String name,
            String email,
            String role,
            boolean synthetic,
            String company,
            String jobRole,
            String bio,
            String password) {

        @Override
        public String toString() {
            return "SyntheticAlumni[identity=<redacted>, password=<redacted>]";
        }
    }
}
