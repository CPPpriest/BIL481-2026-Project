package diff;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import core.ChangeType;
import core.PackageId;
import parser.NpmLockfileParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiffAnalyzerTest {

    @Test
    void computeDiff_classifiesAllFiveChangeTypes() {
        DiffAnalyzer analyzer = new DiffAnalyzer();

        List<PackageId> base = List.of(
                new PackageId("npm", "same-pkg", "1.0.0"),
                new PackageId("npm", "upgraded-pkg", "1.2.0"),
                new PackageId("npm", "downgraded-pkg", "2.5.0"),
                new PackageId("npm", "removed-pkg", "3.0.0")
        );

        List<PackageId> head = List.of(
                new PackageId("npm", "same-pkg", "1.0.0"),
                new PackageId("npm", "upgraded-pkg", "1.10.0"),
                new PackageId("npm", "downgraded-pkg", "2.1.0"),
                new PackageId("npm", "added-pkg", "0.9.0")
        );

        Map<PackageId, ChangeType> diff = analyzer.computeDiff(base, head);

        assertEquals(ChangeType.UNCHANGED, diff.get(new PackageId("npm", "same-pkg", "1.0.0")));
        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("npm", "upgraded-pkg", "1.10.0")));
        assertEquals(ChangeType.DOWNGRADED, diff.get(new PackageId("npm", "downgraded-pkg", "2.1.0")));
        assertEquals(ChangeType.ADDED, diff.get(new PackageId("npm", "added-pkg", "0.9.0")));
        assertEquals(ChangeType.REMOVED, diff.get(new PackageId("npm", "removed-pkg", "3.0.0")));
    }

    @Test
    void diffLockfile_readsGitSnapshotsWithoutModifyingWorkingTree(@TempDir Path repoDir) throws Exception {
        runGit(repoDir, "init");
        runGit(repoDir, "config", "user.email", "test@yztr.local");
        runGit(repoDir, "config", "user.name", "YZTR Test");
        runGit(repoDir, "config", "commit.gpgsign", "false");

        String baseLock = """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "demo", "version": "1.0.0" },
                    "node_modules/lodash": { "version": "4.17.20" }
                  }
                }
                """;
        Files.writeString(repoDir.resolve("package-lock.json"), baseLock, StandardCharsets.UTF_8);
        runGit(repoDir, "add", "package-lock.json");
        runGit(repoDir, "commit", "-m", "base commit");
        String baseSha = runGit(repoDir, "rev-parse", "HEAD").trim();

        String headLock = """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "demo", "version": "1.0.0" },
                    "node_modules/lodash": { "version": "4.17.21" },
                    "node_modules/cross-spawn": { "version": "7.0.3" }
                  }
                }
                """;
        Files.writeString(repoDir.resolve("package-lock.json"), headLock, StandardCharsets.UTF_8);
        runGit(repoDir, "add", "package-lock.json");
        runGit(repoDir, "commit", "-m", "head commit");
        String headSha = runGit(repoDir, "rev-parse", "HEAD").trim();

        // Uncommitted local edit in working tree must stay untouched after read-only git show
        Path dirtyFile = repoDir.resolve("local-draft.txt");
        Files.writeString(dirtyFile, "uncommitted-work", StandardCharsets.UTF_8);

        DiffAnalyzer analyzer = new DiffAnalyzer();
        Map<PackageId, ChangeType> diff = analyzer.diffLockfile(
                repoDir, baseSha, headSha, "package-lock.json", new NpmLockfileParser());

        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("npm", "lodash", "4.17.21")));
        assertEquals(ChangeType.ADDED, diff.get(new PackageId("npm", "cross-spawn", "7.0.3")));
        assertEquals(Optional.empty(), analyzer.readFileAtRef(repoDir, baseSha, "does-not-exist.json"));
        assertEquals("uncommitted-work", Files.readString(dirtyFile, StandardCharsets.UTF_8));
        assertTrue(Files.exists(dirtyFile));
    }


    @Test
    void keepsEveryInstalledVersionAndUsesEcosystemOrdering() {
        var analyzer = new DiffAnalyzer();
        var unchanged = new PackageId("npm", "library", "1.0.0");
        var old = new PackageId("npm", "library", "2.0.0");
        var firstNew = new PackageId("npm", "library", "2.1.0");
        var secondNew = new PackageId("npm", "library", "3.0.0");
        var python = new PackageId("PyPI", "Sample_Pkg", "2.0");
        var renamed = new PackageId("PyPI", "sample.pkg", "2.0");
        var prerelease = new PackageId("npm", "pre", "2.0.0-rc.1");
        var finalVersion = new PackageId("npm", "pre", "2.0.0");
        var epochOld = new PackageId("PyPI", "epoch", "99.0");
        var epochNew = new PackageId("PyPI", "epoch", "1!1.0");
        var largeOld = new PackageId("npm", "large", "100000000000000000000.0.0");
        var largeNew = new PackageId("npm", "large", "100000000000000000001.0.0");

        var result = analyzer.computeDiff(List.of(unchanged, old, python, prerelease, epochOld, largeOld),
                List.of(unchanged, firstNew, secondNew, renamed, finalVersion, epochNew, largeNew));

        assertEquals(ChangeType.UNCHANGED, result.get(unchanged));
        assertEquals(ChangeType.ADDED, result.get(firstNew));
        assertEquals(ChangeType.UPGRADED, result.get(secondNew));
        assertFalse(result.containsKey(old));
        assertEquals(ChangeType.UNCHANGED, result.get(renamed));
        assertEquals(ChangeType.UPGRADED, result.get(finalVersion));
        assertEquals(ChangeType.UPGRADED, result.get(epochNew));
        assertEquals(ChangeType.UPGRADED, result.get(largeNew));
    }
    @Test
    void computeDiff_usesEcosystemVersionOrderingForPreReleases() {
        DiffAnalyzer analyzer = new DiffAnalyzer();

        Map<PackageId, ChangeType> diff = analyzer.computeDiff(
                List.of(new PackageId("npm", "react", "19.0.0-rc.1"),
                        new PackageId("PyPI", "django", "5.0rc1"),
                        new PackageId("Maven", "org.example:lib", "2.0")),
                List.of(new PackageId("npm", "react", "19.0.0"),
                        new PackageId("PyPI", "django", "5.0"),
                        new PackageId("Maven", "org.example:lib", "2.0-SNAPSHOT")));

        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("npm", "react", "19.0.0")));
        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("PyPI", "django", "5.0")));
        assertEquals(ChangeType.DOWNGRADED, diff.get(new PackageId("Maven", "org.example:lib", "2.0-SNAPSHOT")));
    }

    @Test
    void computeDiff_classifiesEachVersionOfAPackageInstalledTwice() {
        DiffAnalyzer analyzer = new DiffAnalyzer();

        Map<PackageId, ChangeType> diff = analyzer.computeDiff(
                List.of(new PackageId("npm", "debug", "2.6.9"), new PackageId("npm", "debug", "4.3.4")),
                List.of(new PackageId("npm", "debug", "2.6.9"), new PackageId("npm", "debug", "4.3.5"),
                        new PackageId("npm", "debug", "3.2.7")));

        assertEquals(ChangeType.UNCHANGED, diff.get(new PackageId("npm", "debug", "2.6.9")));
        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("npm", "debug", "4.3.5")));
        assertEquals(ChangeType.ADDED, diff.get(new PackageId("npm", "debug", "3.2.7")));
        assertEquals(3, diff.size());
    }

    @Test
    void computeDiff_matchesPyPiNamesInNormalizedFormAndOrdersEntries() {
        DiffAnalyzer analyzer = new DiffAnalyzer();

        Map<PackageId, ChangeType> diff = analyzer.computeDiff(
                List.of(new PackageId("PyPI", "typing_extensions", "4.9.0"), new PackageId("PyPI", "zope.interface", "6.0")),
                List.of(new PackageId("PyPI", "zope-interface", "6.0"), new PackageId("PyPI", "Typing-Extensions", "4.10.0")));

        assertEquals(ChangeType.UPGRADED, diff.get(new PackageId("PyPI", "Typing-Extensions", "4.10.0")));
        assertEquals(ChangeType.UNCHANGED, diff.get(new PackageId("PyPI", "zope-interface", "6.0")));
        assertEquals(2, diff.size());
        assertEquals(List.of("Typing-Extensions", "zope-interface"),
                diff.keySet().stream().map(PackageId::name).toList());
    }

    @Test
    void readFileAtRef_rejectsUnknownAndOptionLikeRefs(@TempDir Path repoDir) throws Exception {
        runGit(repoDir, "init");
        runGit(repoDir, "config", "user.email", "test@yztr.local");
        runGit(repoDir, "config", "user.name", "YZTR Test");
        runGit(repoDir, "config", "commit.gpgsign", "false");
        Files.writeString(repoDir.resolve("requirements.txt"), "﻿requests==2.31.0\n", StandardCharsets.UTF_8);
        runGit(repoDir, "add", "requirements.txt");
        runGit(repoDir, "commit", "-m", "base");

        DiffAnalyzer analyzer = new DiffAnalyzer();

        assertEquals(Optional.of("requests==2.31.0\n"), analyzer.readFileAtRef(repoDir, "HEAD", "./requirements.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> analyzer.readFileAtRef(repoDir, "no-such-branch", "requirements.txt"));
        assertThrows(IllegalArgumentException.class,
                () -> analyzer.readFileAtRef(repoDir, "--output=pwned.txt", "requirements.txt"));
        assertFalse(Files.exists(repoDir.resolve("pwned.txt")));
        assertThrows(IllegalArgumentException.class,
                () -> analyzer.readFileAtRef(repoDir.resolve("not-a-repo"), "HEAD", "requirements.txt"));
    }

    private String runGit(Path dir, String... args) throws Exception {
        String[] cmd = new String[args.length + 1];
        cmd[0] = "git";
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = p.waitFor();
        if (code != 0) {
            throw new IllegalStateException("git failed (" + code + "): " + output);
        }
        return output;
    }
}