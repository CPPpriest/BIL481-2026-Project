import { describe, expect, test } from 'vitest';
import type { StoreItemJson } from '../api';
import { tierProgress } from '../tiers';
import { cardLabel, cardState, rejectionMessage } from './cardState';

// The eight items of server/src/db/seed.sql.
const ITEMS: StoreItemJson[] = [
  { id: 1, name: 'Floor lamp', type: 'furniture', cost: 80, tier: 1 },
  { id: 2, name: 'Bookshelf', type: 'furniture', cost: 120, tier: 1 },
  { id: 3, name: 'Wooden desk', type: 'furniture', cost: 300, tier: 2 },
  { id: 4, name: 'Armchair', type: 'furniture', cost: 450, tier: 2 },
  { id: 5, name: 'Grand piano', type: 'furniture', cost: 3000, tier: 4 },
  { id: 6, name: 'Hoodie', type: 'clothing', cost: 60, tier: 1 },
  { id: 7, name: 'Sneakers', type: 'clothing', cost: 200, tier: 2 },
  { id: 8, name: 'Winter coat', type: 'clothing', cost: 900, tier: 3 },
];

const labels = (user: { points: number; tier: number }, owned: number[]) =>
  ITEMS.map((item) => cardLabel(cardState(item, user, new Set(owned))));

describe('Item card states (AC-3.2, expected cards of AT-3)', () => {
  test('user A before buying: 500 points, Tier 2', () => {
    expect(labels({ points: 500, tier: 2 }, [])).toEqual([
      'Buy', 'Buy', 'Buy', 'Buy', 'Tier 4 required', 'Buy', 'Buy', 'Tier 3 required',
    ]);
  });

  test('user A after buying the Wooden desk: 200 points; an item that costs exactly the points can be bought', () => {
    expect(labels({ points: 200, tier: 2 }, [3])).toEqual([
      'Buy', 'Buy', 'Owned', 'Not enough points', 'Tier 4 required', 'Buy', 'Buy', 'Tier 3 required',
    ]);
  });

  test('the rules are checked in the order owned, tier, points', () => {
    // An owned item stays Owned even if the tier or the points would not allow it.
    expect(cardLabel(cardState(ITEMS[4], { points: 0, tier: 1 }, new Set([5])))).toBe('Owned');
    // A locked tier is shown before missing points (user C: 950 points, Tier 2, Winter coat).
    expect(cardLabel(cardState(ITEMS[7], { points: 100, tier: 2 }, new Set()))).toBe('Tier 3 required');
    expect(cardLabel(cardState(ITEMS[7], { points: 950, tier: 2 }, new Set()))).toBe('Tier 3 required');
  });

  test('a rejection message names the cost and the balance', () => {
    expect(rejectionMessage('NOT_ENOUGH_POINTS', ITEMS[3], 225)).toBe('Not enough points (need 450, have 225).');
    expect(rejectionMessage('TIER_LOCKED', ITEMS[7], 950)).toBe('Tier 3 required.');
    // The server had a lower balance than the screen: no wrong numbers are shown.
    expect(rejectionMessage('NOT_ENOUGH_POINTS', ITEMS[1], 200)).toBe('Not enough points.');
  });
});

describe('Tier bar (FR-9, Design Document 2.4)', () => {
  test('shows the lifetime points needed for the next tier', () => {
    expect(tierProgress(2, 225)).toMatchObject({ nextTier: 3, nextThreshold: 1000 });
    expect(tierProgress(2, 500).fraction).toBe(0.375);
    expect(tierProgress(1, 150)).toMatchObject({ nextTier: 2, nextThreshold: 200, fraction: 0.75 });
    expect(tierProgress(4, 3200)).toEqual({ tier: 4, nextTier: null, nextThreshold: null, fraction: 1 });
  });
});
