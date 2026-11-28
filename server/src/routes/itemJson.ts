import { ClothingItem } from '../store/ClothingItem';
import { FurnitureItem } from '../store/FurnitureItem';
import type { StoreItem } from '../store/StoreItem';

/** A store item as the client receives it (GET /api/store/items, GET /api/inventory, POST /api/store/buy). */
export type ItemJson =
  | { id: number; name: string; type: 'furniture'; cost: number; tier: number; gridWidth: number; gridHeight: number }
  | { id: number; name: string; type: 'clothing'; cost: number; tier: number; slot: string };

/**
 * Turns a StoreItem made by ItemFactory into JSON. The type field lets the
 * client filter the store by category (Design Document 2.4, AC-3.1).
 */
export function toItemJson(item: StoreItem): ItemJson {
  const base = { id: item.getId(), name: item.getName(), cost: item.getCost(), tier: item.getTier() };
  if (item instanceof FurnitureItem) {
    const [gridWidth, gridHeight] = item.getGridSize();
    return { ...base, type: 'furniture', gridWidth, gridHeight };
  }
  if (item instanceof ClothingItem) {
    return { ...base, type: 'clothing', slot: item.getSlot() };
  }
  throw new Error(`Unknown store item class for item ${item.getId()}`);
}
