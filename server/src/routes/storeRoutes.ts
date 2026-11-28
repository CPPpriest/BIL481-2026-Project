import { Router } from 'express';
import type { AuthService } from '../auth/AuthService';
import type { PurchaseFailure } from '../store/PurchaseResult';
import type { StoreService } from '../store/StoreService';
import { bodyOf } from './authRoutes';
import { toItemJson } from './itemJson';
import { asyncHandler, currentUser, requireAuth } from './requireAuth';

/** HTTP status of each purchase rejection. A locked tier is 403 as in QA Plan TC-05. */
export const PURCHASE_FAILURE_STATUS: Record<PurchaseFailure, number> = {
  ITEM_NOT_FOUND: 404,
  TIER_LOCKED: 403,
  NOT_ENOUGH_POINTS: 409,
  ALREADY_OWNED: 409,
};

/**
 * The virtual store (UC3: FR-9, FR-10, NFR-3, Design Document 2.3 and 3.3).
 * Mounted at /api by createApiRouter(); every endpoint needs a login token.
 *
 *   GET  /store/items  200 { items }
 *   POST /store/buy    { itemId }  200 { newBalance, inventory }
 *                      | 400 INVALID_ITEM_ID | 403 TIER_LOCKED | 404 ITEM_NOT_FOUND
 *                      | 409 NOT_ENOUGH_POINTS / ALREADY_OWNED
 *   GET  /inventory    200 { items }
 *
 * The buyer is always the user of the token, never a value from the request body.
 * The purchase rules are checked by StoreService on the server, also when the
 * client does not show a Buy button (AT-3, Appendix B.5).
 */
export function createStoreRouter(store: StoreService, auth: AuthService): Router {
  const router = Router();
  const loggedIn = requireAuth(auth);

  router.get(
    '/store/items',
    loggedIn,
    asyncHandler(async (_req, res) => {
      const items = await store.listItems();
      res.status(200).json({ items: items.map(toItemJson) });
    }),
  );

  router.post(
    '/store/buy',
    loggedIn,
    asyncHandler(async (req, res) => {
      const { itemId } = bodyOf(req.body);
      // Only a positive whole number is an item id; text such as "1 OR 1=1" is rejected here (AC-3.8).
      if (typeof itemId !== 'number' || !Number.isInteger(itemId) || itemId <= 0) {
        res.status(400).json({ error: 'INVALID_ITEM_ID' });
        return;
      }
      const result = await store.buyItem(currentUser(res).userId, itemId);
      if (!result.success) {
        res.status(PURCHASE_FAILURE_STATUS[result.reason]).json({ error: result.reason });
        return;
      }
      res.status(200).json({ newBalance: result.newBalance, inventory: result.inventory.map(toItemJson) });
    }),
  );

  router.get(
    '/inventory',
    loggedIn,
    asyncHandler(async (_req, res) => {
      const items = await store.listInventory(currentUser(res).userId);
      res.status(200).json({ items: items.map(toItemJson) });
    }),
  );

  return router;
}
