package tr.edu.etu.bil481.yztr.core;

import java.util.List;
import java.util.Set;

/**
 * Result of applying thresholds and suppression rules to raw findings (FR-6.1, FR-7.1).
 * Keeps {@link Finding} immutable while tracking suppressed finding IDs and CLI exit code.
 */
public record PolicyResult(
        List<Finding> evaluatedFindings,
        Set<String> suppressedIds,
        int exitCode) {

    public PolicyResult {
        evaluatedFindings = evaluatedFindings == null ? List.of() : List.copyOf(evaluatedFindings);
        suppressedIds = suppressedIds == null ? Set.of() : Set.copyOf(suppressedIds);
    }

    public boolean isSuppressed(Finding finding) {
        return finding != null && suppressedIds.contains(finding.id());
    }

    public boolean isBlocked() {
        return exitCode == 1;
    }
}