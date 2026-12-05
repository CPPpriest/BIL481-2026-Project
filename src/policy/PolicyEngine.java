package policy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import core.Finding;
import core.PolicyConfig;
import core.PolicyResult;
import core.SuppressionRule;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Loads {@code yztr-policy.yml}, applies time-bounded suppression rules, and computes
 * final CLI exit codes (0 = pass, 1 = policy block) (UC-4, FR-6.1, FR-7.1).
 */
public class PolicyEngine {

    private final ObjectMapper yamlMapper;

    public PolicyEngine() {
        this.yamlMapper = new ObjectMapper(new YAMLFactory());
    }

    public PolicyConfig loadPolicy(Path policyPath) {
        Objects.requireNonNull(policyPath, "policyPath must not be null");
        if (!Files.exists(policyPath)) {
            throw new PolicyConfigurationException("Policy file not found: " + policyPath);
        }
        try {
            return parsePolicyYaml(Files.readString(policyPath));
        } catch (IOException e) {
            throw new PolicyConfigurationException("Failed to read policy file: " + policyPath, e);
        }
    }

    public PolicyConfig parsePolicyYaml(String yamlContent) {
        if (yamlContent == null || yamlContent.isBlank()) {
            throw new PolicyConfigurationException("Policy YAML content is empty.");
        }
        try {
            JsonNode root = yamlMapper.readTree(yamlContent);
            if (root == null || !root.isObject()) {
                throw new PolicyConfigurationException("Invalid yztr-policy.yml structure.");
            }

            String projectLicense = readText(root, "project_license", "projectLicense");
            String distributionMode = readText(root, "distribution_mode", "distributionMode");
            if (projectLicense == null || distributionMode == null) {
                throw new PolicyConfigurationException(
                        "yztr-policy.yml must define 'project_license' and 'distribution_mode'.");
            }

            String blockThreshold = readText(root, "block_threshold", "blockThreshold");
            String warnThreshold = readText(root, "warn_threshold", "warnThreshold");
            double typosquatThreshold = root.has("typosquat_threshold")
                    ? root.get("typosquat_threshold").asDouble(2.0)
                    : root.path("typosquatThreshold").asDouble(2.0);

            List<SuppressionRule> rules = new ArrayList<>();
            JsonNode suppressionsNode = root.get("suppressions");
            if (suppressionsNode != null && suppressionsNode.isArray()) {
                for (JsonNode item : suppressionsNode) {
                    String findingId = readText(item, "finding_id", "findingId");
                    String packageName = readText(item, "package_name", "packageName");
                    String expiresAtRaw = readText(item, "expires_at", "expiresAt");
                    String reason = readText(item, "reason", "reason");

                    if (findingId == null || expiresAtRaw == null) {
                        throw new PolicyConfigurationException(
                                "Each suppression rule requires 'finding_id' and 'expires_at'.");
                    }
                    LocalDate expiresAt = LocalDate.parse(expiresAtRaw);
                    rules.add(new SuppressionRule(findingId, packageName, expiresAt, reason));
                }
            }

            return new PolicyConfig(
                    projectLicense,
                    distributionMode,
                    blockThreshold,
                    warnThreshold,
                    typosquatThreshold,
                    rules
            );
        } catch (IOException | DateTimeParseException e) {
            throw new PolicyConfigurationException("Failed to parse yztr-policy.yml: " + e.getMessage(), e);
        }
    }

    public PolicyResult evaluate(List<Finding> findings, PolicyConfig config, LocalDate today) {
        Objects.requireNonNull(findings, "findings must not be null");
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(today, "today must not be null");

        Set<String> suppressedIds = new LinkedHashSet<>();
        int blockRank = severityRank(config.blockThreshold());
        boolean blocked = false;

        for (Finding finding : findings) {
            boolean suppressed = isMatchedByActiveRule(finding, config.suppressions(), today);
            if (suppressed) {
                suppressedIds.add(finding.id());
                continue;
            }
            if (severityRank(finding.severity()) >= blockRank) {
                blocked = true;
            }
        }

        return new PolicyResult(findings, suppressedIds, blocked ? 1 : 0);
    }

    private boolean isMatchedByActiveRule(Finding finding, List<SuppressionRule> rules, LocalDate today) {
        for (SuppressionRule rule : rules) {
            if (!rule.isActive(today)) {
                continue;
            }
            boolean idMatches = rule.findingId().equalsIgnoreCase(finding.id());
            boolean packageMatches = rule.packageName().isEmpty()
                    || rule.packageName().equalsIgnoreCase(finding.packageId().name());
            if (idMatches && packageMatches) {
                return true;
            }
        }
        return false;
    }

    private int severityRank(String severity) {
        if (severity == null) {
            return 0;
        }
        return switch (severity.trim().toUpperCase(Locale.ROOT)) {
            case "CRITICAL" -> 4;
            case "HIGH" -> 3;
            case "MEDIUM", "WARN", "WARNING" -> 2;
            case "LOW" -> 1;
            default -> 0;
        };
    }

    private String readText(JsonNode node, String snakeKey, String camelKey) {
        JsonNode target = node.has(snakeKey) ? node.get(snakeKey) : node.get(camelKey);
        if (target == null || target.isNull()) {
            return null;
        }
        String text = target.asText("").trim();
        return text.isEmpty() ? null : text;
    }

    public static class PolicyConfigurationException extends RuntimeException {
        public PolicyConfigurationException(String message) {
            super(message);
        }

        public PolicyConfigurationException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
