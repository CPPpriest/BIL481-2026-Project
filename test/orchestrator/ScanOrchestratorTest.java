package orchestrator;

import cache.H2MetadataCache;
import core.ScanResult;
import diff.DiffAnalyzer;
import license.SpdxLicenseEngine;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import parser.CycloneDxParser;
import parser.NpmLockfileParser;
import parser.PyPiLockfileParser;
import policy.PolicyEngine;
import report.ReportGenerator;
import typosquat.TyposquattingEngine;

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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScanOrchestratorTest {

    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void findChangedLockfiles_returnsOnlySupportedChangedFiles(@TempDir Path tempDir) throws Exception {
        Path repo = initRepo(tempDir.resolve("repo"));
        write(repo, "package-lock.json", npmLock("\"node_modules/lodash\": { \"version\": \"4.17.20\" }"));
        write(repo, "README.md", "base");
        String base = commit(repo, "base");
        write(repo, "package-lock.json", npmLock("\"node_modules/lodash\": { \"version\": \"4.17.21\" }"));
        write(repo, "requirements.txt", "requests==2.31.0\n");
        write(repo, "notes.md", "not a dependency file");
        String head = commit(repo, "head");

        ScanOrchestrator orchestrator = orchestrator(tempDir);

        assertEquals(List.of("package-lock.json", "requirements.txt"),
                orchestrator.findChangedLockfiles(repo, base, head));
        assertEquals(List.of(), orchestrator.findChangedLockfiles(repo, head, head));
    }

    @Test
    void runDiffScan_rejectsADependencyFileMissingFromBothRefs(@TempDir Path tempDir) throws Exception {
        Path repo = initRepo(tempDir.resolve("repo"));
        write(repo, "README.md", "no lockfile here");
        String base = commit(repo, "base");

        ScanOrchestrator orchestrator = orchestrator(tempDir);

        assertThrows(IllegalArgumentException.class, () -> orchestrator.runDiffScan(
                repo, base, base, List.of("package-lock.json"), policy(tempDir), true));
        assertThrows(IllegalArgumentException.class, () -> orchestrator.runDiffScan(
                repo, base, base, List.of("Gemfile.lock"), policy(tempDir), true));
    }

    @Test
    void runDiffScan_checksOnlyNewPackageNamesForTyposquatting(@TempDir Path tempDir) throws Exception {
        Path repo = initRepo(tempDir.resolve("repo"));
        write(repo, "package-lock.json", npmLock("\"node_modules/lodahs\": { \"version\": \"1.0.0\", \"license\": \"MIT\" }"));
        String base = commit(repo, "base");
        // lodahs gains a second installed version; expres is a new name.
        write(repo, "package-lock.json", npmLock("""
                "node_modules/lodahs": { "version": "1.0.0", "license": "MIT" },
                "node_modules/other/node_modules/lodahs": { "version": "2.0.0", "license": "MIT" },
                "node_modules/expres": { "version": "1.0.0", "license": "MIT" }"""));
        String head = commit(repo, "head");

        ScanResult result = orchestrator(tempDir).runDiffScan(
                repo, base, head, List.of("package-lock.json"), policy(tempDir), true);

        assertTrue(result.jsonReport().contains("TYPOSQUAT-expres"));
        assertFalse(result.jsonReport().contains("TYPOSQUAT-lodahs"));
        // Licenses declared in the lockfile are evaluated offline, so no UNKNOWN license finding.
        assertFalse(result.jsonReport().contains("LIC-UNKNOWN"));
    }

    private ScanOrchestrator orchestrator(Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("cache"));
        return new ScanOrchestrator(
                List.of(new NpmLockfileParser(), new PyPiLockfileParser(), new CycloneDxParser()),
                new DiffAnalyzer(),
                (pkg, offline) -> List.of(),
                new SpdxLicenseEngine(cache, pkg -> Optional.empty()),
                new TyposquattingEngine(Set.of("lodash", "express"), Set.of("requests"), pkg -> true),
                new PolicyEngine(),
                new ReportGenerator(),
                FIXED_CLOCK);
    }

    private static Path policy(Path tempDir) throws Exception {
        Path policy = tempDir.resolve("policy.yml");
        Files.writeString(policy, """
                project_license: MIT
                distribution_mode: INTERNAL
                block_threshold: CRITICAL
                """, StandardCharsets.UTF_8);
        return policy;
    }

    private static String npmLock(String packages) {
        return """
                { "lockfileVersion": 3, "packages": {
                  "": { "name": "demo", "version": "1.0.0" },
                  %s
                } }
                """.formatted(packages);
    }

    private static Path initRepo(Path repo) throws Exception {
        Files.createDirectories(repo);
        git(repo, "init");
        git(repo, "config", "user.email", "test@yztr.local");
        git(repo, "config", "user.name", "YZTR Test");
        git(repo, "config", "commit.gpgsign", "false");
        return repo;
    }

    private static void write(Path repo, String name, String content) throws Exception {
        Files.writeString(repo.resolve(name), content, StandardCharsets.UTF_8);
    }

    private static String commit(Path repo, String message) throws Exception {
        git(repo, "add", "-A");
        git(repo, "commit", "-m", message);
        return git(repo, "rev-parse", "HEAD").trim();
    }

    private static String git(Path dir, String... args) throws Exception {
        String[] command = new String[args.length + 1];
        command[0] = "git";
        System.arraycopy(args, 0, command, 1, args.length);
        Process process = new ProcessBuilder(command).directory(dir.toFile()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (process.waitFor() != 0) {
            throw new IllegalStateException("git failed: " + output);
        }
        return output;
    }
}
