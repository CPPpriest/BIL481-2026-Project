package cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import picocli.CommandLine;
import report.ReportGenerator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CliMainTest {

    @Test
    void cli_returnsZeroOneAndTwoAcrossCleanBlockedAndErrorScenarios(@TempDir Path tempDir) throws Exception {
        Path repo = tempDir.resolve("cli-repo");
        Files.createDirectories(repo);
        runGit(repo, "init");
        runGit(repo, "config", "user.email", "test@yztr.local");
        runGit(repo, "config", "user.name", "YZTR Test");
        runGit(repo, "config", "commit.gpgsign", "false");

        Files.writeString(repo.resolve("requirements.txt"), "requests==2.31.0\n", StandardCharsets.UTF_8);
        runGit(repo, "add", "requirements.txt");
        runGit(repo, "commit", "-m", "base");
        String baseSha = runGit(repo, "rev-parse", "HEAD").trim();

        Files.writeString(repo.resolve("requirements.txt"), "requests==2.31.0\nreqeusts==2.31.0\n", StandardCharsets.UTF_8);
        runGit(repo, "add", "requirements.txt");
        runGit(repo, "commit", "-m", "add typosquat");
        String headSha = runGit(repo, "rev-parse", "HEAD").trim();

        Path policy = tempDir.resolve("yztr-policy.yml");
        Files.writeString(policy, """
                project_license: MIT
                distribution_mode: INTERNAL
                block_threshold: HIGH
                typosquat_threshold: 2.0
                """, StandardCharsets.UTF_8);

        Path cacheDb = tempDir.resolve("cli-cache");
        Path jsonOut = tempDir.resolve("report.json");
        Path mdOut = tempDir.resolve("report.md");

        // 1. Clean diff (base == base -> no changed packages) -> exit code 0
        int passCode = new CommandLine(new CliMain()).execute(
                "diff",
                "--repo", repo.toString(),
                "--base", baseSha,
                "--head", baseSha,
                "--files", "requirements.txt",
                "--policy", policy.toString(),
                "--cache-db", cacheDb.toString(),
                "--offline"
        );
        assertEquals(0, passCode);

        // 2. Typosquatting introduced in head -> exit code 1 + JSON/Markdown files written
        int blockCode = new CommandLine(new CliMain()).execute(
                "diff",
                "--repo", repo.toString(),
                "--base", baseSha,
                "--head", headSha,
                "--files", "requirements.txt",
                "--policy", policy.toString(),
                "--cache-db", cacheDb.toString(),
                "--json-out", jsonOut.toString(),
                "--md-out", mdOut.toString(),
                "--offline"
        );
        assertEquals(1, blockCode);
        assertTrue(Files.readString(jsonOut, StandardCharsets.UTF_8).contains("TYPOSQUAT-reqeusts"));
        assertTrue(Files.readString(mdOut, StandardCharsets.UTF_8).startsWith(ReportGenerator.MARKDOWN_MARKER));

        // 3. Missing policy file -> exit code 2
        int errorCode = new CommandLine(new CliMain()).execute(
                "diff",
                "--repo", repo.toString(),
                "--base", baseSha,
                "--head", headSha,
                "--files", "requirements.txt",
                "--policy", tempDir.resolve("no-such-policy.yml").toString(),
                "--cache-db", cacheDb.toString(),
                "--offline"
        );
        assertEquals(2, errorCode);
    }

    private String runGit(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git failed: " + output);
        }
        return output;
    }
}
