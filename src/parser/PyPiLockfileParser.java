package parser;

import core.Finding;
import core.PackageId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Python requirements.txt, poetry.lock, and uv.lock files into PyPI PackageId lists.
 * Emits FR-1.2 warnings for unpinned entries in requirements.txt.
 */
public class PyPiLockfileParser implements LockfileParser {

    private static final Pattern PINNED_REQ = Pattern.compile("^([A-Za-z0-9_.-]+)(?:\\[[^]]+])?\\s*==\\s*([^\\s;]+)");
    private static final Pattern UNPINNED_REQ = Pattern.compile("^([A-Za-z0-9_.-]+)(?:\\[[^]]+])?(?:\\s*([<>!~]=?|===).*)?$");
    private static final Pattern TOML_KEY_VALUE = Pattern.compile("^\\s*(name|version)\\s*=\\s*\"([^\"]+)\"\\s*$");

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith("requirements.txt")
                || lower.endsWith("poetry.lock")
                || lower.endsWith("uv.lock");
    }

    @Override
    public List<PackageId> parse(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        Set<PackageId> packages = content.contains("[[package]]")
                ? parseTomlLock(content)
                : parseRequirementsTxt(content);

        return packages.stream()
                .sorted(Comparator.comparing(PackageId::name).thenComparing(PackageId::version))
                .toList();
    }

    @Override
    public List<Finding> collectWarnings(String content) {
        if (content == null || content.isBlank() || content.contains("[[package]]")) {
            return List.of();
        }
        List<Finding> warnings = new ArrayList<>();
        for (String rawLine : content.split("\\R")) {
            String line = stripCommentsAndMarkers(rawLine);
            if (line.isEmpty() || line.startsWith("-")) {
                continue;
            }
            if (!PINNED_REQ.matcher(line).find()) {
                Matcher unpinned = UNPINNED_REQ.matcher(line);
                if (unpinned.matches()) {
                    String name = unpinned.group(1).trim();
                    PackageId pkg = new PackageId("PyPI", name, "UNPINNED");
                    warnings.add(new Finding(
                            "UNPINNED-" + name.toLowerCase(Locale.ROOT),
                            pkg,
                            "PARSER",
                            "WARN",
                            "Dependency '" + name + "' is not strictly pinned with '==' in requirements.txt (FR-1.2)."
                    ));
                }
            }
        }
        return warnings;
    }

    private Set<PackageId> parseRequirementsTxt(String content) {
        Set<PackageId> packages = new LinkedHashSet<>();
        for (String rawLine : content.split("\\R")) {
            String line = stripCommentsAndMarkers(rawLine);
            if (line.isEmpty() || line.startsWith("-")) {
                continue;
            }
            Matcher pinned = PINNED_REQ.matcher(line);
            if (pinned.find()) {
                packages.add(new PackageId("PyPI", pinned.group(1).trim(), pinned.group(2).trim()));
                continue;
            }
            Matcher unpinned = UNPINNED_REQ.matcher(line);
            if (unpinned.matches()) {
                packages.add(new PackageId("PyPI", unpinned.group(1).trim(), "UNPINNED"));
            }
        }
        return packages;
    }

    private Set<PackageId> parseTomlLock(String content) {
        Set<PackageId> packages = new LinkedHashSet<>();
        boolean inPackageBlock = false;
        String currentName = null;
        String currentVersion = null;

        for (String rawLine : content.split("\\R")) {
            String line = rawLine.trim();
            if ("[[package]]".equals(line)) {
                addIfComplete(packages, currentName, currentVersion);
                inPackageBlock = true;
                currentName = null;
                currentVersion = null;
                continue;
            }
            if (line.startsWith("[")) {
                // Entered a nested section like [package.dependencies]
                continue;
            }
            if (!inPackageBlock) {
                continue;
            }
            Matcher kv = TOML_KEY_VALUE.matcher(line);
            if (kv.matches()) {
                if ("name".equals(kv.group(1))) {
                    currentName = kv.group(2).trim();
                } else if ("version".equals(kv.group(1))) {
                    currentVersion = kv.group(2).trim();
                }
            }
        }
        addIfComplete(packages, currentName, currentVersion);
        return packages;
    }

    private void addIfComplete(Set<PackageId> packages, String name, String version) {
        if (name != null && !name.isEmpty() && version != null && !version.isEmpty()) {
            packages.add(new PackageId("PyPI", name, version));
        }
    }

    private String stripCommentsAndMarkers(String rawLine) {
        String line = rawLine;
        int commentIdx = line.indexOf('#');
        if (commentIdx >= 0) {
            line = line.substring(0, commentIdx);
        }
        int markerIdx = line.indexOf(';');
        if (markerIdx >= 0) {
            line = line.substring(0, markerIdx);
        }
        return line.trim();
    }
}