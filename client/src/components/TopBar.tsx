import { useAuth, useSession } from '../auth/AuthContext';
import type { Page } from '../navigation';

const NAVIGATION: { page: Page | null; label: string }[] = [
  { page: 'library', label: 'Library' },
  { page: 'store', label: 'Store' },
  // Not part of the four demo use cases yet (FR-11, FR-12).
  { page: null, label: 'Apartment' },
  { page: null, label: 'Dashboard' },
];

/** The top bar of every screen: navigation and the user's points and tier (Design Document 2.4). */
export function TopBar({ page, onNavigate }: { page: Page; onNavigate(page: Page): void }) {
  const { user } = useSession();
  const { logout } = useAuth();

  return (
    <header className="top-bar">
      <span className="brand">StudyLoft</span>
      <nav>
        {NAVIGATION.map((entry) => (
          <button
            key={entry.label}
            type="button"
            className={entry.page === page ? 'nav-link active' : 'nav-link'}
            disabled={entry.page === null}
            title={entry.page === null ? 'Not available yet' : undefined}
            onClick={() => entry.page && onNavigate(entry.page)}
          >
            {entry.label}
          </button>
        ))}
      </nav>
      <div className="top-bar-user">
        <span className="pill" data-testid="points">
          {user.points} pts
        </span>
        <span className="pill" data-testid="tier">
          Tier {user.tier}
        </span>
        <span className="pill">☺ {user.username}</span>
        <button type="button" className="link-button" onClick={logout}>
          Log out
        </button>
      </div>
    </header>
  );
}
