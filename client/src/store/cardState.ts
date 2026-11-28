import type { StoreItemJson } from '../api';

/** The four item card states of the store wireframe (Design Document 2.4, AC-3.2). */
export type CardState =
  | { kind: 'BUY' }
  | { kind: 'OWNED' }
  | { kind: 'TIER_LOCKED'; tier: number }
  | { kind: 'NOT_ENOUGH_POINTS' };

/**
 * The state of an item card for the user. The rules are checked in the same
 * order as StoreService.canPurchase() on the server: owned, tier, points.
 * The card only helps the user; the server checks the rules again for every purchase.
 */
export function cardState(item: StoreItemJson, user: { points: number; tier: number }, ownedIds: ReadonlySet<number>): CardState {
  if (ownedIds.has(item.id)) return { kind: 'OWNED' };
  if (item.tier > user.tier) return { kind: 'TIER_LOCKED', tier: item.tier };
  if (item.cost > user.points) return { kind: 'NOT_ENOUGH_POINTS' };
  return { kind: 'BUY' };
}

/** The text of the card button. */
export function cardLabel(state: CardState): string {
  switch (state.kind) {
    case 'BUY':
      return 'Buy';
    case 'OWNED':
      return 'Owned';
    case 'TIER_LOCKED':
      return `Tier ${state.tier} required`;
    case 'NOT_ENOUGH_POINTS':
      return 'Not enough points';
  }
}

/** The message shown when the server rejects a purchase (the error codes of POST /api/store/buy). */
export function rejectionMessage(code: string, item: StoreItemJson | undefined, points: number): string {
  switch (code) {
    case 'NOT_ENOUGH_POINTS':
      // If the shown balance would be enough, it is out of date; then the numbers are left out.
      return item && item.cost > points ? `Not enough points (need ${item.cost}, have ${points}).` : 'Not enough points.';
    case 'TIER_LOCKED':
      return item ? `Tier ${item.tier} required.` : 'This tier is not unlocked yet.';
    case 'ALREADY_OWNED':
      return 'You already own this item.';
    case 'ITEM_NOT_FOUND':
    case 'INVALID_ITEM_ID':
      return 'This item does not exist.';
    case 'NETWORK_ERROR':
      return 'The server cannot be reached.';
    default:
      return 'Something went wrong on the server.';
  }
}
