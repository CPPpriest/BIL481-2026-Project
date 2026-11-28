package tr.edu.etu.bil481.yztr.core;

import java.util.List;
import java.util.Objects;

/**
 * Immutable policy configuration loaded from yztr-policy.yml (FR-6.1).
 */
public record PolicyConfig(
        String projectLicense,
        String distributionMode,
        String blockThreshold,
        String warnThreshold,
        double typosquatThreshold,
        List<SuppressionRule> suppressions) {

    public PolicyConfig {
        Objects.requireNonNull(projectLicense, "projectLicense must not be null");
        Objects.requireNonNull(distributionMode, "distributionMode must not be null");
        blockThreshold = blockThreshold == null ? "HIGH" : blockThreshold;
        warnThreshold = warnThreshold == null ? "MEDIUM" : warnThreshold;
        suppressions = suppressions == null ? List.of() : List.copyOf(suppressions);
    }
}