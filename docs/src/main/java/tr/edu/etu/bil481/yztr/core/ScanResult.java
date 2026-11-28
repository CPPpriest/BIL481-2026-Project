package tr.edu.etu.bil481.yztr.core;

import java.util.Objects;

/**
 * Complete output returned by ScanOrchestrator to CLI and GitHub Action entry points.
 */
public record ScanResult(
        PolicyResult policyResult,
        String jsonReport,
        String markdownReport) {

    public ScanResult {
        Objects.requireNonNull(policyResult, "policyResult must not be null");
        jsonReport = jsonReport == null ? "" : jsonReport;
        markdownReport = markdownReport == null ? "" : markdownReport;
    }
}