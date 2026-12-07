package com.alumni.alumni_connect.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;

final class Phase3CandidateDataset {
    private static final String CANDIDATE_PATH_PROPERTY = "phase3.candidate.path";
    private static final String CLASSPATH_RESOURCE =
            "/knowledge/contributions_v2_candidate.synthetic.json";

    private Phase3CandidateDataset() {}

    static JsonNode read(ObjectMapper mapper) throws IOException {
        String configuredPath = System.getProperty(CANDIDATE_PATH_PROPERTY);
        if (configuredPath != null) {
            if (configuredPath.isBlank()) {
                throw new IOException("System property phase3.candidate.path must not be blank");
            }

            Path candidatePath;
            try {
                candidatePath = Path.of(configuredPath);
            } catch (InvalidPathException failure) {
                throw new IOException("System property phase3.candidate.path is not a valid path", failure);
            }
            if (!Files.isRegularFile(candidatePath)) {
                throw new FileNotFoundException(
                        "Configured synthetic candidate file from phase3.candidate.path was not found");
            }
            return mapper.readTree(candidatePath.toFile());
        }

        try (InputStream candidate = Phase3CandidateDataset.class.getResourceAsStream(CLASSPATH_RESOURCE)) {
            if (candidate == null) {
                throw new FileNotFoundException(
                        "Synthetic candidate fixture is missing from the test classpath: " + CLASSPATH_RESOURCE);
            }
            return mapper.readTree(candidate);
        }
    }
}
