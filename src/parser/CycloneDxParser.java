package parser;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import core.PackageId;
import core.VersionOrder;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Reads CycloneDX JSON components from Maven, npm and PyPI, including nested components.
 * Package URLs supply registry coordinates and can supply the version when omitted.
 */
public class CycloneDxParser implements LockfileParser {

    private final ObjectReader reader;

    public CycloneDxParser() {
        this(new ObjectMapper());
    }

    public CycloneDxParser(ObjectMapper objectMapper) {
        this.reader = objectMapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith("bom.json")
                || lower.endsWith("sbom.json")
                || (lower.contains("cyclonedx") && lower.endsWith(".json"));
    }

    @Override
    public List<PackageId> parse(String content) {
        return componentsAndLicenses(content).keySet().stream()
                .sorted(Comparator.comparing(PackageId::ecosystem)
                        .thenComparing(PackageId::name)
                        .thenComparing(PackageId::version))
                .toList();
    }

    @Override
    public List<PackageId> parse(String fileName, String content) {
        if (content.isBlank()) {
            throw new IllegalArgumentException("Empty CycloneDX SBOM");
        }
        return parse(content);
    }

    @Override
    public Map<PackageId, String> declaredLicenses(String content) {
        Map<PackageId, String> declared = new LinkedHashMap<>();
        componentsAndLicenses(content).forEach((pkg, licenses) -> {
            if (licenses.size() == 1) {
                declared.put(pkg, licenses.iterator().next());
            }
        });
        return declared;
    }

    private Map<PackageId, Set<String>> componentsAndLicenses(String content) {
        if (content == null || content.isBlank()) {
            return Map.of();
        }
        try {
            JsonNode root = reader.readTree(content);
            if (!root.isObject() || (!root.has("components") && !"CycloneDX".equals(root.path("bomFormat").asText()))) {
                throw new IllegalArgumentException("Expected a CycloneDX JSON SBOM.");
            }
            JsonNode components = root.get("components");
            if (components == null) {
                return Map.of();
            }
            if (!components.isArray()) {
                throw new IllegalArgumentException("CycloneDX 'components' must be an array.");
            }
            Map<PackageId, Set<String>> packages = new LinkedHashMap<>();
            ArrayDeque<JsonNode> pending = new ArrayDeque<>();
            components.forEach(pending::addLast);
            while (!pending.isEmpty()) {
                JsonNode comp = pending.removeFirst();
                JsonNode children = comp.path("components");
                if (children.isArray()) {
                    children.forEach(pending::addLast);
                }
                PackageId pkg = componentId(comp);
                if (pkg != null && pkg.hasRegistryName() && pkg.hasResolvedVersion()) {
                    Set<String> declarations = packages.computeIfAbsent(pkg, ignored -> new LinkedHashSet<>());
                    String license = declaredLicense(comp.path("licenses"));
                    if (license != null) {
                        declarations.add(license);
                    }
                }
            }
            return packages;
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse CycloneDX SBOM JSON", e);
        }
    }

    private PackageId componentId(JsonNode component) {
        String version = text(component, "version");
        String purl = text(component, "purl");
        if (purl.isEmpty()) {
            String group = text(component, "group");
            String name = text(component, "name");
            return group.isEmpty() || name.isEmpty() ? null : new PackageId("Maven", group + ":" + name, version);
        }

        Purl coordinate = Purl.parse(purl);
        if (coordinate == null) {
            return null;
        }
        if (version.isEmpty()) {
            version = coordinate.version();
        }
        String name = coordinate.name();
        String namespace = coordinate.namespace();
        return switch (coordinate.type()) {
            case "npm" -> VersionOrder.isNpmVersion(version)
                    ? new PackageId("npm", namespace.isEmpty() ? name : namespace + "/" + name, version) : null;
            case "pypi" -> namespace.isEmpty() && VersionOrder.isPythonVersion(version)
                    ? new PackageId("PyPI", name, version) : null;
            case "maven" -> namespace.isEmpty() ? null : new PackageId("Maven", namespace + ":" + name, version);
            default -> null;
        };
    }

    /**
     * Joins a component's license declarations into one SPDX expression. A declared
     * {@code expression} is used as is; several license entries are combined with AND,
     * since the component ships under all of them.
     */
    private static String declaredLicense(JsonNode licenses) {
        if (!licenses.isArray()) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (JsonNode entry : licenses) {
            String expression = text(entry, "expression");
            if (!expression.isEmpty()) {
                return expression;
            }
            JsonNode license = entry.path("license");
            String id = text(license, "id");
            String value = id.isEmpty() ? text(license, "name") : id;
            if (!value.isEmpty() && !parts.contains(value)) {
                parts.add(value);
            }
        }
        if (parts.isEmpty()) {
            return null;
        }
        return parts.size() == 1 ? parts.get(0)
                : String.join(" AND ", parts.stream().map(p -> p.contains(" ") ? "(" + p + ")" : p).toList());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() ? value.asText().trim() : "";
    }

    /** The parts of a package URL ({@code pkg:type/namespace/name@version?qualifiers#subpath}) used here. */
    private record Purl(String type, String namespace, String name, String version) {

        static Purl parse(String purl) {
            if (!purl.regionMatches(true, 0, "pkg:", 0, 4)) {
                return null;
            }
            String rest = purl.substring(4);
            rest = cut(rest, '#');
            rest = cut(rest, '?');
            while (rest.startsWith("/")) {
                rest = rest.substring(1);
            }
            String version = "";
            int at = rest.lastIndexOf('@');
            if (at > rest.lastIndexOf('/')) {
                version = decode(rest.substring(at + 1));
                rest = rest.substring(0, at);
            }
            String[] segments = rest.split("/");
            if (segments.length < 2) {
                return null;
            }
            String type = segments[0].toLowerCase(Locale.ROOT);
            List<String> namespace = new ArrayList<>();
            for (int i = 1; i < segments.length - 1; i++) {
                if (!segments[i].isEmpty()) {
                    namespace.add(decode(segments[i]));
                }
            }
            return new Purl(type, String.join("/", namespace), decode(segments[segments.length - 1]), version);
        }

        private static String cut(String value, char marker) {
            int idx = value.indexOf(marker);
            return idx >= 0 ? value.substring(0, idx) : value;
        }

        private static String decode(String value) {
            // Package URLs percent-encode, but never use '+' for a space.
            return URLDecoder.decode(value.replace("+", "%2B"), StandardCharsets.UTF_8).trim();
        }
    }
}
