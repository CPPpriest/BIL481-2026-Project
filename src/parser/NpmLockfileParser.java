package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import core.PackageId;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Parses npm package-lock.json (v1, v2, and v3) lockfiles into PackageId lists.
 */
public class NpmLockfileParser implements LockfileParser {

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
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.equals("package-lock.json") || lower.endsWith("/package-lock.json");
    }

    @Override
    public List<PackageId> parse(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(content);
            Set<PackageId> packages = new LinkedHashSet<>();

            JsonNode packagesNode = root.get("packages");
            if (packagesNode != null && packagesNode.isObject()) {
                parseV2V3Packages(packagesNode, packages);
            } else {
                JsonNode dependenciesNode = root.get("dependencies");
                if (dependenciesNode != null && dependenciesNode.isObject()) {
                    parseV1Dependencies(dependenciesNode, packages);
                }
            }

            return packages.stream()
                    .sorted(Comparator.comparing(PackageId::name).thenComparing(PackageId::version))
                    .toList();
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse package-lock.json", e);
        }
    }

    private void parseV2V3Packages(JsonNode packagesNode, Set<PackageId> target) {
        var fields = packagesNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String pathKey = entry.getKey();
            JsonNode value = entry.getValue();

            if (pathKey.isEmpty() || !value.isObject()) {
                continue;
            }
            String version = value.path("version").asText("").trim();
            if (version.isEmpty()) {
                continue;
            }
            String name = value.path("name").asText("").trim();
            if (name.isEmpty()) {
                name = extractPackageNameFromPath(pathKey);
            }
            if (!name.isEmpty()) {
                target.add(new PackageId("npm", name, version));
            }
        }
    }

    private void parseV1Dependencies(JsonNode dependenciesNode, Set<PackageId> target) {
        var fields = dependenciesNode.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> entry = fields.next();
            String name = entry.getKey().trim();
            JsonNode value = entry.getValue();
            String version = value.path("version").asText("").trim();
            if (!name.isEmpty() && !version.isEmpty()) {
                target.add(new PackageId("npm", name, version));
            }
            JsonNode nested = value.get("dependencies");
            if (nested != null && nested.isObject()) {
                parseV1Dependencies(nested, target);
            }
        }
    }

    private String extractPackageNameFromPath(String pathKey) {
        String marker = "node_modules/";
        int idx = pathKey.lastIndexOf(marker);
        if (idx >= 0) {
            return pathKey.substring(idx + marker.length()).trim();
        }
        return pathKey.trim();
    }
}