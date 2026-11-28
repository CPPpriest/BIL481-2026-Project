import { useCallback, useEffect, useMemo, useState } from 'react';
import { api, ApiError, StoreItemJson } from '../api';
import { useAuth, useSession } from '../auth/AuthContext';
import { cardLabel, cardState, rejectionMessage } from '../store/cardState';
import { tierProgress } from '../tiers';

type Filter = 'all' | 'furniture' | 'clothing';

interface Notice {
  kind: 'success' | 'error';
  title: string;
  text: string;
}

/**
 * The virtual store (Use Case 3: FR-9, FR-10; Design Document 2.4 and 3.3).
 * Lists the catalogue with a category filter, shows the state of every card,
 * and buys an item with POST /api/store/buy. The server decides every purchase;
 * after it answers, the points in the top bar and the cards are updated.
 */
export function StorePage() {
  const { token, user } = useSession();
  const { updateUser, logoutIfUnauthorized } = useAuth();
  const [items, setItems] = useState<StoreItemJson[] | null>(null);
  const [ownedIds, setOwnedIds] = useState<Set<number>>(new Set());
  const [filter, setFilter] = useState<Filter>('all');
  const [loadError, setLoadError] = useState<string | null>(null);
  const [buying, setBuying] = useState<number | null>(null);
  const [notice, setNotice] = useState<Notice | null>(null);

  const loadInventory = useCallback(async () => {
    const inventory = await api.listInventory(token);
    setOwnedIds(new Set(inventory.items.map((item) => item.id)));
  }, [token]);

  useEffect(() => {
    let active = true;
    Promise.all([api.listItems(token), api.listInventory(token)])
      .then(([catalogue, inventory]) => {
        if (!active) return;
        setItems(catalogue.items);
        setOwnedIds(new Set(inventory.items.map((item) => item.id)));
      })
      .catch((error) => {
        if (active && !logoutIfUnauthorized(error)) setLoadError(rejectionMessage(error instanceof ApiError ? error.code : '', undefined, 0));
      });
    return () => {
      active = false;
    };
  }, [token, logoutIfUnauthorized]);

  const buy = async (item: StoreItemJson) => {
    setBuying(item.id);
    setNotice(null);
    try {
      const result = await api.buy(token, item.id);
      updateUser({ points: result.newBalance });
      setOwnedIds(new Set(result.inventory.map((owned) => owned.id)));
      setNotice({ kind: 'success', title: `Purchased: ${item.name}`, text: `-${item.cost} pts. Added to your inventory.` });
    } catch (error) {
      if (logoutIfUnauthorized(error)) return;
      const code = error instanceof ApiError ? error.code : '';
      setNotice({ kind: 'error', title: 'Purchase rejected', text: `${rejectionMessage(code, item, user.points)} Nothing was changed.` });
      loadInventory().catch(() => undefined);
    } finally {
      setBuying(null);
    }
  };

  const shown = useMemo(() => (items ?? []).filter((item) => filter === 'all' || item.type === filter), [items, filter]);
  const progress = tierProgress(user.tier, user.lifetimePoints);

  return (
    <section className="store">
      <div className="store-header">
        <h1>Virtual store</h1>
        <div className="filters" role="group" aria-label="Category">
          {(['all', 'furniture', 'clothing'] as Filter[]).map((option) => (
            <button
              key={option}
              type="button"
              className={filter === option ? 'filter active' : 'filter'}
              aria-pressed={filter === option}
              onClick={() => setFilter(option)}
            >
              {{ all: 'All', furniture: 'Furniture', clothing: 'Clothing' }[option]}
            </button>
          ))}
        </div>
        <div className="tier-box" data-testid="tier-bar">
          <div>
            <strong>Tier {progress.tier}</strong>{' '}
            <span className="muted">
              {progress.nextThreshold === null
                ? `${user.lifetimePoints} lifetime pts · highest tier`
                : `${user.lifetimePoints} / ${progress.nextThreshold} lifetime pts to Tier ${progress.nextTier}`}
            </span>
          </div>
          <div className="tier-track">
            <div className="tier-fill" style={{ width: `${Math.round(progress.fraction * 100)}%` }} />
          </div>
        </div>
      </div>

      {loadError && <p className="form-error">{loadError}</p>}
      {!items && !loadError && <p className="muted">Loading the store…</p>}

      <div className="item-grid">
        {shown.map((item) => {
          const state = cardState(item, user, ownedIds);
          return (
            <article key={item.id} className="item-card" data-testid={`item-${item.id}`}>
              <div className="item-image" aria-hidden="true">
                {item.type === 'furniture' ? '🪑' : '👕'}
              </div>
              <h2>{item.name}</h2>
              <div className="muted">Tier {item.tier}</div>
              <div className="item-cost">{item.cost} pts</div>
              <button
                type="button"
                className={state.kind === 'BUY' ? 'primary' : 'card-state'}
                disabled={state.kind !== 'BUY' || buying !== null}
                onClick={() => buy(item)}
              >
                {state.kind === 'TIER_LOCKED' && '🔒 '}
                {buying === item.id ? 'Buying…' : cardLabel(state)}
              </button>
            </article>
          );
        })}
      </div>

      {notice && (
        <div className={`notice ${notice.kind}`} role="status">
          <strong>{notice.title}</strong>
          <span>{notice.text}</span>
          <button type="button" className="link-button" onClick={() => setNotice(null)} aria-label="Close">
            ×
          </button>
        </div>
      )}
    </section>
  );
}
