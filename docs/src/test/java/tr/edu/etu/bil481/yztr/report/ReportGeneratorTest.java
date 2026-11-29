package tr.edu.etu.bil481.yztr.report;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;
import tr.edu.etu.bil481.yztr.core.PolicyResult;
import tr.edu.etu.bil481.yztr.core.ScanResult;
import tr.edu.etu.bil481.yztr.parser.JacksonParser;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportGeneratorTest {

    private final ReportGenerator generator = new ReportGenerator();

    @Test
    void generateJson_sameFindingsInDifferentOrders_producesByteForByteIdenticalOutput() throws Exception {
        PackageId npmPkg = new PackageId("npm", "cross-spawn", "7.0.3");
        PackageId pypiPkg = new PackageId("pypi", "requests", "2.31.0");
        PackageId mavenPkg = new PackageId("maven", "com.example:lib", "1.0.0");

        Finding f1 = new Finding("CVE-2024-21538", npmPkg, "VULNERABILITY", "HIGH", "ReDoS vulnerability");
        Finding f2 = new Finding("LIC-INCOMPATIBLE-GPL-3.0", npmPkg, "LICENSE", "HIGH", "GPL-3.0 copyleft violation");
        Finding f3 = new Finding("CVE-2023-32681", pypiPkg, "VULNERABILITY", "MEDIUM", "Proxy header leak");
        Finding f4 = new Finding("LIC-REVIEW", mavenPkg, "LICENSE", "MEDIUM", "Manual review required");
        Finding f5 = new Finding("CVE-2024-00001", npmPkg, "VULNERABILITY", "CRITICAL", "Earlier CVE on same package");

        Set<String> suppressedOrderA = new LinkedHashSet<>(List.of("CVE-2023-32681", "LIC-REVIEW"));
        Set<String> suppressedOrderB = new LinkedHashSet<>(List.of("LIC-REVIEW", "CVE-2023-32681"));

        PolicyResult orderA = new PolicyResult(List.of(f1, f2, f3, f4, f5), suppressedOrderA, 1);
        PolicyResult orderB = new PolicyResult(List.of(f3, f5, f4, f1, f2), suppressedOrderB, 1);
        PolicyResult orderC = new PolicyResult(List.of(f2, f4, f3, f5, f1), suppressedOrderA, 1);

        String jsonA = generator.generateJson(orderA);
        String jsonB = generator.generateJson(orderB);
        String jsonC = generator.generateJson(orderC);

        // Byte-for-byte determinism (NFR-4)
        assertArrayEquals(jsonA.getBytes(StandardCharsets.UTF_8), jsonB.getBytes(StandardCharsets.UTF_8));
        assertArrayEquals(jsonA.getBytes(StandardCharsets.UTF_8), jsonC.getBytes(StandardCharsets.UTF_8));

        // Verify sorting order: packageId -> category -> id
        JsonNode root = JacksonParser.parseJson(jsonA);
        assertTrue(root.path("blocked").asBoolean());
        assertEquals(1, root.path("exitCode").asInt());
        assertEquals(5, root.path("summary").path("totalFindings").asInt());
        assertEquals(3, root.path("summary").path("activeFindings").asInt());
        assertEquals(2, root.path("summary").path("suppressedFindings").asInt());

        JsonNode findingsNode = root.path("findings");
        assertEquals(5, findingsNode.size());
        // 1. maven:com.example:lib@1.0.0 | LICENSE | LIC-REVIEW (suppressed)
        assertEquals("LIC-REVIEW", findingsNode.get(0).path("id").asText());
        assertTrue(findingsNode.get(0).path("suppressed").asBoolean());
        // 2. npm:cross-spawn@7.0.3 | LICENSE | LIC-INCOMPATIBLE-GPL-3.0
        assertEquals("LIC-INCOMPATIBLE-GPL-3.0", findingsNode.get(1).path("id").asText());
        assertFalse(findingsNode.get(1).path("suppressed").asBoolean());
        // 3. npm:cross-spawn@7.0.3 | VULNERABILITY | CVE-2024-00001
        assertEquals("CVE-2024-00001", findingsNode.get(2).path("id").asText());
        // 4. npm:cross-spawn@7.0.3 | VULNERABILITY | CVE-2024-21538
        assertEquals("CVE-2024-21538", findingsNode.get(3).path("id").asText());
        // 5. pypi:requests@2.31.0 | VULNERABILITY | CVE-2023-32681 (suppressed)
        assertEquals("CVE-2023-32681", findingsNode.get(4).path("id").asText());
        assertTrue(findingsNode.get(4).path("suppressed").asBoolean());
    }

    @Test
    void generateMarkdown_includesHiddenMarkerActiveAndSuppressedTables() {
        PackageId npmPkg = new PackageId("npm", "cross-spawn", "7.0.3");
        PackageId gplPkg = new PackageId("npm", "gpl-lib", "1.0.0");

        Finding active = new Finding("LIC-INCOMPATIBLE-GPL-3.0", gplPkg, "LICENSE", "HIGH",
                "GPL-3.0 conflict | pipe\nnewline");
        Finding suppressed = new Finding("CVE-2024-21538", npmPkg, "VULNERABILITY", "HIGH",
                "Suppressed via yztr-policy.yml");

        PolicyResult result = new PolicyResult(List.of(active, suppressed), Set.of("CVE-2024-21538"), 1);
        String markdown = generator.generateMarkdown(result);

        // Must start with hidden marker for in-place GitHub PR comment updates (FR-8.1)
        assertTrue(markdown.startsWith(ReportGenerator.PR_COMMENT_MARKER + "\n"));
        assertTrue(markdown.contains("`BLOCKED`"));
        assertTrue(markdown.contains("**Total Findings:** 2 | **Active:** 1 | **Suppressed:** 1"));

        // Active section
        assertTrue(markdown.contains("### Active Findings"));
        assertTrue(markdown.contains("| ACTIVE | HIGH | LICENSE | `npm:gpl-lib@1.0.0` | `LIC-INCOMPATIBLE-GPL-3.0` | GPL-3.0 conflict \\| pipe newline |"));

        // Suppressed section
        assertTrue(markdown.contains("### Suppressed Findings"));
        assertTrue(markdown.contains("| SUPPRESSED | HIGH | VULNERABILITY | `npm:cross-spawn@7.0.3` | `CVE-2024-21538` | Suppressed via yztr-policy.yml |"));
    }

    @Test
    void generateMarkdown_passedAndWarningStatesAndEmptyFindings() {
        PolicyResult passed = new PolicyResult(List.of(), Set.of(), 0);
        String passedMd = generator.generateMarkdown(passed);
        assertTrue(passedMd.startsWith(ReportGenerator.PR_COMMENT_MARKER + "\n"));
        assertTrue(passedMd.contains("`PASSED`"));
        assertTrue(passedMd.contains("No active supply chain risk findings detected."));
        assertFalse(passedMd.contains("### Suppressed Findings"));

        Finding warnFinding = new Finding("LIC-REVIEW", new PackageId("pypi", "pkg", "1.0"), "LICENSE", "MEDIUM", "Review needed");
        PolicyResult warnResult = new PolicyResult(List.of(warnFinding), Set.of(), 0);
        String warnMd = generator.generateMarkdown(warnResult);
        assertTrue(warnMd.contains("`PASSED WITH WARNINGS`"));
        assertTrue(warnMd.contains("| ACTIVE | MEDIUM | LICENSE |"));
    }

    @Test
    void generateScanResult_bundlesPolicyJsonAndMarkdown() {
        Finding finding = new Finding("LIC-UNKNOWN", new PackageId("npm", "foo", "1.0.0"), "UNKNOWN", "MEDIUM", "");
        PolicyResult policyResult = new PolicyResult(List.of(finding), Set.of(), 0);

        ScanResult scanResult = generator.generateScanResult(policyResult);
        assertEquals(policyResult, scanResult.policyResult());
        assertEquals(generator.generateJson(policyResult), scanResult.jsonReport());
        assertEquals(generator.generateMarkdown(policyResult), scanResult.markdownReport());
    }

    @Test
    void nullPolicyResult_throwsNullPointerException() {
        assertThrows(NullPointerException.class, () -> generator.generateJson(null));
        assertThrows(NullPointerException.class, () -> generator.generateMarkdown(null));
        assertThrows(NullPointerException.class, () -> generator.generateScanResult(null));
    }
}
