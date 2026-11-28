import type { NextFunction, Request, Response } from 'express';
import type { AuthService } from '../auth/AuthService';
import type { TokenPayload } from '../auth/TokenService';

/**
 * Express middleware that lets a request through only with a valid login token
 * (NFR-3, Design Document 2.3: every endpoint except register and login needs
 * an authenticated session; AC-3.9).
 *
 * The client sends the token of POST /api/auth/login in the header
 *   Authorization: Bearer <token>
 * The user of the token is stored in res.locals.user (read it with currentUser()).
 */
export function requireAuth(auth: AuthService) {
  return (req: Request, res: Response, next: NextFunction): void => {
    const header = req.headers.authorization;
    const match = typeof header === 'string' ? /^Bearer\s+(\S+)$/i.exec(header.trim()) : null;
    const user = match ? auth.verifyToken(match[1]) : null;
    if (!user) {
      res.status(401).json({ error: 'UNAUTHORIZED' });
      return;
    }
    res.locals.user = user;
    next();
  };
}

/** The logged-in user of a request that passed requireAuth(). */
export function currentUser(res: Response): TokenPayload {
  return res.locals.user as TokenPayload;
}

/**
 * Wraps an async route handler so that an error (for example a lost database
 * connection) goes to the error handler of the API router instead of being lost.
 */
export function asyncHandler(handler: (req: Request, res: Response) => Promise<void>) {
  return (req: Request, res: Response, next: NextFunction): void => {
    handler(req, res).catch(next);
  };
}
