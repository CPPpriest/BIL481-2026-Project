/**
 * Entry point of the StudyLoft server (Deployment Plan).
 *
 *   npm run build   compile TypeScript to dist/
 *   npm start       start the server from dist/index.js
 *   npm run dev     build and start in one step
 *
 * Settings are read from the environment or from server/.env (see .env.example):
 *   DATABASE_URL  PostgreSQL connection (required)
 *   JWT_SECRET    secret that signs the login tokens, at least 32 characters (required)
 *   PORT          HTTP port (default 3000, the address that client/vite.config.ts forwards to)
 *   CLIENT_DIR    built client to serve (default ../client/dist)
 */
import fs from 'fs';
import path from 'path';
import { Pool } from 'pg';
import { createApp } from './app';
import { AuthService } from './auth/AuthService';
import { BcryptPasswordHasher } from './auth/PasswordHasher';
import { JwtTokenService } from './auth/TokenService';
import { PgSessionRepository } from './db/PgSessionRepository';
import { PgStoreRepository } from './db/PgStoreRepository';
import { PgUserRepository } from './db/PgUserRepository';
import { StoreService } from './store/StoreService';

const SERVER_DIR = path.join(__dirname, '..');

/** Reads server/.env if it exists. A value already set in the shell is not overwritten. */
function loadEnvFile(): void {
  const file = path.join(SERVER_DIR, '.env');
  if (fs.existsSync(file) && typeof process.loadEnvFile === 'function') {
    process.loadEnvFile(file);
  }
}

function required(name: string): string {
  const value = process.env[name];
  if (!value) {
    throw new Error(`${name} is not set. Copy server/.env.example to server/.env and fill it in.`);
  }
  return value;
}

async function main(): Promise<void> {
  loadEnvFile();
  const databaseUrl = required('DATABASE_URL');
  const tokens = new JwtTokenService(required('JWT_SECRET'));
  const port = Number(process.env.PORT ?? 3000);
  const clientDir = path.resolve(process.env.CLIENT_DIR ?? path.join(SERVER_DIR, '..', 'client', 'dist'));

  const pool = new Pool({ connectionString: databaseUrl });
  // A lost idle connection is logged; the pool opens a new one for the next query.
  pool.on('error', (err) => console.error('[db] idle connection error:', err.message));

  // Fail at start, not at the first request, when the database cannot be reached or is not initialized.
  const check = await pool.query<{ count: number }>('SELECT count(*)::int AS count FROM items');
  console.log(`[db] connected, store has ${check.rows[0].count} items`);

  const users = new PgUserRepository(pool);
  const { httpServer, io } = createApp({
    auth: new AuthService(users, new BcryptPasswordHasher(), tokens),
    tokens,
    store: new StoreService(new PgStoreRepository(pool)),
    users,
    sessions: new PgSessionRepository(pool),
    clientDir,
  });

  httpServer.listen(port, () => {
    console.log(`[server] StudyLoft listening on http://localhost:${port}`);
    console.log(
      fs.existsSync(path.join(clientDir, 'index.html'))
        ? `[server] serving the client from ${clientDir}`
        : '[server] client build not found; run the client with npm run dev (Vite) or build it',
    );
  });

  // Ctrl+C or a stop signal of the host: close the sockets, the HTTP server, and the database pool.
  const shutdown = (signal: string) => {
    console.log(`[server] ${signal} received, shutting down`);
    io.close();
    httpServer.close(() => {
      pool.end().finally(() => process.exit(0));
    });
  };
  process.on('SIGINT', () => shutdown('SIGINT'));
  process.on('SIGTERM', () => shutdown('SIGTERM'));
}

main().catch((err) => {
  console.error('[server] failed to start:', err instanceof Error ? err.message : err);
  process.exit(1);
});
