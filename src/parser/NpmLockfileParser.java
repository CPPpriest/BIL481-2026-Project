package parser;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import core.Finding;
import core.PackageId;
import core.VersionOrder;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Parses npm v1, v2 and v3 lockfiles, including aliases, nested versions and declared licenses. */
public class NpmLockfileParser implements LockfileParser {

    private final ObjectReader reader;

    public NpmLockfileParser() {
        this(new ObjectMapper());
    }

    public NpmLockfileParser(ObjectMapper objectMapper) {
        this.reader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.replace('\\', '/').toLowerCase(Locale.ROOT);
        return lower.equals("package-lock.json") || lower.endsWith("/package-lock.json");
    }

    @Override
    public List<PackageId> parse(String content) {
        return sortedPackages(readPackages(content)).stream().filter(PackageId::hasResolvedVersion).toList();
    }

    @Override
    public List<PackageId> parse(String fileName, String content) {
        if (content.isBlank()) {
            throw new IllegalArgumentException("Empty package-lock.json");
        }
        return sortedPackages(readPackages(content));
    }

    private List<PackageId> sortedPackages(Map<PackageId, Set<String>> packages) {
        return packages.keySet().stream()
                .sorted(Comparator.comparing(PackageId::name).thenComparing(PackageId::version))
                .toList();
    }

    @Override
    public Map<PackageId, String> declaredLicenses(String content) {
        Map<PackageId, String> declarations = new LinkedHashMap<>();
        readPackages(content).forEach((pkg, licenses) -> {
            if (pkg.hasResolvedVersion() && licenses.size() == 1) {
                declarations.put(pkg, licenses.iterator().next());
            }
        });
        return declarations;
    }

    @Override
    public List<Finding> collectWarnings(String content) {
        return readPackages(content).keySet().stream()
                .filter(pkg -> !pkg.hasResolvedVersion() || !pkg.hasRegistryName())
                .map(ignored -> new Finding("NPM-UNRESOLVED", new PackageId("npm", "package-lock", PackageId.UNPINNED),
                        "PARSER", "WARN", "Some npm dependencies have no resolved registry package name and version."))
                .distinct()
                .toList();
    }

    private Map<PackageId, Set<String>> readPackages(String content) {
        if (content == null || content.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = reader.readTree(content);
            if (!root.isObject()) {
                throw new IllegalArgumentException("package-lock.json must be a JSON object.");
            }
            Map<PackageId, Set<String>> result = new LinkedHashMap<>();
            JsonNode packages = root.get("packages");
            if (packages != null) {
                if (!packages.isObject()) {
                    throw new IllegalArgumentException("The npm lockfile 'packages' field must be an object.");
                }
                packages.properties().forEach(entry -> {
                    String installedName = packageAt(entry.getKey());
                    JsonNode item = entry.getValue();
                    if (installedName != null && item.isObject() && !item.path("link").asBoolean()) {
                        String name = item.path("name").asText("").trim();
                        addPackage(result, name.isEmpty() ? installedName : name, item);
                    }
                });
                return result;
            }

            JsonNode dependencies = root.get("dependencies");
            if (dependencies != null && dependencies.isObject()) {
                parseV1Dependencies(dependencies, result);
            } else if (dependencies != null || root.path("lockfileVersion").asInt() != 1) {
                throw new IllegalArgumentException("Expected npm packages or v1 dependencies in package-lock.json.");
            }
            return result;
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse package-lock.json", e);
        }
    }

    private void parseV1Dependencies(JsonNode dependencies, Map<PackageId, Set<String>> result) {
        dependencies.properties().forEach(entry -> {
            JsonNode item = entry.getValue();
            addPackage(result, entry.getKey(), item);
            JsonNode children = item.path("dependencies");
            if (children.isObject()) {
                parseV1Dependencies(children, result);
            }
        });
    }

    private void addPackage(Map<PackageId, Set<String>> result, String name, JsonNode item) {
        String version = item.path("version").asText("").trim();
        if (version.startsWith("npm:")) {
            int separator = version.lastIndexOf('@');
            if (separator > 4) {
                name = version.substring(4, separator);
                version = version.substring(separator + 1);
            }
        }

        PackageId pkg = new PackageId("npm", name.trim(), version);
        boolean resolved = pkg.hasRegistryName() && pkg.hasResolvedVersion() && VersionOrder.isNpmVersion(version);
        if (!resolved) {
            // Keep a warning marker, without treating a path or Git checkout as a registry dependency.
            result.putIfAbsent(new PackageId("npm", pkg.name(), PackageId.UNPINNED), Set.of());
            return;
        }
        Set<String> declarations = result.computeIfAbsent(pkg, ignored -> new LinkedHashSet<>());
        JsonNode license = item.path("license");
        String declaration = (license.isTextual() ? license.asText() : license.path("type").asText("")).trim();
        if (!declaration.isEmpty()) {
            declarations.add(declaration);
        }
    }

    private String packageAt(String path) {
        String marker = "node_modules/";
        int nested = path.lastIndexOf("/" + marker);
        if (nested >= 0) {
            return path.substring(nested + 1 + marker.length());
        }
        return path.startsWith(marker) ? path.substring(marker.length()) : null;
    }
}
