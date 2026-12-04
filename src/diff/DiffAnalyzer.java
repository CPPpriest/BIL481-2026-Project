package diff;

import core.ChangeType;
import core.PackageId;
import parser.LockfileParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Computes dependency diffs between base and head Git refs using read-only
 * {@code git show <ref>:<path>} commands without modifying the working tree (FR-2.1).
 */
public class DiffAnalyzer {

    /**
     * Reads a file snapshot directly from Git object storage without touching the working directory.
     */
    public Optional<String> readFileAtRef(Path repoDir, String gitRef, String relativePath) {
        Objects.requireNonNull(repoDir, "repoDir must not be null");
        Objects.requireNonNull(gitRef, "gitRef must not be null");
        Objects.requireNonNull(relativePath, "relativePath must not be null");

        String normalizedPath = relativePath.replace('\\', '/');
        ProcessBuilder pb = new ProcessBuilder(
                "git", "-C", repoDir.toAbsolutePath().toString(),
                "show", gitRef + ":" + normalizedPath
        );
        pb.redirectErrorStream(false);

        try {
            Process process = pb.start();
            String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                // File may not exist in baseRef (newly added lockfile) or headRef (deleted lockfile)
                return Optional.empty();
            }
            return Optional.of(stdout);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to execute git show for " + gitRef + ":" + normalizedPath, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running git show", e);
        }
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
     */
    public Map<PackageId, ChangeType> computeDiff(List<PackageId> basePackages, List<PackageId> headPackages) {
        Map<String, PackageId> baseByKey = new LinkedHashMap<>();
        for (PackageId pkg : basePackages) {
            baseByKey.put(packageKey(pkg), pkg);
        }

        Map<String, PackageId> headByKey = new LinkedHashMap<>();
        for (PackageId pkg : headPackages) {
            headByKey.put(packageKey(pkg), pkg);
        }

        Map<PackageId, ChangeType> changes = new LinkedHashMap<>();

        for (Map.Entry<String, PackageId> entry : headByKey.entrySet()) {
            String key = entry.getKey();
            PackageId headPkg = entry.getValue();
            PackageId basePkg = baseByKey.get(key);

            if (basePkg == null) {
                changes.put(headPkg, ChangeType.ADDED);
            } else if (basePkg.version().equals(headPkg.version())) {
                changes.put(headPkg, ChangeType.UNCHANGED);
            } else {
                int cmp = compareVersions(basePkg.version(), headPkg.version());
                changes.put(headPkg, cmp < 0 ? ChangeType.UPGRADED : ChangeType.DOWNGRADED);
            }
        }

        for (Map.Entry<String, PackageId> entry : baseByKey.entrySet()) {
            if (!headByKey.containsKey(entry.getKey())) {
                changes.put(entry.getValue(), ChangeType.REMOVED);
            }
        }

        return changes;
    }

    private String packageKey(PackageId pkg) {
        return pkg.ecosystem().toLowerCase(Locale.ROOT) + ":" + pkg.name().toLowerCase(Locale.ROOT);
    }

    private int compareVersions(String v1, String v2) {
        String[] p1 = v1.replaceFirst("^[vV]", "").split("[^0-9A-Za-z]+");
        String[] p2 = v2.replaceFirst("^[vV]", "").split("[^0-9A-Za-z]+");
        int max = Math.max(p1.length, p2.length);
        for (int i = 0; i < max; i++) {
            String s1 = i < p1.length ? p1[i] : "0";
            String s2 = i < p2.length ? p2[i] : "0";
            int cmp = comparePart(s1, s2);
            if (cmp != 0) {
                return cmp;
            }
        }
        return v1.compareTo(v2);
    }

    private int comparePart(String a, String b) {
        boolean aNum = a.matches("\\d+");
        boolean bNum = b.matches("\\d+");
        if (aNum && bNum) {
            return Long.compare(Long.parseLong(a), Long.parseLong(b));
        }
        return a.compareToIgnoreCase(b);
    }
}