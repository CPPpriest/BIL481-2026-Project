package tr.edu.etu.bil481.yztr.report;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PolicyResult;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Produces byte-for-byte deterministic JSON reports (NFR-4) and idempotent GitHub PR
 * Markdown summaries starting with {@code <!-- yztr-report -->} (FR-8.1).
 */
public class ReportGenerator {

    public static final String MARKDOWN_MARKER = "<!-- yztr-report -->";

    private static final Comparator<Finding> DETERMINISTIC_ORDER = Comparator
            .comparing((Finding f) -> f.packageId().ecosystem())
            .thenComparing(f -> f.packageId().name())
            .thenComparing(f -> f.packageId().version())
            .thenComparing(Finding::category)
            .thenComparing(Finding::id)
            .thenComparing(Finding::severity)
            .thenComparing(Finding::message);

    private final ObjectMapper objectMapper;

    public ReportGenerator() {
        this.objectMapper = new ObjectMapper()
                .enable(SerializationFeature.INDENT_OUTPUT)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);
    }

    public String generateJson(PolicyResult policyResult) {
        Objects.requireNonNull(policyResult, "policyResult must not be null");
        List<Finding> sorted = sortFindings(policyResult.evaluatedFindings());

        long suppressedCount = sorted.stream().filter(policyResult::isSuppressed).count();
        long activeCount = sorted.size() - suppressedCount;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("active", activeCount);
        summary.put("suppressed", suppressedCount);
        summary.put("total", sorted.size());

        var findingRows = sorted.stream().map(f -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("category", f.category());
            row.put("ecosystem", f.packageId().ecosystem());
            row.put("id", f.id());
            row.put("message", f.message());
            row.put("package", f.packageId().name());
            row.put("severity", f.severity());
            row.put("suppressed", policyResult.isSuppressed(f));
            row.put("version", f.packageId().version());
            return row;
        }).toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("blocked", policyResult.isBlocked());
        payload.put("exitCode", policyResult.exitCode());
        payload.put("findings", findingRows);
        payload.put("summary", summary);

        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Failed to serialize deterministic JSON report", e);
        }
    }

    public String generateMarkdown(PolicyResult policyResult) {
        Objects.requireNonNull(policyResult, "policyResult must not be null");
        List<Finding> sorted = sortFindings(policyResult.evaluatedFindings());

        long suppressedCount = sorted.stream().filter(policyResult::isSuppressed).count();
        long activeCount = sorted.size() - suppressedCount;

        StringBuilder sb = new StringBuilder();
        sb.append(MARKDOWN_MARKER).append("\n");
        sb.append("## yztr Supply Chain Risk Report\n\n");
        sb.append("**Status:** ")
                .append(policyResult.isBlocked() ? "BLOCKED (Exit Code 1)" : "PASSED (Exit Code 0)")
                .append(" | **Active Findings:** ").append(activeCount)
                .append(" | **Suppressed:** ").append(suppressedCount)
                .append("\n\n");

        if (sorted.isEmpty()) {
            sb.append("No supply chain risks detected in the analyzed dependency diff.\n");
            return sb.toString();
        }

        sb.append("| Status | Severity | Category | Package | Finding ID | Details |\n");
        sb.append("| :--- | :--- | :--- | :--- | :--- | :--- |\n");

        for (Finding f : sorted) {
            String status = policyResult.isSuppressed(f) ? "SUPPRESSED" : "ACTIVE";
            sb.append("| ").append(status)
                    .append(" | ").append(escapeMd(f.severity()))
                    .append(" | ").append(escapeMd(f.category()))
                    .append(" | `").append(escapeMd(f.packageId().getFullName())).append("`")
                    .append(" | `").append(escapeMd(f.id())).append("`")
                    .append(" | ").append(escapeMd(f.message()))
                    .append(" |\n");
        }

        return sb.toString();
    }

    private List<Finding> sortFindings(List<Finding> findings) {
        return findings.stream().sorted(DETERMINISTIC_ORDER).toList();
    }

    private String escapeMd(String value) {
        return value == null ? "" : value.replace("|", "\\|").replace("\n", " ");
    }
}