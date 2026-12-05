package core;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Result of applying thresholds and suppression rules to raw findings (FR-6.1, FR-7.1).
 */
public record PolicyResult(
        List<Finding> evaluatedFindings,
        Set<String> suppressedIds,
        int exitCode,
        Map<Finding, Outcome> outcomes) {

    public PolicyResult {
        evaluatedFindings = evaluatedFindings == null ? List.of() : List.copyOf(evaluatedFindings);
        suppressedIds = suppressedIds == null ? Set.of() : Set.copyOf(suppressedIds);
        outcomes = Map.copyOf(outcomes);
    }

    public PolicyResult(List<Finding> evaluatedFindings, Set<String> suppressedIds, int exitCode) {
        this(evaluatedFindings, suppressedIds, exitCode, Map.of());
    }

    public Outcome outcome(Finding finding) {
        Outcome outcome = finding == null ? null : outcomes.get(finding);
        if (outcome != null) {
            return outcome;
        }
        boolean suppressed = finding != null && suppressedIds.contains(finding.id());
        return new Outcome(suppressed ? Status.SUPPRESSED : Status.ACTIVE, null);
    }

    public boolean isSuppressed(Finding finding) {
        return outcome(finding).status() == Status.SUPPRESSED;
    }

    public boolean isBlocked() {
        return exitCode == 1;
    }

    public enum Status {
        BLOCK, WARN, INFO, SUPPRESSED, ACTIVE
    }

    public record Outcome(Status status, SuppressionRule suppression) {
    }
}