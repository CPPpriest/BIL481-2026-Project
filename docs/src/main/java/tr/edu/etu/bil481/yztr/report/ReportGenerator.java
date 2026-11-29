package tr.edu.etu.bil481.yztr.report;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;
import tr.edu.etu.bil481.yztr.core.PolicyResult;
import tr.edu.etu.bil481.yztr.core.ScanResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Generates deterministic JSON reports (NFR-4) and GitHub Pull Request Markdown
 * comments (FR-8.1) from a {@link PolicyResult}.
 */
public class ReportGenerator {

    public static final String PR_COMMENT_MARKER = "<!-- yztr-report -->";

    private static final Comparator<String> NULL_SAFE_STR = Comparator.nullsFirst(String::compareTo);

    private static final Comparator<PackageId> PACKAGE_ID_COMPARATOR = Comparator.nullsFirst(
            Comparator.comparing(PackageId::ecosystem, NULL_SAFE_STR)
                    .thenComparing(PackageId::name, NULL_SAFE_STR)
                    .thenComparing(PackageId::version, NULL_SAFE_STR)
    );

    private static final Comparator<Finding> DETERMINISTIC_FINDING_COMPARATOR = Comparator.nullsFirst(
            Comparator.comparing(Finding::packageId, PACKAGE_ID_COMPARATOR)
                    .thenComparing(Finding::category, NULL_SAFE_STR)
                    .thenComparing(Finding::id, NULL_SAFE_STR)
                    .thenComparing(Finding::severity, NULL_SAFE_STR)
                    .thenComparing(Finding::message, NULL_SAFE_STR)
    );

    private final ObjectMapper objectMapper;
    private final DefaultPrettyPrinter prettyPrinter;

    public ReportGenerator() {
        this.objectMapper = JsonMapper.builder()
                .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
                .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();

        DefaultIndenter lfIndenter = new DefaultIndenter("  ", "\n");
        this.prettyPrinter = new DefaultPrettyPrinter();
        this.prettyPrinter.indentObjectsWith(lfIndenter);
        this.prettyPrinter.indentArraysWith(lfIndenter);
    }

    /**
     * Produces a complete {@link ScanResult} bundling both JSON and Markdown outputs.
     */
    public ScanResult generateScanResult(PolicyResult policyResult) {
        Objects.requireNonNull(policyResult, "PolicyResult must not be null");
        return new ScanResult(policyResult, generateJson(policyResult), generateMarkdown(policyResult));
    }

    /**
     * Generates a strictly deterministic JSON report (NFR-4).
     * Findings are sorted by {@code packageId}, {@code category}, {@code id} (with deterministic
     * tie-breakers), map keys are ordered alphabetically, and LF line endings are enforced so
     * identical inputs always produce byte-for-byte identical JSON regardless of input order or OS.
     */
    public String generateJson(PolicyResult policyResult) {
        Objects.requireNonNull(policyResult, "PolicyResult must not be null");

        List<Finding> sortedFindings = sortFindings(policyResult.evaluatedFindings());
        List<String> sortedSuppressedIds = policyResult.suppressedIds().stream()
                .sorted(NULL_SAFE_STR)
                .toList();

        List<Map<String, Object>> findingEntries = new ArrayList<>(sortedFindings.size());
        int suppressedCount = 0;
        for (Finding finding : sortedFindings) {
            boolean suppressed = policyResult.isSuppressed(finding);
            if (suppressed) {
                suppressedCount++;
            }
            findingEntries.add(toFindingMap(finding, suppressed));
        }

        int totalCount = sortedFindings.size();
        int activeCount = totalCount - suppressedCount;

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("activeFindings", activeCount);
        summary.put("suppressedFindings", suppressedCount);
        summary.put("totalFindings", totalCount);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("blocked", policyResult.isBlocked());
        root.put("exitCode", policyResult.exitCode());
        root.put("findings", findingEntries);
        root.put("summary", summary);
        root.put("suppressedIds", sortedSuppressedIds);

        try {
            return objectMapper.writer(prettyPrinter).writeValueAsString(root) + "\n";
        } catch (JsonProcessingException e) {
            throw new ReportGenerationException("Failed to serialize deterministic JSON report", e);
        }
    }

    /**
     * Generates a GitHub Pull Request Markdown comment (FR-8.1).
     * Always begins with the hidden {@code <!-- yztr-report -->} marker so CI can update
     * a single PR comment in place, and summarizes both active and suppressed findings.
     */
    public String generateMarkdown(PolicyResult policyResult) {
        Objects.requireNonNull(policyResult, "PolicyResult must not be null");

        List<Finding> sortedFindings = sortFindings(policyResult.evaluatedFindings());
        List<Finding> activeFindings = new ArrayList<>();
        List<Finding> suppressedFindings = new ArrayList<>();

        for (Finding finding : sortedFindings) {
            if (policyResult.isSuppressed(finding)) {
                suppressedFindings.add(finding);
            } else {
                activeFindings.add(finding);
            }
        }

        String statusLabel;
        if (policyResult.isBlocked()) {
            statusLabel = "BLOCKED";
        } else if (!activeFindings.isEmpty()) {
            statusLabel = "PASSED WITH WARNINGS";
        } else {
            statusLabel = "PASSED";
        }

        StringBuilder md = new StringBuilder();
        md.append(PR_COMMENT_MARKER).append('\n');
        md.append("## yztr Supply Chain Risk Report\n\n");
        md.append("- **Status:** `").append(statusLabel).append("` (Exit Code: `")
                .append(policyResult.exitCode()).append("`)\n");
        md.append("- **Total Findings:** ").append(sortedFindings.size())
                .append(" | **Active:** ").append(activeFindings.size())
                .append(" | **Suppressed:** ").append(suppressedFindings.size())
                .append("\n\n");

        md.append("### Active Findings\n\n");
        if (activeFindings.isEmpty()) {
            md.append("No active supply chain risk findings detected.\n");
        } else {
            appendFindingsTable(md, activeFindings, "ACTIVE");
        }

        if (!suppressedFindings.isEmpty()) {
            md.append("\n### Suppressed Findings\n\n");
            appendFindingsTable(md, suppressedFindings, "SUPPRESSED");
        }

        return md.toString();
    }

    private static List<Finding> sortFindings(List<Finding> findings) {
        List<Finding> copy = new ArrayList<>(findings);
        copy.sort(DETERMINISTIC_FINDING_COMPARATOR);
        return copy;
    }

    private static Map<String, Object> toFindingMap(Finding finding, boolean suppressed) {
        Map<String, Object> pkgMap = new LinkedHashMap<>();
        PackageId pkg = finding.packageId();
        if (pkg != null) {
            pkgMap.put("ecosystem", pkg.ecosystem());
            pkgMap.put("fullName", pkg.getFullName());
            pkgMap.put("name", pkg.name());
            pkgMap.put("version", pkg.version());
        }

        Map<String, Object> entry = new LinkedHashMap<>();
        entry.put("category", finding.category());
        entry.put("id", finding.id());
        entry.put("message", finding.message());
        entry.put("packageId", pkg != null ? pkgMap : null);
        entry.put("severity", finding.severity());
        entry.put("suppressed", suppressed);
        return entry;
    }

    private static void appendFindingsTable(StringBuilder md, List<Finding> findings, String statusText) {
        md.append("| Status | Severity | Category | Package | ID | Message |\n");
        md.append("| --- | --- | --- | --- | --- | --- |\n");
        for (Finding finding : findings) {
            String pkgText = finding.packageId() == null ? "-" : "`" + escapeCell(finding.packageId().getFullName()) + "`";
            md.append("| ").append(statusText)
                    .append(" | ").append(escapeCell(finding.severity()))
                    .append(" | ").append(escapeCell(finding.category()))
                    .append(" | ").append(pkgText)
                    .append(" | `").append(escapeCell(finding.id())).append('`')
                    .append(" | ").append(escapeCell(finding.message()))
                    .append(" |\n");
        }
    }

    private static String escapeCell(String value) {
        if (value == null || value.isEmpty()) {
            return "-";
        }
        return value.replace("|", "\\|")
                .replace("\r\n", " ")
                .replace("\n", " ")
                .replace("\r", " ")
                .trim();
    }

    public static class ReportGenerationException extends RuntimeException {
        public ReportGenerationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
