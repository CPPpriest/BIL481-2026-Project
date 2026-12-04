package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import core.PackageId;

import java.io.IOException;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Parses CycloneDX JSON SBOM files (primarily for Maven dependencies).
 */
public class CycloneDxParser implements LockfileParser {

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
        if (content == null || content.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = objectMapper.readTree(content);
            JsonNode components = root.get("components");
            if (components == null || !components.isArray()) {
                return List.of();
            }

            Set<PackageId> packages = new LinkedHashSet<>();
            for (JsonNode comp : components) {
                String name = comp.path("name").asText("").trim();
                String version = comp.path("version").asText("").trim();
                String group = comp.path("group").asText("").trim();
                String purl = comp.path("purl").asText("").trim();

                if (name.isEmpty() || version.isEmpty()) {
                    continue;
                }

                String ecosystem = resolveEcosystem(purl);
                String fullName = ("Maven".equals(ecosystem) && !group.isEmpty())
                        ? group + ":" + name
                        : name;

                packages.add(new PackageId(ecosystem, fullName, version));
            }

            return packages.stream()
                    .sorted(Comparator.comparing(PackageId::ecosystem)
                            .thenComparing(PackageId::name)
                            .thenComparing(PackageId::version))
                    .toList();
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to parse CycloneDX SBOM JSON", e);
        }
    }

    private String resolveEcosystem(String purl) {
        String lower = purl.toLowerCase(Locale.ROOT);
        if (lower.startsWith("pkg:npm/")) {
            return "npm";
        }
        if (lower.startsWith("pkg:pypi/")) {
            return "PyPI";
        }
        return "Maven";
    }
}