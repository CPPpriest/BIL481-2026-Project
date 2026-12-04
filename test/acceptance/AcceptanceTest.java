package acceptance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import cache.H2MetadataCache;
import core.Finding;
import core.PackageId;
import core.ScanResult;
import diff.DiffAnalyzer;
import license.SpdxLicenseEngine;
import orchestrator.ScanOrchestrator;
import parser.CycloneDxParser;
import parser.NpmLockfileParser;
import parser.PyPiLockfileParser;
import policy.PolicyEngine;
import report.ReportGenerator;
import typosquat.TyposquattingEngine;
import vuln.VulnerabilityEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * End-to-end acceptance tests validating all 4 demo scenarios (AT-1 / UC-1 through AT-4 / UC-4).
 */
class AcceptanceTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void at1_uc1_vulnerableNpmDependencyBlocksBuildWithDeterministicReports(@TempDir Path tempDir) throws Exception {
        Path repo = initGitRepo(tempDir.resolve("repo-uc1"));
        String baseSha = commitFile(repo, "package-lock.json", npmLock("lodash", "4.17.21"), "base");
        String headSha = commitFile(repo, "package-lock.json",
                npmLockTwo("lodash", "4.17.21", "cross-spawn", "7.0.3"), "add cross-spawn");

        Path policy = writePolicy(tempDir.resolve("policy-uc1.yml"), """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                block_threshold: HIGH
                warn_threshold: MEDIUM
                typosquat_threshold: 2.0
                """);

        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache-uc1"));
        cache.putLicense(new PackageId("npm", "cross-spawn", "7.0.3"), "MIT");

        VulnerabilityEngine stubVuln = (pkg, offline) -> "cross-spawn".equals(pkg.name())
                ? List.of(new Finding("CVE-2024-21538", pkg, "VULNERABILITY", "HIGH", "ReDoS in cross-spawn"))
                : List.of();

        ScanOrchestrator orchestrator = buildOrchestrator(cache, stubVuln);
        ScanResult result = orchestrator.runDiffScan(
                repo, baseSha, headSha, List.of("package-lock.json"), policy, true);

        assertEquals(1, result.policyResult().exitCode());
        assertTrue(result.policyResult().isBlocked());
        assertTrue(result.jsonReport().contains("CVE-2024-21538"));
        assertTrue(result.markdownReport().startsWith(ReportGenerator.MARKDOWN_MARKER));
    }

    @Test
    void at2_uc2_licenseCompatibilityAllowsMitAndBlocksGplInDistributedBinary(@TempDir Path tempDir) throws Exception {
        Path repo = initGitRepo(tempDir.resolve("repo-uc2"));
        String baseSha = commitFile(repo, "package-lock.json", npmLock("lodash", "4.17.21"), "base");
        String mitHead = commitFile(repo, "package-lock.json",
                npmLockTwo("lodash", "4.17.21", "safe-mit-lib", "1.0.0"), "add mit");

        Path policy = writePolicy(tempDir.resolve("policy-uc2.yml"), """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                block_threshold: HIGH
                """);

        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache-uc2"));
        cache.putLicense(new PackageId("npm", "safe-mit-lib", "1.0.0"), "MIT");
        cache.putLicense(new PackageId("npm", "gpl-demo-pkg", "1.0.0"), "GPL-3.0");

        ScanOrchestrator orchestrator = buildOrchestrator(cache, (pkg, offline) -> List.of());

        ScanResult mitResult = orchestrator.runDiffScan(
                repo, baseSha, mitHead, List.of("package-lock.json"), policy, true);
        assertEquals(0, mitResult.policyResult().exitCode());
        assertFalse(mitResult.policyResult().isBlocked());

        String gplHead = commitFile(repo, "package-lock.json",
                npmLockTwo("lodash", "4.17.21", "gpl-demo-pkg", "1.0.0"), "add gpl");
        ScanResult gplResult = orchestrator.runDiffScan(
                repo, baseSha, gplHead, List.of("package-lock.json"), policy, true);
        assertEquals(1, gplResult.policyResult().exitCode());
        assertTrue(gplResult.jsonReport().contains("LIC-INCOMPATIBLE-GPL-3.0"));
    }

    @Test
    void at3_uc3_typosquattingBlocksLookalikePyPiPackage(@TempDir Path tempDir) throws Exception {
        Path repo = initGitRepo(tempDir.resolve("repo-uc3"));
        String baseSha = commitFile(repo, "requirements.txt", "numpy==1.26.4\n", "base");
        String headSha = commitFile(repo, "requirements.txt", "numpy==1.26.4\nreqeusts==2.31.0\n", "add typo");

        Path policy = writePolicy(tempDir.resolve("policy-uc3.yml"), """
                project_license: MIT
                distribution_mode: INTERNAL
                block_threshold: HIGH
                typosquat_threshold: 2.0
                """);

        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache-uc3"));
        cache.putLicense(new PackageId("PyPI", "reqeusts", "2.31.0"), "MIT");

        ScanOrchestrator orchestrator = buildOrchestrator(cache, (pkg, offline) -> List.of());
        ScanResult result = orchestrator.runDiffScan(
                repo, baseSha, headSha, List.of("requirements.txt"), policy, true);

        assertEquals(1, result.policyResult().exitCode());
        assertTrue(result.jsonReport().contains("TYPOSQUAT-reqeusts"));
        assertTrue(result.jsonReport().contains("CRITICAL"));
    }

    @Test
    void at4_uc4_activeSuppressionPassesAndExpiredSuppressionBlocks(@TempDir Path tempDir) throws Exception {
        Path repo = initGitRepo(tempDir.resolve("repo-uc4"));
        String baseSha = commitFile(repo, "package-lock.json", npmLock("lodash", "4.17.21"), "base");
        String headSha = commitFile(repo, "package-lock.json",
                npmLockTwo("lodash", "4.17.21", "cross-spawn", "7.0.3"), "add cross-spawn");

        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache-uc4"));
        cache.putLicense(new PackageId("npm", "cross-spawn", "7.0.3"), "MIT");

        VulnerabilityEngine stubVuln = (pkg, offline) -> "cross-spawn".equals(pkg.name())
                ? List.of(new Finding("CVE-2024-21538", pkg, "VULNERABILITY", "HIGH", "ReDoS"))
                : List.of();
        ScanOrchestrator orchestrator = buildOrchestrator(cache, stubVuln);

        // Active waiver (expires 2027-01-31 > 2026-12-01) -> exit code 0
        Path activePolicy = writePolicy(tempDir.resolve("policy-active.yml"), """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                block_threshold: HIGH
                suppressions:
                  - finding_id: CVE-2024-21538
                    package_name: cross-spawn
                    expires_at: "2027-01-31"
                    reason: "Temporary waiver"
                """);

        ScanResult activeResult = orchestrator.runDiffScan(
                repo, baseSha, headSha, List.of("package-lock.json"), activePolicy, true);
        assertEquals(0, activeResult.policyResult().exitCode());
        assertTrue(activeResult.markdownReport().contains("| SUPPRESSED |"));

        // Expired waiver (expires 2026-01-01 < 2026-12-01) -> exit code 1
        Path expiredPolicy = writePolicy(tempDir.resolve("policy-expired.yml"), """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                block_threshold: HIGH
                suppressions:
                  - finding_id: CVE-2024-21538
                    package_name: cross-spawn
                    expires_at: "2026-01-01"
                    reason: "Expired waiver"
                """);

        ScanResult expiredResult = orchestrator.runDiffScan(
                repo, baseSha, headSha, List.of("package-lock.json"), expiredPolicy, true);
        assertEquals(1, expiredResult.policyResult().exitCode());
        assertTrue(expiredResult.markdownReport().contains("| BLOCK | HIGH |"));
    }

    @Test
    void mavenSbomLicenseIsEvaluatedInOfflineScans(@TempDir Path tempDir) throws Exception {
        Path repo = initGitRepo(tempDir.resolve("repo-sbom"));
        String baseSha = commitFile(repo, "bom.json", "{\"components\":[]}", "base");
        String headSha = commitFile(repo, "bom.json", """
                {
                  "bomFormat": "CycloneDX",
                  "components": [
                    {
                      "type": "library",
                      "group": "example",
                      "name": "copyleft",
                      "version": "1.0",
                      "purl": "pkg:maven/example/copyleft@1.0",
                      "licenses": [{"license": {"id": "GPL-3.0-only"}}]
                    }
                  ]
                }
                """, "add dependency");
        Path policy = writePolicy(tempDir.resolve("policy.yml"), """
                project_license: LicenseRef-Proprietary
                distribution_mode: DISTRIBUTED_BINARY
                """);
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache-sbom"));
        ScanOrchestrator orchestrator = buildOrchestrator(cache, (pkg, offline) -> List.of());

        ScanResult result = orchestrator.runDiffScan(repo, baseSha, headSha, List.of("bom.json"), policy, true);

        assertEquals(1, result.policyResult().exitCode());
        assertTrue(result.jsonReport().contains("LIC-INCOMPATIBLE-GPL-3.0-only"));
    }

    private ScanOrchestrator buildOrchestrator(H2MetadataCache cache, VulnerabilityEngine vulnEngine) {
        return new ScanOrchestrator(
                List.of(new NpmLockfileParser(), new PyPiLockfileParser(), new CycloneDxParser()),
                new DiffAnalyzer(),
                vulnEngine,
                new SpdxLicenseEngine(cache, pkg -> Optional.empty()),
                new TyposquattingEngine(Set.of("lodash", "express", "cross-spawn"), Set.of("requests", "numpy"), pkg -> true),
                new PolicyEngine(),
                new ReportGenerator(),
                FIXED_CLOCK
        );
    }

    private Path writePolicy(Path path, String yaml) throws Exception {
        Files.writeString(path, yaml, StandardCharsets.UTF_8);
        return path;
    }

    private Path initGitRepo(Path repoDir) throws Exception {
        Files.createDirectories(repoDir);
        runGit(repoDir, "init");
        runGit(repoDir, "config", "user.email", "test@yztr.local");
        runGit(repoDir, "config", "user.name", "YZTR Test");
        runGit(repoDir, "config", "commit.gpgsign", "false");
        return repoDir;
    }

    private String commitFile(Path repoDir, String name, String content, String message) throws Exception {
        Files.writeString(repoDir.resolve(name), content, StandardCharsets.UTF_8);
        runGit(repoDir, "add", name);
        runGit(repoDir, "commit", "-m", message);
        return runGit(repoDir, "rev-parse", "HEAD").trim();
    }

    private String runGit(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git command failed: " + output);
        }
        return output;
    }

    private String npmLock(String name, String version) {
        return """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "demo", "version": "1.0.0" },
                    "node_modules/%s": { "version": "%s" }
                  }
                }
                """.formatted(name, version);
    }

    private String npmLockTwo(String n1, String v1, String n2, String v2) {
        return """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "demo", "version": "1.0.0" },
                    "node_modules/%s": { "version": "%s" },
                    "node_modules/%s": { "version": "%s" }
                  }
                }
                """.formatted(n1, v1, n2, v2);
    }
}