import express, { NextFunction, Request, Response, Router } from 'express';
import type { AuthService } from '../auth/AuthService';
import type { StoreService } from '../store/StoreService';
import { createAuthRouter } from './authRoutes';
import { createStoreRouter } from './storeRoutes';

/** The services behind the REST endpoints. */
export interface ApiServices {
  auth: AuthService;
  store: StoreService;
}

/**
 * The REST API of Design Document 2.3 for the four demo use cases
 * (presentation layer: routes call services, services call repositories).
 *
 * Mount it in the server entry point:
 *   app.use('/api', createApiRouter({ auth, store }));
 *
 * Errors are answered as JSON { error: CODE }. Unexpected errors give
 * 500 SERVER_ERROR without details, so no internal information reaches the client.
 */
export function createApiRouter(services: ApiServices): Router {
  const router = Router();
  router.use(express.json({ limit: '10kb' }));
  router.use('/auth', createAuthRouter(services.auth));
  router.use(createStoreRouter(services.store, services.auth));
  router.use(apiErrorHandler);
  return router;
}

/** Turns an error of a route into a JSON answer. */
export function apiErrorHandler(err: unknown, _req: Request, res: Response, next: NextFunction): void {
  if (res.headersSent) {
    next(err);
    return;
  }
  const info: { status?: unknown; type?: unknown } = typeof err === 'object' && err !== null ? err : {};
  // Errors of express.json(): a body that is not valid JSON, or one that is too large.
  if (info.type === 'entity.parse.failed') {
    res.status(400).json({ error: 'INVALID_JSON' });
    return;
  }
  if (typeof info.status === 'number' && info.status >= 400 && info.status < 500) {
    res.status(info.status).json({ error: 'BAD_REQUEST' });
    return;
  }
  console.error(err);
  res.status(500).json({ error: 'SERVER_ERROR' });
}
