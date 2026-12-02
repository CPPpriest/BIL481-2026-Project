package tr.edu.etu.bil481.yztr.report;

import org.junit.jupiter.api.Test;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;
import tr.edu.etu.bil481.yztr.core.PolicyResult;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportGeneratorTest {

    @Test
    void generateJson_isByteForByteDeterministicRegardlessOfInputOrder() {
        ReportGenerator generator = new ReportGenerator();

        Finding f1 = new Finding("CVE-2024-21538", new PackageId("npm", "cross-spawn", "7.0.3"), "VULNERABILITY", "HIGH", "ReDoS");
        Finding f2 = new Finding("TYPOSQUAT-reqeusts", new PackageId("PyPI", "reqeusts", "2.31.0"), "TYPOSQUATTING", "CRITICAL", "Similar to requests");

        PolicyResult orderA = new PolicyResult(List.of(f1, f2), Set.of("CVE-2024-21538"), 1);
        PolicyResult orderB = new PolicyResult(List.of(f2, f1), Set.of("CVE-2024-21538"), 1);

        String jsonA = generator.generateJson(orderA);
        String jsonB = generator.generateJson(orderB);

        assertEquals(jsonA, jsonB);
        assertTrue(jsonA.contains("\"blocked\" : true"));
        assertTrue(jsonA.contains("\"suppressed\" : 1"));
        assertTrue(jsonA.contains("\"active\" : 1"));
    }

    @Test
    void generateMarkdown_includesIdempotentMarkerStatusesAndCleanEmptyMessage() {
        ReportGenerator generator = new ReportGenerator();

        PolicyResult cleanResult = new PolicyResult(List.of(), Set.of(), 0);
        String cleanMd = generator.generateMarkdown(cleanResult);
        assertTrue(cleanMd.startsWith(ReportGenerator.MARKDOWN_MARKER));
        assertTrue(cleanMd.contains("PASSED (Exit Code 0)"));
        assertTrue(cleanMd.contains("No supply chain risks detected"));

        Finding suppressed = new Finding("CVE-2024-21538", new PackageId("npm", "cross-spawn", "7.0.3"), "VULNERABILITY", "HIGH", "Pipe | test");
        Finding active = new Finding("LIC-INCOMPATIBLE-GPL-3.0", new PackageId("npm", "gpl-pkg", "1.0.0"), "LICENSE", "HIGH", "Copyleft");
        PolicyResult blocked = new PolicyResult(List.of(suppressed, active), Set.of("CVE-2024-21538"), 1);

        String blockedMd = generator.generateMarkdown(blocked);
        assertTrue(blockedMd.startsWith(ReportGenerator.MARKDOWN_MARKER));
        assertTrue(blockedMd.contains("BLOCKED (Exit Code 1)"));
        assertTrue(blockedMd.contains("| SUPPRESSED |"));
        assertTrue(blockedMd.contains("| ACTIVE |"));
        assertTrue(blockedMd.contains("Pipe \\| test"));
    }
}