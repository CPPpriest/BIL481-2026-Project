package tr.edu.etu.bil481.yztr.core;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoreModelsTest {

    @Test
    void changeType_containsAllFiveDiffStates() {
        assertEquals(5, ChangeType.values().length);
        assertEquals(ChangeType.ADDED, ChangeType.valueOf("ADDED"));
        assertEquals(ChangeType.REMOVED, ChangeType.valueOf("REMOVED"));
        assertEquals(ChangeType.UPGRADED, ChangeType.valueOf("UPGRADED"));
        assertEquals(ChangeType.DOWNGRADED, ChangeType.valueOf("DOWNGRADED"));
        assertEquals(ChangeType.UNCHANGED, ChangeType.valueOf("UNCHANGED"));
    }

    @Test
    void finding_exposesAllFiveImmutableFields() {
        PackageId pkg = new PackageId("npm", "cross-spawn", "7.0.3");
        Finding finding = new Finding("CVE-2024-21538", pkg, "VULNERABILITY", "HIGH", "ReDoS vulnerability");

        assertEquals("CVE-2024-21538", finding.id());
        assertEquals(pkg, finding.packageId());
        assertEquals("VULNERABILITY", finding.category());
        assertEquals("HIGH", finding.severity());
        assertEquals("ReDoS vulnerability", finding.message());
    }

    @Test
    void suppressionRule_normalizesOptionalFieldsAndEvaluatesExpiry() {
        LocalDate expiry = LocalDate.of(2026, 12, 31);
        SuppressionRule trimmed = new SuppressionRule("CVE-2024-21538", " cross-spawn ", expiry, " accepted risk ");
        assertEquals("cross-spawn", trimmed.packageName());
        assertEquals("accepted risk", trimmed.reason());

        SuppressionRule defaults = new SuppressionRule("CVE-2024-21538", null, expiry, null);
        assertEquals("", defaults.packageName());
        assertEquals("", defaults.reason());

        assertTrue(defaults.isActive(LocalDate.of(2026, 12, 30)));
        assertTrue(defaults.isActive(expiry));
        assertFalse(defaults.isActive(LocalDate.of(2027, 1, 1)));

        assertThrows(NullPointerException.class, () -> defaults.isActive(null));
        assertThrows(NullPointerException.class, () -> new SuppressionRule(null, "pkg", expiry, "reason"));
        assertThrows(NullPointerException.class, () -> new SuppressionRule("ID-1", "pkg", null, "reason"));
    }

    @Test
    void policyConfig_appliesDefaultsAndDefensiveCopiesSuppressions() {
        PolicyConfig withDefaults = new PolicyConfig(
                "LicenseRef-Proprietary", "DISTRIBUTED_BINARY", null, null, 2.0, null);
        assertEquals("HIGH", withDefaults.blockThreshold());
        assertEquals("MEDIUM", withDefaults.warnThreshold());
        assertTrue(withDefaults.suppressions().isEmpty());

        List<SuppressionRule> mutableRules = new ArrayList<>();
        SuppressionRule rule = new SuppressionRule("GHSA-1234", "lodash", LocalDate.of(2026, 12, 15), "temp");
        mutableRules.add(rule);

        PolicyConfig custom = new PolicyConfig(
                "MIT", "INTERNAL", "CRITICAL", "LOW", 1.0, mutableRules);
        mutableRules.clear();

        assertEquals("CRITICAL", custom.blockThreshold());
        assertEquals("LOW", custom.warnThreshold());
        assertEquals(1, custom.suppressions().size());
        assertThrows(UnsupportedOperationException.class, () -> custom.suppressions().add(rule));

        assertThrows(NullPointerException.class,
                () -> new PolicyConfig(null, "INTERNAL", "HIGH", "MEDIUM", 2.0, List.of()));
        assertThrows(NullPointerException.class,
                () -> new PolicyConfig("MIT", null, "HIGH", "MEDIUM", 2.0, List.of()));
    }

    @Test
    void policyResult_handlesNullCollectionsSuppressionLookupAndExitCode() {
        PolicyResult emptyPass = new PolicyResult(null, null, 0);
        assertTrue(emptyPass.evaluatedFindings().isEmpty());
        assertTrue(emptyPass.suppressedIds().isEmpty());
        assertFalse(emptyPass.isBlocked());
        assertFalse(emptyPass.isSuppressed(null));

        PackageId pkg = new PackageId("npm", "cross-spawn", "7.0.3");
        Finding suppressedFinding = new Finding("CVE-2024-21538", pkg, "VULNERABILITY", "HIGH", "ReDoS");
        Finding activeFinding = new Finding("LIC-GPL-3.0", pkg, "LICENSE", "HIGH", "Copyleft violation");

        List<Finding> findings = new ArrayList<>(List.of(suppressedFinding, activeFinding));
        Set<String> suppressedIds = new HashSet<>(Set.of("CVE-2024-21538"));

        PolicyResult blocked = new PolicyResult(findings, suppressedIds, 1);
        findings.clear();
        suppressedIds.clear();

        assertEquals(2, blocked.evaluatedFindings().size());
        assertTrue(blocked.isBlocked());
        assertTrue(blocked.isSuppressed(suppressedFinding));
        assertFalse(blocked.isSuppressed(activeFinding));
        assertFalse(blocked.isSuppressed(null));

        PolicyResult toolError = new PolicyResult(List.of(), Set.of(), 2);
        assertFalse(toolError.isBlocked());
    }

    @Test
    void scanResult_normalizesNullReportsAndRejectsNullPolicyResult() {
        PolicyResult policyResult = new PolicyResult(List.of(), Set.of(), 0);

        ScanResult withNullReports = new ScanResult(policyResult, null, null);
        assertEquals(policyResult, withNullReports.policyResult());
        assertEquals("", withNullReports.jsonReport());
        assertEquals("", withNullReports.markdownReport());

        ScanResult populated = new ScanResult(policyResult, "{\"findings\":[]}", "<!-- yztr-report -->\nOK");
        assertEquals("{\"findings\":[]}", populated.jsonReport());
        assertEquals("<!-- yztr-report -->\nOK", populated.markdownReport());

        assertThrows(NullPointerException.class, () -> new ScanResult(null, "{}", "# Report"));
    }
}
