import { existsSync } from 'fs';
import { createServer } from 'http';
import path from 'path';
import express, { Request, Response } from 'express';
import { Pool } from 'pg';
import { Server } from 'socket.io';
import { AuthService } from './auth/AuthService';
import { BcryptPasswordHasher } from './auth/PasswordHasher';
import { JwtTokenService } from './auth/TokenService';
import { PgStoreRepository } from './db/PgStoreRepository';
import { PgUserRepository } from './db/PgUserRepository';
import { LibraryRoom } from './library/LibraryRoom';
import { createApiRouter } from './routes/apiRouter';
import { registerChatHandlers } from './sockets/chatHandlers';
import { registerLibraryHandlers } from './sockets/libraryHandlers';
import { socketAuth } from './sockets/socketAuth';
import { StoreService } from './store/StoreService';

/**
 * Server entry point of StudyLoft: one HTTP server that carries the REST API
 * (/api) and the Socket.io connection of the shared library.
 *
 * Settings come from server/.env or from the shell (see .env.example):
 *   DATABASE_URL  PostgreSQL connection (required)
 *   JWT_SECRET    at least 32 characters, signs the login tokens (required)
 *   PORT          default 3000
 *   CLIENT_ORIGIN address of the React client, allowed to call the server (default http://localhost:5173)
 */

/** Reads server/.env if it exists. A value already set in the shell is not overwritten. */
function loadEnvFile(): void {
  const envFile = path.join(__dirname, '..', '.env');
  if (existsSync(envFile) && typeof process.loadEnvFile === 'function') {
    process.loadEnvFile(envFile);
  }
}

function requireEnv(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} is not set. Copy .env.example to .env and fill it in.`);
  }
  return value;
}

function main(): void {
  loadEnvFile();
  const databaseUrl = requireEnv('DATABASE_URL');
  const jwtSecret = requireEnv('JWT_SECRET');
  const port = Number(process.env.PORT ?? 3000);
  const clientOrigin = process.env.CLIENT_ORIGIN ?? 'http://localhost:5173';

  // Composition: repositories -> services -> routes and socket handlers (layered architecture).
  const pool = new Pool({ connectionString: databaseUrl });
  const tokens = new JwtTokenService(jwtSecret);
  const auth = new AuthService(new PgUserRepository(pool), new BcryptPasswordHasher(), tokens);
  const store = new StoreService(new PgStoreRepository(pool));
  const room = new LibraryRoom();

  const app = express();
  app.use((req: Request, res: Response, next) => {
    res.setHeader('Access-Control-Allow-Origin', clientOrigin);
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, PUT, DELETE, OPTIONS');
    if (req.method === 'OPTIONS') {
      res.sendStatus(204);
      return;
    }
    next();
  });
  app.get('/health', (_req: Request, res: Response) => {
    res.json({ status: 'ok' });
  });
  app.use('/api', createApiRouter({ auth, store }));

  const httpServer = createServer(app);
  const io = new Server(httpServer, { cors: { origin: clientOrigin } });
  io.use(socketAuth(tokens));
  registerLibraryHandlers(io, room);
  registerChatHandlers(io, room);

  httpServer.listen(port, () => {
    console.log(`StudyLoft server listening on port ${port}`);
  });

  const shutdown = (): void => {
    io.close();
    httpServer.close(() => {
      void pool.end().then(() => process.exit(0));
    });
  };
  process.on('SIGINT', shutdown);
  process.on('SIGTERM', shutdown);
}

try {
  main();
} catch (err) {
  console.error(`Server failed to start: ${err instanceof Error ? err.message : String(err)}`);
  process.exit(1);
}
