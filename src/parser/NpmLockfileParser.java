package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import core.PackageId;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Parses npm package-lock.json (v1, v2, and v3) lockfiles into PackageId lists.
 *
 * <p>Only packages installed from the registry are returned: the root project, workspace
 * packages, symlinked ({@code "link": true}) entries and v1 {@code file:} or Git dependencies
 * are skipped, since there is no registry version to check. An npm alias
 * ({@code "my-alias": "npm:real-pkg@1.0.0"}) is reported under the real package name.
 */
public class NpmLockfileParser implements LockfileParser {

    private static final String NODE_MODULES = "node_modules/";
    private static final Comparator<PackageId> ORDER =
            Comparator.comparing(PackageId::name).thenComparing(PackageId::version);

    private final ObjectMapper objectMapper;

    public NpmLockfileParser() {
        this(new ObjectMapper());
    }

    public NpmLockfileParser(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT).replace('\\', '/');
        return lower.equals("package-lock.json") || lower.endsWith("/package-lock.json");
    }

    @Override
    public List<PackageId> parse(String content) {
        return List.copyOf(read(content).keySet());
    }

    @Override
    public Map<PackageId, String> declaredLicenses(String content) {
        Map<PackageId, String> licenses = new LinkedHashMap<>();
        read(content).forEach((pkg, license) -> {
            if (!license.isEmpty()) {
                licenses.put(pkg, license);
            }
        });
        return licenses;
    }

    /** Returns each package in deterministic order with its declared license ("" if none). */
    private Map<PackageId, String> read(String content) {
        Map<PackageId, String> packages = new TreeMap<>(ORDER);
        if (content == null || content.isBlank()) {
            return packages;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(content);
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse package-lock.json", e);
        }
        JsonNode packagesNode = root.path("packages");
        if (packagesNode.isObject()) {
            parseV2V3Packages(packagesNode, packages);
        } else {
            parseV1Dependencies(root.path("dependencies"), packages);
        }
        return packages;
    }

    private void parseV2V3Packages(JsonNode packagesNode, Map<PackageId, String> target) {
        var fields = packagesNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String pathKey = entry.getKey();
            JsonNode value = entry.getValue();

            // "" is the root project; keys without node_modules/ are workspace sources.
            int idx = pathKey.lastIndexOf(NODE_MODULES);
            if (idx < 0 || !value.isObject() || value.path("link").asBoolean(false)) {
                continue;
            }
            String version = value.path("version").asText("").trim();
            if (version.isEmpty()) {
                continue;
            }
            // "name" is only written when it differs from the folder name (npm aliases).
            String name = value.path("name").asText("").trim();
            if (name.isEmpty()) {
                name = pathKey.substring(idx + NODE_MODULES.length()).trim();
            }
            if (!name.isEmpty()) {
                target.putIfAbsent(new PackageId("npm", name, version), license(value.path("license")));
            }
        }
    }

    private void parseV1Dependencies(JsonNode dependenciesNode, Map<PackageId, String> target) {
        if (!dependenciesNode.isObject()) {
            return;
        }
        var fields = dependenciesNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String name = entry.getKey().trim();
            JsonNode value = entry.getValue();
            String version = value.path("version").asText("").trim();

            if (version.startsWith("npm:")) {
                // Alias: "npm:real-name@1.2.3" (the real name may be scoped: "npm:@scope/pkg@1.2.3").
                String spec = version.substring(4);
                int at = spec.lastIndexOf('@');
                if (at > 0) {
                    name = spec.substring(0, at);
                    version = spec.substring(at + 1);
                }
            }
            // file:, link:, git+https:, github: and similar versions do not come from the registry.
            if (!name.isEmpty() && !version.isEmpty() && !version.contains(":") && !version.contains("/")) {
                target.putIfAbsent(new PackageId("npm", name, version), "");
            }
            parseV1Dependencies(value.path("dependencies"), target);
        }
    }

    /** Reads the "license" field: a string, or the legacy {"type": "MIT"} object form. */
    private static String license(JsonNode node) {
        if (node.isTextual()) {
            return node.asText().trim();
        }
        return node.path("type").asText("").trim();
    }
}
