package diff;

import core.ChangeType;
import core.PackageId;
import parser.LockfileParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

/**
 * Computes dependency diffs between base and head Git refs using read-only
 * {@code git show <ref>:<path>} commands without modifying the working tree (FR-2.1).
 */
public class DiffAnalyzer {

    private static final long GIT_TIMEOUT_SECONDS = 60;

    /** Deterministic order of diff entries: ecosystem, then name, then version. */
    private static final Comparator<PackageId> PACKAGE_ORDER = Comparator
            .comparing((PackageId p) -> p.ecosystem().toLowerCase(Locale.ROOT))
            .thenComparing(PackageId::name)
            .thenComparing(PackageId::version);

    /**
     * Reads a file snapshot directly from Git object storage without touching the working directory.
     *
     * @return the file content, or {@link Optional#empty()} if the file does not exist at {@code gitRef}
     *         (for example a lockfile added or deleted by the pull request)
     * @throws IllegalArgumentException if {@code gitRef} is not a commit in the repository,
     *         or {@code repoDir} is not a Git repository
     * @throws IllegalStateException if Git cannot be run
     */
    public Optional<String> readFileAtRef(Path repoDir, String gitRef, String relativePath) {
        Objects.requireNonNull(repoDir, "repoDir must not be null");
        Objects.requireNonNull(gitRef, "gitRef must not be null");
        Objects.requireNonNull(relativePath, "relativePath must not be null");

        String ref = gitRef.trim();
        if (ref.isEmpty() || ref.startsWith("-")) {
            // A leading '-' would be read by git as an option, not a ref.
            throw new IllegalArgumentException("Invalid Git ref: '" + gitRef + "'");
        }
        String normalizedPath = relativePath.replace('\\', '/');
        while (normalizedPath.startsWith("./")) {
            normalizedPath = normalizedPath.substring(2);
        }

        if (runGit(repoDir, "rev-parse", "--verify", "--quiet", ref + "^{commit}").exitCode() != 0) {
            throw new IllegalArgumentException(
                    "Git ref '" + ref + "' does not name a commit in " + repoDir.toAbsolutePath());
        }

        GitOutput show = runGit(repoDir, "show", ref + ":" + normalizedPath);
        if (show.exitCode() != 0) {
            // The ref exists, so a failure here means the file is absent at that ref.
            return Optional.empty();
        }
        return Optional.of(stripByteOrderMark(show.stdout()));
    }

    /**
     * Parses base and head versions of a lockfile and returns classified dependency changes.
     */
    public Map<PackageId, ChangeType> diffLockfile(
            Path repoDir,
            String baseRef,
            String headRef,
            String relativePath,
            LockfileParser parser) {

        List<PackageId> basePackages = readFileAtRef(repoDir, baseRef, relativePath)
                .map(parser::parse)
                .orElse(List.of());

        List<PackageId> headPackages = readFileAtRef(repoDir, headRef, relativePath)
                .map(parser::parse)
                .orElse(List.of());

        return computeDiff(basePackages, headPackages);
    }

    /**
     * Pure in-memory diff calculation for easy unit testing.
     *
     * <p>Packages are matched by ecosystem and name (PyPI names are compared in PEP 503 normalized
     * form). A package may appear in several versions, as npm allows: versions present on both sides
     * are {@link ChangeType#UNCHANGED}; the remaining old and new versions are paired newest with newest
     * and classified as {@link ChangeType#UPGRADED} or {@link ChangeType#DOWNGRADED}, and any left over
     * are {@link ChangeType#ADDED} or {@link ChangeType#REMOVED}.
     *
     * <p>Head packages are the keys for every type except {@link ChangeType#REMOVED}, whose key is the
     * base package. Entries are ordered by ecosystem, name and version so the output is deterministic.
     */
    public Map<PackageId, ChangeType> computeDiff(List<PackageId> basePackages, List<PackageId> headPackages) {
        Map<String, List<PackageId>> baseByKey = groupByKey(basePackages);
        Map<String, List<PackageId>> headByKey = groupByKey(headPackages);

        TreeSet<String> keys = new TreeSet<>(baseByKey.keySet());
        keys.addAll(headByKey.keySet());

        Map<PackageId, ChangeType> changes = new TreeMap<>(PACKAGE_ORDER);
        for (String key : keys) {
            classify(baseByKey.getOrDefault(key, List.of()), headByKey.getOrDefault(key, List.of()), changes);
        }
        return new LinkedHashMap<>(changes);
    }

    private void classify(List<PackageId> base, List<PackageId> head, Map<PackageId, ChangeType> changes) {
        List<PackageId> oldOnly = new ArrayList<>();
        List<PackageId> newOnly = new ArrayList<>(head);
        for (PackageId basePkg : base) {
            PackageId same = findSameVersion(basePkg, newOnly);
            if (same != null) {
                newOnly.remove(same);
                changes.put(same, ChangeType.UNCHANGED);
            } else {
                oldOnly.add(basePkg);
            }
        }

        // Pair newest with newest: base {2.6.9, 4.3.4} -> head {3.2.7, 4.3.5} is 4.3.4 upgraded to 4.3.5
        // plus 3.2.7 added, not 4.3.4 downgraded to 3.2.7.
        Comparator<PackageId> newestFirst = (x, y) -> VersionComparator.compare(x.ecosystem(), y.version(), x.version());
        oldOnly.sort(newestFirst);
        newOnly.sort(newestFirst);

        int paired = Math.min(oldOnly.size(), newOnly.size());
        for (int i = 0; i < paired; i++) {
            PackageId oldPkg = oldOnly.get(i);
            PackageId newPkg = newOnly.get(i);
            int cmp = VersionComparator.compare(newPkg.ecosystem(), oldPkg.version(), newPkg.version());
            ChangeType type = cmp < 0 ? ChangeType.UPGRADED
                    : cmp > 0 ? ChangeType.DOWNGRADED
                    : ChangeType.UNCHANGED; // e.g. PyPI "1.0" and "1.0.0" name the same release
            changes.put(newPkg, type);
        }
        for (int i = paired; i < newOnly.size(); i++) {
            changes.put(newOnly.get(i), ChangeType.ADDED);
        }
        for (int i = paired; i < oldOnly.size(); i++) {
            changes.put(oldOnly.get(i), ChangeType.REMOVED);
        }
    }

    private static PackageId findSameVersion(PackageId pkg, List<PackageId> candidates) {
        for (PackageId candidate : candidates) {
            if (candidate.version().trim().equals(pkg.version().trim())) {
                return candidate;
            }
        }
        return null;
    }

    private static Map<String, List<PackageId>> groupByKey(List<PackageId> packages) {
        Map<String, List<PackageId>> grouped = new LinkedHashMap<>();
        for (PackageId pkg : packages) {
            List<PackageId> versions = grouped.computeIfAbsent(packageKey(pkg), k -> new ArrayList<>());
            if (versions.stream().noneMatch(p -> p.version().trim().equals(pkg.version().trim()))) {
                versions.add(pkg);
            }
        }
        return grouped;
    }

    private static String packageKey(PackageId pkg) {
        String ecosystem = pkg.ecosystem().toLowerCase(Locale.ROOT);
        String name = pkg.name().trim().toLowerCase(Locale.ROOT);
        if ("pypi".equals(ecosystem)) {
            name = name.replaceAll("[-_.]+", "-"); // PEP 503: Foo_Bar, foo.bar and foo-bar are one project
        }
        return ecosystem + ":" + name;
    }

    private static String stripByteOrderMark(String content) {
        return content.startsWith("﻿") ? content.substring(1) : content;
    }

    private record GitOutput(int exitCode, String stdout) {
    }

    private static GitOutput runGit(Path repoDir, String... args) {
        List<String> command = new ArrayList<>(List.of("git", "-C", repoDir.toAbsolutePath().toString()));
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD);
        try {
            Process process = pb.start();
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (!process.waitFor(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("git " + args[0] + " timed out");
            }
            return new GitOutput(process.exitValue(), stdout);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to run git " + args[0] + ": is Git installed and on PATH?", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running git " + args[0], e);
        }
    }
}
