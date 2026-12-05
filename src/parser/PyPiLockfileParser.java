package parser;

import core.Finding;
import core.PackageId;
import core.VersionOrder;
import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlTable;

import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Reads pinned pip requirements and package tables in Poetry and uv lockfiles. */
public class PyPiLockfileParser implements LockfileParser {

    private static final String REQUIREMENT_NAME = "([A-Za-z0-9](?:[A-Za-z0-9._-]*[A-Za-z0-9])?)";
    private static final Pattern REQUIREMENT = Pattern.compile(
            "^" + REQUIREMENT_NAME + "(?:\\s*\\[[^\\]]*])?(?=\\s|[<>=!~@]|$)\\s*(.*)$");
    private static final Pattern EXACT_SPECIFIER = Pattern.compile("^(?:===|==)\\s*([^\\s*,;]+)$");
    private static final Pattern PACKAGE_TABLE = Pattern.compile("(?m)^\\h*\\[\\[\\h*package\\h*]]");
    private static final Set<String> NON_REGISTRY_SOURCES = Set.of(
            "git", "url", "path", "directory", "file", "editable", "virtual");
    private static final Pattern INCLUDE = Pattern.compile("^(?:-[rc]\\s*[^\\s]+|--(?:requirement|constraint)(?:[=\\s].+)?)$");
    private static final Pattern REQUIREMENTS_FILE = Pattern.compile("(^|/)requirements[-_.][^/]+\\.txt$");

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.replace('\\', '/').toLowerCase(Locale.ROOT);
        return lower.endsWith("requirements.txt") || REQUIREMENTS_FILE.matcher(lower).find() || isTomlLock(lower);
    }

    @Override
    public List<PackageId> parse(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        if (PACKAGE_TABLE.matcher(content).find()) {
            return parseTomlLock(content);
        }
        return parseRequirements(content).packages().stream().filter(PackageId::hasResolvedVersion).toList();
    }

    @Override
    public List<PackageId> parse(String fileName, String content) {
        return isTomlLock(fileName) ? parseTomlLock(content) : parseRequirements(content).packages();
    }

    @Override
    public List<Finding> collectWarnings(String content) {
        return content == null || PACKAGE_TABLE.matcher(content).find() ? List.of() : parseRequirements(content).warnings();
    }

    @Override
    public List<Finding> collectWarnings(String fileName, String content) {
        return isTomlLock(fileName) ? List.of() : parseRequirements(content).warnings();
    }

    private boolean isTomlLock(String value) {
        String lower = value.replace('\\', '/').toLowerCase(Locale.ROOT);
        return lower.equals("poetry.lock") || lower.endsWith("/poetry.lock")
                || lower.equals("uv.lock") || lower.endsWith("/uv.lock");
    }

    private Requirements parseRequirements(String content) {
        Set<PackageId> packages = new LinkedHashSet<>();
        Map<String, Finding> warnings = new LinkedHashMap<>();
        String logicalLines = content.replaceFirst("^\\uFEFF", "").replaceAll("\\\\\\h*\\R", " ");
        for (String raw : logicalLines.split("\\R")) {
            String line = raw.replaceFirst("(^|\\s)#.*$", "").split(";", 2)[0].strip();
            if (line.isEmpty()) {
                continue;
            }
            if (INCLUDE.matcher(line).matches()) {
                warnings.putIfAbsent("REQUIREMENTS-INCLUDE", warning("REQUIREMENTS-INCLUDE", "requirements",
                        "An included requirements or constraints file was not expanded. Select its dependency files explicitly."));
                continue;
            }
            if (line.startsWith("-") && !line.startsWith("-e ") && !line.startsWith("--editable")) {
                continue;
            }

            var entry = REQUIREMENT.matcher(line);
            if (entry.matches()) {
                String name = entry.group(1);
                String specifiers = entry.group(2).split("\\s+--", 2)[0];
                String version = pinnedVersion(specifiers);
                PackageId pkg = new PackageId("PyPI", name, version == null ? PackageId.UNPINNED : version);
                packages.add(pkg);
                if (!pkg.hasResolvedVersion()) {
                    String id = "UNPINNED-" + pkg.normalizedName();
                    warnings.putIfAbsent(id, warning(id, name,
                            "Dependency '" + name + "' does not specify one pinned registry version."));
                }
                continue;
            }
            warnings.putIfAbsent("REQUIREMENTS-UNRESOLVED", warning("REQUIREMENTS-UNRESOLVED", "requirements",
                    "Some requirements have no resolved registry package name and version."));
        }
        return new Requirements(sorted(packages), List.copyOf(warnings.values()));
    }

    private String pinnedVersion(String specifiers) {
        if (specifiers.startsWith("@")) {
            return null;
        }
        String pinned = null;
        for (String specifier : specifiers.split(",")) {
            var exact = EXACT_SPECIFIER.matcher(specifier.strip());
            if (exact.matches()) {
                String version = exact.group(1);
                if (!VersionOrder.isPythonVersion(version)
                        || !new PackageId("PyPI", "requirements", version).hasResolvedVersion()
                        || (pinned != null && VersionOrder.compare("PyPI", pinned, version) != 0)) {
                    return null;
                }
                pinned = version;
            }
        }
        return pinned;
    }

    private List<PackageId> parseTomlLock(String content) {
        var result = Toml.parse(content);
        if (result.hasErrors()) {
            throw new IllegalArgumentException("Malformed Poetry or uv lockfile at " + result.errors().getFirst().position());
        }
        TomlArray packages = result.getArray("package");
        if (packages == null) {
            if (result.contains("metadata") || result.contains("version")) {
                return List.of();
            }
            throw new IllegalArgumentException("Expected a Poetry or uv lockfile with package tables.");
        }

        Set<PackageId> resolved = new LinkedHashSet<>();
        for (int i = 0; i < packages.size(); i++) {
            if (!(packages.get(i) instanceof TomlTable table)) {
                throw new IllegalArgumentException("Invalid package entry in Poetry or uv lockfile.");
            }
            TomlTable source = table.getTable("source");
            if (source != null) {
                String type = source.getString("type");
                boolean nonRegistry = type == null
                        ? source.keySet().stream().anyMatch(NON_REGISTRY_SOURCES::contains)
                        : NON_REGISTRY_SOURCES.contains(type);
                if (nonRegistry) {
                    continue;
                }
            }
            PackageId pkg = new PackageId("PyPI", table.getString("name"), table.getString("version"));
            if (!pkg.hasRegistryName() || !pkg.hasResolvedVersion() || !VersionOrder.isPythonVersion(pkg.version())) {
                throw new IllegalArgumentException("A Poetry or uv package has a missing or invalid name or version.");
            }
            resolved.add(pkg);
        }
        return sorted(resolved);
    }

    private Finding warning(String id, String name, String message) {
        return new Finding(id, new PackageId("PyPI", name, PackageId.UNPINNED), "PARSER", "WARN", message);
    }

    private List<PackageId> sorted(Set<PackageId> packages) {
        return packages.stream().sorted(Comparator.comparing(PackageId::name).thenComparing(PackageId::version)).toList();
    }

    private record Requirements(List<PackageId> packages, List<Finding> warnings) {
    }
}
