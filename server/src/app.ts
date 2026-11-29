import express, { NextFunction, Request, Response } from 'express';
import fs from 'fs';
import { createServer, Server as HttpServer } from 'http';
import path from 'path';
import { Server } from 'socket.io';
import { AuthService } from './auth/AuthService';
import type { TokenService } from './auth/TokenService';
import type { SessionRepository } from './db/SessionRepository';
import type { UserRepository } from './db/UserRepository';
import { LibraryRoom } from './library/LibraryRoom';
import { PointService } from './points/PointService';
import { createApiRouter } from './routes/apiRouter';
import { registerChatHandlers } from './sockets/chatHandlers';
import { registerLibraryHandlers } from './sockets/libraryHandlers';
import { socketAuth } from './sockets/socketAuth';
import { registerTimerHandlers } from './sockets/timerHandlers';
import type { StoreService } from './store/StoreService';

/** The services and repositories the application is built from (see index.ts for the real ones). */
export interface AppDependencies {
  auth: AuthService;
  tokens: TokenService;
  store: StoreService;
  users: UserRepository;
  sessions: SessionRepository;
  pointService?: PointService;
  /** Folder of the built client (client/dist). When it exists, the server also serves the client. */
  clientDir?: string;
  /** Writes one line per REST request (default: console.log). Pass () => {} to keep tests quiet. */
  log?: (line: string) => void;
}

export interface StudyLoftApp {
  app: express.Express;
  httpServer: HttpServer;
  io: Server;
  room: LibraryRoom;
}

/**
 * Builds the whole StudyLoft server (Design Document 2.1, layered architecture):
 *   - REST API at /api (auth, store, inventory: UC3, FR-1, FR-9, FR-10)
 *   - Socket.io on the same HTTP server (library: UC1, FR-3, FR-4; timer: UC2/UC4, FR-6 to FR-8, FR-16)
 *   - GET /health for the deployment check
 *   - the built React client, when clientDir exists (one address for the demo, Deployment Plan)
 *
 * It does not open a port or a database connection itself; index.ts does that.
 * This keeps the wiring testable with in-memory repositories (tests/app.test.ts).
 */
export function createApp(deps: AppDependencies): StudyLoftApp {
  const log = deps.log ?? ((line: string) => console.log(line));
  const app = express();
  app.disable('x-powered-by');

  // One log line per API request: method, path, status, duration (Test Results Report, Logs and Outputs).
  app.use('/api', (req: Request, res: Response, next: NextFunction) => {
    const started = Date.now();
    res.on('finish', () => {
      log(`[api] ${req.method} ${req.originalUrl} ${res.statusCode} ${Date.now() - started}ms`);
    });
    next();
  });

  app.get('/health', (_req, res) => {
    res.status(200).json({ status: 'ok' });
  });

  app.use('/api', createApiRouter({ auth: deps.auth, store: deps.store }));

  // An unknown /api path is answered as JSON, not with the client page.
  app.use('/api', (_req, res) => {
    res.status(404).json({ error: 'NOT_FOUND' });
  });

  // The client uses hash routes (#/library, #/store), so serving index.html at / is enough.
  if (deps.clientDir && fs.existsSync(path.join(deps.clientDir, 'index.html'))) {
    app.use(express.static(deps.clientDir));
  }

  const httpServer = createServer(app);
  const io = new Server(httpServer);
  const room = new LibraryRoom();

  // Every WebSocket connection needs a valid login token (NFR-3, AC-1.11).
  io.use(socketAuth(deps.tokens));
  registerLibraryHandlers(io, room);
  registerChatHandlers(io, room);
  registerTimerHandlers(io, {
    room,
    pointService: deps.pointService ?? new PointService(),
    users: deps.users,
    sessions: deps.sessions,
  });

  io.on('connection', (socket) => {
    const userId = (socket.data as { user?: { userId: number } }).user?.userId;
    log(`[socket] connected user=${userId}`);
    socket.on('disconnect', (reason) => log(`[socket] disconnected user=${userId} reason=${reason}`));
  });

  return { app, httpServer, io, room };
}
