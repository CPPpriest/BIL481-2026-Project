import { createContext, ReactNode, useCallback, useContext, useMemo, useRef, useState } from 'react';
import { api, ApiError, PublicUser } from '../api';

/** A logged-in user and the login token (valid for 24 hours). */
export interface Session {
  token: string;
  user: PublicUser;
}

interface AuthValue {
  session: Session | null;
  login(usernameOrEmail: string, password: string): Promise<void>;
  /**
   * Creates the account. The user then logs in, so that the shown balances are
   * always the ones that the login answer brings from the database.
   */
  register(input: { username: string; email: string; password: string }): Promise<void>;
  /** Deletes the token on this device (the server keeps no session). */
  logout(): void;
  /**
   * Updates the shown balances, for example after a purchase ({ points }) or
   * after a finished session ({ points, lifetimePoints, tier } from session:result).
   */
  updateUser(changes: Partial<PublicUser>): void;
  /** Logs out if the server answered 401 (expired or invalid token). Returns true in that case. */
  logoutIfUnauthorized(error: unknown): boolean;
}

const STORAGE_KEY = 'studyloft.session';
const AuthContext = createContext<AuthValue | null>(null);

/** True if the token's expiry time (exp) has passed. The server checks the signature itself. */
function isExpired(token: string): boolean {
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
    return typeof payload.exp !== 'number' || payload.exp * 1000 <= Date.now();
  } catch {
    return true;
  }
}

function readSession(): Session | null {
  try {
    const stored = localStorage.getItem(STORAGE_KEY);
    const session = stored ? (JSON.parse(stored) as Session) : null;
    return session && typeof session.token === 'string' && !isExpired(session.token) ? session : null;
  } catch {
    return null;
  }
}

function writeSession(session: Session | null): void {
  try {
    if (session) localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    // Storage can be unavailable (private window); the session then lasts until the page is closed.
  }
}

/** Keeps the login state for the whole client (FR-1). */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [session, setSessionState] = useState<Session | null>(readSession);
  const sessionRef = useRef(session);
  sessionRef.current = session;

  const setSession = useCallback((next: Session | null) => {
    writeSession(next);
    setSessionState(next);
  }, []);

  const login = useCallback(
    async (usernameOrEmail: string, password: string) => {
      const { token, user } = await api.login(usernameOrEmail, password);
      setSession({ token, user });
    },
    [setSession],
  );

  const register = useCallback(async (input: { username: string; email: string; password: string }) => {
    await api.register(input);
  }, []);

  const logout = useCallback(() => {
    const current = sessionRef.current;
    if (current) api.logout(current.token).catch(() => undefined);
    setSession(null);
  }, [setSession]);

  const updateUser = useCallback((changes: Partial<PublicUser>) => {
    setSessionState((current) => {
      if (!current) return current;
      const next = { ...current, user: { ...current.user, ...changes } };
      writeSession(next);
      return next;
    });
  }, []);

  const logoutIfUnauthorized = useCallback(
    (error: unknown) => {
      if (error instanceof ApiError && error.status === 401) {
        setSession(null);
        return true;
      }
      return false;
    },
    [setSession],
  );

  const value = useMemo(
    () => ({ session, login, register, logout, updateUser, logoutIfUnauthorized }),
    [session, login, register, logout, updateUser, logoutIfUnauthorized],
  );
  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthValue {
  const value = useContext(AuthContext);
  if (!value) throw new Error('useAuth() must be used inside <AuthProvider>');
  return value;
}

/** The logged-in session; use it only on pages that are shown after login. */
export function useSession(): Session {
  const { session } = useAuth();
  if (!session) throw new Error('useSession() needs a logged-in user');
  return session;
}
