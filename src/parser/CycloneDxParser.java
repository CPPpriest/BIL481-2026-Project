package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import core.PackageId;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Parses CycloneDX JSON SBOM files (primarily for Maven dependencies).
 *
 * <p>Components are read recursively, including nested {@code components}. The ecosystem and name
 * come from the component's package URL: {@code pkg:maven/group/artifact@1.0} becomes Maven
 * {@code group:artifact}, {@code pkg:npm/%40scope/name@1.0} becomes npm {@code @scope/name}, and
 * {@code pkg:pypi/name@1.0} becomes PyPI {@code name}. Components whose package URL names another
 * ecosystem are skipped, since the engines cover npm, PyPI and Maven only. A component without a
 * package URL is treated as Maven ({@code group:name}).
 */
public class CycloneDxParser implements LockfileParser {

    private static final Comparator<PackageId> ORDER = Comparator.comparing(PackageId::ecosystem)
            .thenComparing(PackageId::name)
            .thenComparing(PackageId::version);

    private final ObjectMapper objectMapper;

    public CycloneDxParser() {
        this(new ObjectMapper());
    }

    public CycloneDxParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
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
        return List.copyOf(read(content).keySet());
    }

    @Override
    public Map<PackageId, String> declaredLicenses(String content) {
        Map<PackageId, String> licenses = new LinkedHashMap<>();
        read(content).forEach((pkg, license) -> {
            if (license != null) {
                licenses.put(pkg, license);
            }
        });
        return licenses;
    }

    /** Returns each package, in deterministic order, with its declared license or {@code null}. */
    private Map<PackageId, String> read(String content) {
        Map<PackageId, String> packages = new TreeMap<>(ORDER);
        if (content == null || content.isBlank()) {
            return packages;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(content);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse CycloneDX SBOM JSON", e);
        }
        collect(root.path("components"), packages); // "" marks a package without a declared license
        packages.replaceAll((pkg, license) -> license.isEmpty() ? null : license);
        return packages;
    }

    private void collect(JsonNode components, Map<PackageId, String> target) {
        if (!components.isArray()) {
            return;
        }
        for (JsonNode comp : components) {
            PackageId pkg = toPackageId(comp);
            if (pkg != null) {
                String license = declaredLicense(comp.path("licenses"));
                // Keep the first declaration if the same package is listed twice.
                target.merge(pkg, license == null ? "" : license, (old, ignored) -> old);
            }
            collect(comp.path("components"), target);
        }
    }

    private PackageId toPackageId(JsonNode comp) {
        String name = text(comp, "name");
        String group = text(comp, "group");
        String version = text(comp, "version");
        String purl = text(comp, "purl");

        if (!purl.isEmpty()) {
            Purl parsed = Purl.parse(purl);
            if (parsed == null) {
                return null;
            }
            String ecosystem = switch (parsed.type()) {
                case "maven" -> "Maven";
                case "npm" -> "npm";
                case "pypi" -> "PyPI";
                default -> null;
            };
            if (ecosystem == null) {
                return null;
            }
            name = switch (ecosystem) {
                case "Maven" -> parsed.namespace().isEmpty() ? parsed.name() : parsed.namespace() + ":" + parsed.name();
                case "npm" -> parsed.namespace().isEmpty() ? parsed.name() : parsed.namespace() + "/" + parsed.name();
                default -> parsed.name();
            };
            if (version.isEmpty()) {
                version = parsed.version();
            }
            return name.isEmpty() || version.isEmpty() ? null : new PackageId(ecosystem, name, version);
        }

        if (name.isEmpty() || version.isEmpty()) {
            return null;
        }
        return new PackageId("Maven", group.isEmpty() ? name : group + ":" + name, version);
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
