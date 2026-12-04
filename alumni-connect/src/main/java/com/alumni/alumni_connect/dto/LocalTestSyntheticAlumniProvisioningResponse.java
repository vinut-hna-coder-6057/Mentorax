package com.alumni.alumni_connect.dto;

import java.util.List;

public record LocalTestSyntheticAlumniProvisioningResponse(
        int requested,
        int created,
        int skippedExisting,
        int failed,
        int notProcessed,
        List<Outcome> outcomes) {

    public record Outcome(int datasetIndex, String syntheticId, String result, String failureType) { }
}
