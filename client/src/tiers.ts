/**
 * Lifetime points needed for each tier (FR-9): Tier 1 = 0, Tier 2 = 200,
 * Tier 3 = 1000, Tier 4 = 3000. The same values as server/src/points/TierPolicy.ts;
 * the server decides the tier, the client uses these values only for the tier bar.
 */
export const TIER_THRESHOLDS = [0, 200, 1000, 3000];

export interface TierProgress {
  tier: number;
  /** The next tier, or null at the highest tier. */
  nextTier: number | null;
  /** Lifetime points needed for the next tier, or null at the highest tier. */
  nextThreshold: number | null;
  /** 0 to 1: how far the user is from the current tier to the next one. */
  fraction: number;
}

export function tierProgress(tier: number, lifetimePoints: number): TierProgress {
  if (tier >= TIER_THRESHOLDS.length) {
    return { tier, nextTier: null, nextThreshold: null, fraction: 1 };
  }
  const current = TIER_THRESHOLDS[tier - 1] ?? 0;
  const next = TIER_THRESHOLDS[tier];
  const fraction = Math.min(1, Math.max(0, (lifetimePoints - current) / (next - current)));
  return { tier, nextTier: tier + 1, nextThreshold: next, fraction };
}
