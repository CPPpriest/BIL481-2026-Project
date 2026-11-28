package tr.edu.etu.bil481.yztr.core;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Time-bounded manual suppression rule parsed from yztr-policy.yml (FR-6.1, UC-4).
 */
public record SuppressionRule(
        String findingId,
        String packageName,
        LocalDate expiresAt,
        String reason) {

    public SuppressionRule {
        Objects.requireNonNull(findingId, "findingId must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        packageName = packageName == null ? "" : packageName.trim();
        reason = reason == null ? "" : reason.trim();
    }

    /**
     * Returns true while {@code today <= expiresAt} (UC-4 active suppression rule).
     */
    public boolean isActive(LocalDate today) {
        Objects.requireNonNull(today, "today must not be null");
        return !today.isAfter(expiresAt);
    }
}