import type { AddressInfo } from 'net';
import { io as connect, Socket as ClientSocket } from 'socket.io-client';
import { createApp, StudyLoftApp } from '../src/app';
import { AuthService } from '../src/auth/AuthService';
import type { SessionRepository } from '../src/db/SessionRepository';
import { StoreService } from '../src/store/StoreService';
import { FakeHasher, FakeTokens, FakeUserRepository } from './auth/fakes';
import { FakeStoreRepository } from './store/FakeStoreRepository';

// Tests of the server wiring in src/app.ts: the REST API, the health check, and
// Socket.io run on one HTTP server, and both REST and WebSocket need a login
// (NFR-3, AC-1.11, AC-3.9). The rules themselves are tested in the other test files.

const noSessions: SessionRepository = {
  saveFinishedSession: async () => {
    throw new Error('not used');
  },
  pointsEarnedToday: async () => 0,
} as unknown as SessionRepository;

let server: StudyLoftApp;
let base: string;
const tokens = new FakeTokens();
const sockets: ClientSocket[] = [];

beforeEach(async () => {
  const users = new FakeUserRepository();
  server = createApp({
    auth: new AuthService(users, new FakeHasher(), tokens),
    tokens,
    store: new StoreService(new FakeStoreRepository()),
    users,
    sessions: noSessions,
    log: () => undefined,
  });
  await new Promise<void>((resolve) => server.httpServer.listen(0, resolve));
  base = `http://127.0.0.1:${(server.httpServer.address() as AddressInfo).port}`;
});

afterEach(async () => {
  sockets.splice(0).forEach((s) => s.disconnect());
  server.io.close();
  await new Promise((resolve) => server.httpServer.close(resolve));
});

function open(token?: string): ClientSocket {
  const socket = connect(base, { auth: token ? { token } : {}, transports: ['websocket'], reconnection: false });
  sockets.push(socket);
  return socket;
}

async function registerAndLogin(username: string): Promise<string> {
  const post = (path: string, body: unknown) =>
    fetch(base + path, { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body) });
  await post('/api/auth/register', { username, email: `${username}@etu.edu.tr`, password: 'correct-horse' });
  const login = await post('/api/auth/login', { usernameOrEmail: username, password: 'correct-horse' });
  return (await login.json()).token;
}

test('GET /health answers ok', async () => {
  const response = await fetch(`${base}/health`);
  expect(response.status).toBe(200);
  expect(await response.json()).toEqual({ status: 'ok' });
});

test('the store API is mounted at /api and needs a login (AC-3.9)', async () => {
  expect((await fetch(`${base}/api/store/items`)).status).toBe(401);

  const token = await registerAndLogin('app_user');
  const response = await fetch(`${base}/api/store/items`, { headers: { Authorization: `Bearer ${token}` } });
  expect(response.status).toBe(200);
  expect((await response.json()).items).toHaveLength(8);
});

test('an unknown /api path gives a JSON 404', async () => {
  const response = await fetch(`${base}/api/does-not-exist`);
  expect(response.status).toBe(404);
  expect(await response.json()).toEqual({ error: 'NOT_FOUND' });
});

test('a WebSocket connection without a token is rejected (AC-1.11)', async () => {
  const error = await new Promise<Error>((resolve) => open().on('connect_error', resolve));
  expect(error.message).toBe('UNAUTHORIZED');
});

test('a logged-in socket gets the timer state and can join the library', async () => {
  const token = await registerAndLogin('app_reader');
  const socket = open(token);
  const timer = await new Promise<{ state: string }>((resolve) => socket.once('timer:state', resolve));
  expect(timer.state).toBe('IDLE');

  const roomState = new Promise<{ users: { username: string }[] }>((resolve) => socket.once('room:state', resolve));
  socket.emit('library:join');
  expect((await roomState).users.map((u) => u.username)).toEqual(['app_reader']);
});
