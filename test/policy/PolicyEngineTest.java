package policy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import core.Finding;
import core.PackageId;
import core.PolicyConfig;
import core.PolicyResult;
import core.SuppressionRule;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PolicyEngineTest {

    @Test
    void loadPolicy_parsesValidYamlAndRejectsMissingOrMalformedFiles(@TempDir Path tempDir) throws Exception {
        PolicyEngine engine = new PolicyEngine();

        Path validFile = tempDir.resolve("yztr-policy.yml");
        Files.writeString(validFile, """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                block_threshold: HIGH
                warn_threshold: MEDIUM
                typosquat_threshold: 2.0
                suppressions:
                  - finding_id: CVE-2024-21538
                    package_name: cross-spawn
                    expires_at: "2027-01-31"
                    reason: "Accepted temporarily"
                """, StandardCharsets.UTF_8);

        PolicyConfig cfg = engine.loadPolicy(validFile);
        assertEquals("LicenseRef-Proprietary", cfg.projectLicense());
        assertEquals("DISTRIBUTED_BINARY", cfg.distributionMode());
        assertEquals(1, cfg.suppressions().size());

        assertThrows(PolicyEngine.PolicyConfigurationException.class,
                () -> engine.loadPolicy(tempDir.resolve("missing.yml")));
        assertThrows(PolicyEngine.PolicyConfigurationException.class,
                () -> engine.parsePolicyYaml(""));
        assertThrows(PolicyEngine.PolicyConfigurationException.class,
                () -> engine.parsePolicyYaml("block_threshold: HIGH"));
        assertThrows(PolicyEngine.PolicyConfigurationException.class,
                () -> engine.parsePolicyYaml("""
                        project_license: MIT
                        distribution_mode: INTERNAL
                        suppressions:
                          - finding_id: CVE-1
                            expires_at: "not-a-date"
                        """));
    }

    @Test
    void evaluate_appliesActiveSuppressionsIgnoresExpiredAndRespectsThresholds() {
        PolicyEngine engine = new PolicyEngine();
        LocalDate today = LocalDate.of(2026, 12, 1);

        Finding highCve = new Finding("CVE-2024-21538", new PackageId("npm", "cross-spawn", "7.0.3"), "VULNERABILITY", "HIGH", "ReDoS");
        Finding warnFinding = new Finding("UNPINNED-flask", new PackageId("PyPI", "flask", "UNPINNED"), "PARSER", "WARN", "Unpinned");

        // Active suppression + WARN below HIGH threshold -> exitCode 0
        PolicyConfig activeConfig = new PolicyConfig(
                "LicenseRef-Proprietary", "DISTRIBUTED_BINARY", "HIGH", "MEDIUM", 2.0,
                List.of(new SuppressionRule("CVE-2024-21538", "cross-spawn", LocalDate.of(2027, 1, 31), "waiver"))
        );
        PolicyResult passResult = engine.evaluate(List.of(highCve, warnFinding), activeConfig, today);
        assertEquals(0, passResult.exitCode());
        assertFalse(passResult.isBlocked());
        assertTrue(passResult.isSuppressed(highCve));

        // Expired suppression -> exitCode 1
        PolicyConfig expiredConfig = new PolicyConfig(
                "LicenseRef-Proprietary", "DISTRIBUTED_BINARY", "HIGH", "MEDIUM", 2.0,
                List.of(new SuppressionRule("CVE-2024-21538", "cross-spawn", LocalDate.of(2026, 1, 1), "expired"))
        );
        PolicyResult blockedResult = engine.evaluate(List.of(highCve), expiredConfig, today);
        assertEquals(1, blockedResult.exitCode());
        assertTrue(blockedResult.isBlocked());
        assertFalse(blockedResult.isSuppressed(highCve));
    }
}
