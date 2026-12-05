package diff;

import core.ChangeType;
import core.PackageId;
import core.VersionOrder;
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
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Computes dependency diffs from committed Git blobs without modifying the working tree (FR-2.1). */
public class DiffAnalyzer {

    private static final int MAX_GIT_OUTPUT = 32 * 1024 * 1024;
    private static final long GIT_TIMEOUT_SECONDS = 60;
    private static final Comparator<PackageId> PACKAGE_ORDER = Comparator
            .comparing((PackageId pkg) -> pkg.ecosystem().toLowerCase(Locale.ROOT))
            .thenComparing(PackageId::name)
            .thenComparing(PackageId::version)
            .thenComparing(PackageId::ecosystem);

    public String resolveCommit(Path repoDir, String gitRef) {
        String ref = Objects.requireNonNull(gitRef, "gitRef must not be null").trim();
        if (ref.isEmpty() || ref.startsWith("-")) {
            throw new IllegalArgumentException("Invalid Git ref: " + gitRef);
        }
        return readGit(repoDir, "rev-parse", "--verify", "--end-of-options", ref + "^{commit}")
                .orElseThrow(() -> new IllegalArgumentException("Invalid Git ref: " + gitRef))
                .strip();
    }

    public List<String> changedPaths(Path repoDir, String baseCommit, String headCommit) {
        String paths = readGit(repoDir, "diff", "--no-ext-diff", "--no-renames",
                "--name-only", "-z", "--end-of-options", baseCommit, headCommit, "--")
                .orElseThrow(() -> new IllegalArgumentException("Could not list changed Git paths."));
        return paths.isEmpty() ? List.of() : List.of(paths.split("\\x00"));
    }

    /** Reads a committed file and returns empty if the file is absent at the resolved commit. */
    public Optional<String> readFileAtRef(Path repoDir, String gitRef, String relativePath) {
        Objects.requireNonNull(repoDir, "repoDir must not be null");
        String path = Objects.requireNonNull(relativePath, "relativePath must not be null").replace('\\', '/');
        while (path.startsWith("./")) {
            path = path.substring(2);
        }

        String commit = resolveCommit(repoDir, gitRef);
        return readGit(repoDir, "cat-file", "blob", commit + ":" + path)
                .map(content -> content.startsWith("\uFEFF") ? content.substring(1) : content);
    }

    private Optional<String> readGit(Path repoDir, String... arguments) {
        List<String> command = new ArrayList<>(List.of("git", "-C", repoDir.toAbsolutePath().toString()));
        command.addAll(List.of(arguments));
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("GIT_NO_LAZY_FETCH", "1");
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            Process process = builder.start();
            try {
                return executor.submit(() -> {
                    try (var stream = process.getInputStream()) {
                        byte[] output = stream.readNBytes(MAX_GIT_OUTPUT + 1);
                        if (output.length > MAX_GIT_OUTPUT) {
                            throw new IllegalArgumentException("Git output exceeds the 32 MiB scan limit.");
                        }
                        return process.waitFor() == 0
                                ? Optional.of(new String(output, StandardCharsets.UTF_8))
                                : Optional.<String>empty();
                    }
                }).get(GIT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        } catch (TimeoutException e) {
            throw new IllegalStateException("git " + arguments[0] + " timed out.", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running git " + arguments[0], e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalArgumentException invalidInput) {
                throw invalidInput;
            }
            throw new IllegalStateException("Failed to read git " + arguments[0] + " output", e.getCause());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to run git " + arguments[0], e);
        }
    }

    public Map<PackageId, ChangeType> diffLockfile(
            Path repoDir, String baseRef, String headRef, String relativePath, LockfileParser parser) {
        List<PackageId> basePackages = readFileAtRef(repoDir, baseRef, relativePath)
                .map(content -> parser.parse(relativePath, content))
                .orElse(List.of());
        List<PackageId> headPackages = readFileAtRef(repoDir, headRef, relativePath)
                .map(content -> parser.parse(relativePath, content))
                .orElse(List.of());
        return computeDiff(basePackages, headPackages);
    }

    /**
     * Matches exact installed versions first. Pairs the remaining resolved versions newest to newest
     * so that a package with multiple installed versions can have several changes in the same diff.
     * Equal version precedence counts as unchanged. Unpaired versions are added or removed.
     */
    public Map<PackageId, ChangeType> computeDiff(List<PackageId> basePackages, List<PackageId> headPackages) {
        Map<String, Map<String, PackageId>> before = byNameAndVersion(basePackages);
        Map<String, Map<String, PackageId>> after = byNameAndVersion(headPackages);
        Map<PackageId, ChangeType> changes = new TreeMap<>(PACKAGE_ORDER);
        var names = new TreeSet<>(before.keySet());
        names.addAll(after.keySet());

        for (String name : names) {
            var oldVersions = new LinkedHashMap<>(before.getOrDefault(name, Map.of()));
            List<PackageId> newOnly = new ArrayList<>();
            for (PackageId pkg : after.getOrDefault(name, Map.of()).values()) {
                if (oldVersions.remove(pkg.version().trim()) != null) {
                    changes.put(pkg, ChangeType.UNCHANGED);
                } else {
                    newOnly.add(pkg);
                }
            }
            classifyChangedVersions(List.copyOf(oldVersions.values()), newOnly, changes);
        }
        return new LinkedHashMap<>(changes);
    }

    private void classifyChangedVersions(List<PackageId> oldOnly, List<PackageId> newOnly,
                                         Map<PackageId, ChangeType> changes) {
        Comparator<PackageId> newestFirst =
                (a, b) -> VersionOrder.compare(a.ecosystem(), b.version(), a.version());
        List<PackageId> oldResolved = oldOnly.stream().filter(PackageId::hasResolvedVersion).sorted(newestFirst).toList();
        List<PackageId> newResolved = newOnly.stream().filter(PackageId::hasResolvedVersion).sorted(newestFirst).toList();
        oldOnly.forEach(pkg -> changes.put(pkg, ChangeType.REMOVED));
        newOnly.forEach(pkg -> changes.put(pkg, ChangeType.ADDED));

        int paired = Math.min(oldResolved.size(), newResolved.size());
        for (int i = 0; i < paired; i++) {
            PackageId previous = oldResolved.get(i);
            PackageId current = newResolved.get(i);
            int order = VersionOrder.compare(current.ecosystem(), previous.version(), current.version());
            ChangeType type = order < 0 ? ChangeType.UPGRADED
                    : order > 0 ? ChangeType.DOWNGRADED : ChangeType.UNCHANGED;
            changes.remove(previous);
            changes.put(current, type);
        }
    }

    /** Package identity across scans. Maven coordinates retain their case. */
    public static String packageKey(PackageId pkg) {
        return pkg.ecosystem().toLowerCase(Locale.ROOT) + ":" + pkg.normalizedName();
    }

    private Map<String, Map<String, PackageId>> byNameAndVersion(List<PackageId> packages) {
        Map<String, Map<String, PackageId>> versions = new LinkedHashMap<>();
        for (PackageId pkg : packages) {
            versions.computeIfAbsent(packageKey(pkg), key -> new LinkedHashMap<>())
                    .putIfAbsent(pkg.version().trim(), pkg);
        }
        return versions;
    }
}
