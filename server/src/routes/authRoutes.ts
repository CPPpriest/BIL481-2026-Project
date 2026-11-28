import { Router } from 'express';
import type { AuthService } from '../auth/AuthService';
import { asyncHandler, requireAuth } from './requireAuth';

/** The JSON body of a request, or an empty object when there is none. */
export function bodyOf(body: unknown): Record<string, unknown> {
  return typeof body === 'object' && body !== null && !Array.isArray(body) ? (body as Record<string, unknown>) : {};
}

/**
 * Registration, login, and logout (FR-1, Design Document 2.3, QA Plan TC-01).
 * Mounted at /api/auth by createApiRouter().
 *
 *   POST /register  { username, email, password }  201 { user } | 400 INVALID_INPUT | 409 USERNAME_TAKEN / EMAIL_TAKEN
 *   POST /login     { usernameOrEmail, password }  200 { token, user } | 401 INVALID_CREDENTIALS
 *   POST /logout    (logged in)                    204
 */
export function createAuthRouter(auth: AuthService): Router {
  const router = Router();

  router.post(
    '/register',
    asyncHandler(async (req, res) => {
      const { username, email, password } = bodyOf(req.body);
      const result = await auth.register({ username, email, password });
      if (result.success) {
        res.status(201).json({ user: result.user });
        return;
      }
      if (result.reason === 'INVALID_INPUT') {
        res.status(400).json({ error: 'INVALID_INPUT', errors: result.errors });
        return;
      }
      res.status(409).json({ error: result.reason });
    }),
  );

  router.post(
    '/login',
    asyncHandler(async (req, res) => {
      const { usernameOrEmail, password } = bodyOf(req.body);
      const result = await auth.login(usernameOrEmail, password);
      if (!result.success) {
        res.status(401).json({ error: result.reason });
        return;
      }
      res.status(200).json({ token: result.token, user: result.user });
    }),
  );

  // The server keeps no session, so logging out is done by the client, which
  // deletes its token (team decision, 21/11/2026). The endpoint of Design
  // Document 2.3 only confirms that the token was valid.
  router.post('/logout', requireAuth(auth), (_req, res) => {
    res.status(204).end();
  });

  return router;
}
