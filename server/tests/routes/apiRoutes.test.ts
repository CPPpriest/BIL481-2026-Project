import express from 'express';
import type { Server } from 'http';
import type { AddressInfo } from 'net';
import { AuthService } from '../../src/auth/AuthService';
import { createApiRouter } from '../../src/routes/apiRouter';
import { StoreService } from '../../src/store/StoreService';
import { FakeHasher, FakeTokens, FakeUserRepository } from '../auth/fakes';
import { FakeStoreRepository } from '../store/FakeStoreRepository';

// API tests of the REST endpoints (Design Document 2.3) over real HTTP requests,
// with in-memory repositories instead of PostgreSQL. They follow QA Plan TC-01
// (registration and login), TC-05 (store purchase), and the direct requests of
// AT-3 (Appendix B.5). Simultaneous purchases need the row lock of PostgreSQL;
// they are tested in tests/db/storeRepository.db.test.ts.

const WOODEN_DESK = 3;
const WINTER_COAT = 8;
const HOODIE = 6;

interface Api {
  server: Server;
  users: FakeUserRepository;
  shop: FakeStoreRepository;
  call(method: string, path: string, options?: { token?: string; body?: unknown; rawBody?: string }): Promise<{ status: number; body: any }>;
}

async function startApi(store?: StoreService): Promise<Api> {
  const users = new FakeUserRepository();
  const shop = new FakeStoreRepository();
  const auth = new AuthService(users, new FakeHasher(), new FakeTokens());
  const app = express();
  app.use('/api', createApiRouter({ auth, store: store ?? new StoreService(shop) }));
  const server = await new Promise<Server>((resolve) => {
    const started = app.listen(0, () => resolve(started));
  });
  const base = `http://127.0.0.1:${(server.address() as AddressInfo).port}/api`;

  const call: Api['call'] = async (method, path, options = {}) => {
    const headers: Record<string, string> = {};
    if (options.token !== undefined) headers.Authorization = `Bearer ${options.token}`;
    let payload: string | undefined;
    if (options.rawBody !== undefined || options.body !== undefined) {
      headers['Content-Type'] = 'application/json';
      payload = options.rawBody ?? JSON.stringify(options.body);
    }
    const response = await fetch(base + path, { method, headers, body: payload });
    const text = await response.text();
    return { status: response.status, body: text ? JSON.parse(text) : null };
  };
  return { server, users, shop, call };
}

const stop = (api: Api) => new Promise<void>((resolve) => api.server.close(() => resolve()));

/** Registers and logs in a user, then sets the balances (like Appendix B.2 of the acceptance tests). */
async function loggedInUser(api: Api, username: string, points = 0, lifetimePoints = points) {
  const registered = await api.call('POST', '/auth/register', {
    body: { username, email: `${username}@etu.edu.tr`, password: 'correct-horse' },
  });
  const userId: number = registered.body.user.userId;
  api.shop.addUser(userId, points, lifetimePoints);
  const login = await api.call('POST', '/auth/login', { body: { usernameOrEmail: username, password: 'correct-horse' } });
  return { userId, token: login.body.token as string };
}

describe('POST /api/auth/register and /api/auth/login (FR-1, QA Plan TC-01)', () => {
  let api: Api;
  beforeAll(async () => {
    api = await startApi();
  });
  afterAll(() => stop(api));

  const student = { username: 'student_1', email: 'student@etu.edu.tr', password: 'correct-horse' };

  test('registration returns 201 and the public user, without e-mail or password', async () => {
    const { status, body } = await api.call('POST', '/auth/register', { body: student });

    expect(status).toBe(201);
    expect(body).toEqual({ user: { userId: 1, username: 'student_1', points: 0, lifetimePoints: 0, tier: 1 } });
  });

  test('the same username or e-mail again gives 409', async () => {
    const sameName = await api.call('POST', '/auth/register', { body: { ...student, email: 'other@etu.edu.tr' } });
    const sameEmail = await api.call('POST', '/auth/register', { body: { ...student, username: 'student_2' } });

    expect([sameName.status, sameName.body]).toEqual([409, { error: 'USERNAME_TAKEN' }]);
    expect([sameEmail.status, sameEmail.body]).toEqual([409, { error: 'EMAIL_TAKEN' }]);
  });

  test('invalid input gives 400 with one error per field', async () => {
    const { status, body } = await api.call('POST', '/auth/register', { body: { username: 'ab', email: 'no-at', password: 'short' } });

    expect(status).toBe(400);
    expect(body.error).toBe('INVALID_INPUT');
    expect(body.errors.map((error: { field: string }) => error.field)).toEqual(['username', 'email', 'password']);
  });

  test('a wrong password gives 401; the valid password gives 200 with a token', async () => {
    const wrong = await api.call('POST', '/auth/login', { body: { usernameOrEmail: 'student_1', password: 'wrong-password' } });
    const valid = await api.call('POST', '/auth/login', { body: { usernameOrEmail: 'student@etu.edu.tr', password: 'correct-horse' } });

    expect([wrong.status, wrong.body]).toEqual([401, { error: 'INVALID_CREDENTIALS' }]);
    expect(valid.status).toBe(200);
    expect(valid.body).toEqual({
      token: 'token:1:student_1',
      user: { userId: 1, username: 'student_1', points: 0, lifetimePoints: 0, tier: 1 },
    });
  });

  test('an unknown user or a missing body gives 401', async () => {
    const unknown = await api.call('POST', '/auth/login', { body: { usernameOrEmail: 'nobody', password: 'correct-horse' } });
    const empty = await api.call('POST', '/auth/login');

    expect(unknown.status).toBe(401);
    expect(empty.status).toBe(401);
  });

  test('logout needs a valid token and answers 204', async () => {
    expect((await api.call('POST', '/auth/logout')).status).toBe(401);
    expect((await api.call('POST', '/auth/logout', { token: 'token:1:student_1' })).status).toBe(204);
  });

  test('a body that is not JSON gives 400 INVALID_JSON', async () => {
    const { status, body } = await api.call('POST', '/auth/login', { rawBody: '{"usernameOrEmail": ' });

    expect([status, body]).toEqual([400, { error: 'INVALID_JSON' }]);
  });
});

describe('Store endpoints (FR-9, FR-10, NFR-3, QA Plan TC-05, AT-3)', () => {
  let api: Api;
  let buyerA: { userId: number; token: string };
  let buyerB: { userId: number; token: string };
  let buyerC: { userId: number; token: string };
  beforeAll(async () => {
    api = await startApi();
    // The balances of the AT-3 test users A, B, and C.
    buyerA = await loggedInUser(api, 'atest_buyer_a', 500, 500);
    buyerB = await loggedInUser(api, 'atest_buyer_b', 100, 500);
    buyerC = await loggedInUser(api, 'atest_buyer_c', 950, 950);
  });
  afterAll(() => stop(api));

  test('GET /store/items lists the 8 items with type, cost, and tier (AC-3.1)', async () => {
    const { status, body } = await api.call('GET', '/store/items', { token: buyerA.token });

    expect(status).toBe(200);
    expect(body.items).toHaveLength(8);
    expect(body.items.filter((item: { type: string }) => item.type === 'furniture')).toHaveLength(5);
    expect(body.items.filter((item: { type: string }) => item.type === 'clothing')).toHaveLength(3);
    expect(body.items[2]).toEqual({ id: 3, name: 'Wooden desk', type: 'furniture', cost: 300, tier: 2, gridWidth: 2, gridHeight: 1 });
    expect(body.items[7]).toEqual({ id: 8, name: 'Winter coat', type: 'clothing', cost: 900, tier: 3, slot: 'outer' });
  });

  test('A buys the Wooden desk: 500 - 300 = 200 points, and the desk is in the inventory (AC-3.3)', async () => {
    const { status, body } = await api.call('POST', '/store/buy', { token: buyerA.token, body: { itemId: WOODEN_DESK } });

    expect(status).toBe(200);
    expect(body.newBalance).toBe(200);
    expect(body.inventory.map((item: { name: string }) => item.name)).toEqual(['Wooden desk']);
    expect(api.shop.stored(buyerA.userId)).toEqual({ points: 200, lifetimePoints: 500, owned: [WOODEN_DESK] });

    const inventory = await api.call('GET', '/inventory', { token: buyerA.token });
    expect(inventory.body.items.map((item: { id: number }) => item.id)).toEqual([WOODEN_DESK]);
  });

  test('buying the desk again gives 409 ALREADY_OWNED and changes nothing (AT-3 step 4, AC-3.6)', async () => {
    const { status, body } = await api.call('POST', '/store/buy', { token: buyerA.token, body: { itemId: WOODEN_DESK } });

    expect([status, body]).toEqual([409, { error: 'ALREADY_OWNED' }]);
    expect(api.shop.stored(buyerA.userId)).toEqual({ points: 200, lifetimePoints: 500, owned: [WOODEN_DESK] });
  });

  test('B with too few points gets 409 NOT_ENOUGH_POINTS (AT-3 step 5, AC-3.4)', async () => {
    const { status, body } = await api.call('POST', '/store/buy', { token: buyerB.token, body: { itemId: WOODEN_DESK } });

    expect([status, body]).toEqual([409, { error: 'NOT_ENOUGH_POINTS' }]);
    expect(api.shop.stored(buyerB.userId)).toEqual({ points: 100, lifetimePoints: 500, owned: [] });
  });

  test('C gets 403 TIER_LOCKED for the Tier 3 coat although C has 950 points (AT-3 step 6, TC-05)', async () => {
    const { status, body } = await api.call('POST', '/store/buy', { token: buyerC.token, body: { itemId: WINTER_COAT } });

    expect([status, body]).toEqual([403, { error: 'TIER_LOCKED' }]);
    expect(api.shop.stored(buyerC.userId)).toEqual({ points: 950, lifetimePoints: 950, owned: [] });
  });

  test('an unknown item id gives 404; text or a missing id gives 400 (AT-3 step 9, AC-3.8)', async () => {
    const unknown = await api.call('POST', '/store/buy', { token: buyerA.token, body: { itemId: 9999 } });
    const injection = await api.call('POST', '/store/buy', { token: buyerA.token, body: { itemId: '1 OR 1=1' } });
    const missing = await api.call('POST', '/store/buy', { token: buyerA.token, body: {} });
    const fraction = await api.call('POST', '/store/buy', { token: buyerA.token, body: { itemId: 2.5 } });

    expect([unknown.status, unknown.body]).toEqual([404, { error: 'ITEM_NOT_FOUND' }]);
    expect([injection.status, injection.body]).toEqual([400, { error: 'INVALID_ITEM_ID' }]);
    expect(missing.status).toBe(400);
    expect(fraction.status).toBe(400);
    expect(api.shop.stored(buyerA.userId)).toEqual({ points: 200, lifetimePoints: 500, owned: [WOODEN_DESK] });
  });

  test('the buyer is the user of the token, not a user id in the body', async () => {
    const { status } = await api.call('POST', '/store/buy', {
      token: buyerB.token,
      body: { itemId: HOODIE, userId: buyerC.userId },
    });

    expect(status).toBe(200);
    expect(api.shop.stored(buyerB.userId)).toEqual({ points: 40, lifetimePoints: 500, owned: [HOODIE] });
    expect(api.shop.stored(buyerC.userId)).toEqual({ points: 950, lifetimePoints: 950, owned: [] });
  });
});

describe('Login required for the store (NFR-3, AT-3 step 10, AC-3.9)', () => {
  let api: Api;
  let buyer: { userId: number; token: string };
  beforeAll(async () => {
    api = await startApi();
    buyer = await loggedInUser(api, 'atest_buyer_e', 150, 150);
  });
  afterAll(() => stop(api));

  test.each([
    ['GET', '/store/items'],
    ['POST', '/store/buy'],
    ['GET', '/inventory'],
  ])('%s %s without a token gives 401', async (method, path) => {
    const { status, body } = await api.call(method, path, { body: method === 'POST' ? { itemId: HOODIE } : undefined });

    expect([status, body]).toEqual([401, { error: 'UNAUTHORIZED' }]);
  });

  // A changed or expired JWT is rejected by JwtTokenService (tests/auth/tokenService.test.ts);
  // here the fake token service rejects any text that is not one of its tokens.
  test('an invalid token or another header format gives 401 and nothing is bought', async () => {
    const changed = await api.call('POST', '/store/buy', { token: 'not-a-valid-token', body: { itemId: HOODIE } });
    const noScheme = await fetch(`http://127.0.0.1:${(api.server.address() as AddressInfo).port}/api/store/buy`, {
      method: 'POST',
      headers: { Authorization: buyer.token, 'Content-Type': 'application/json' },
      body: JSON.stringify({ itemId: HOODIE }),
    });

    expect(changed.status).toBe(401);
    expect(noScheme.status).toBe(401);
    expect(api.shop.stored(buyer.userId)).toEqual({ points: 150, lifetimePoints: 150, owned: [] });
  });
});

describe('Unexpected errors (NFR-3)', () => {
  let api: Api;
  beforeAll(async () => {
    const broken = new FakeStoreRepository();
    broken.findAllItems = async () => {
      throw new Error('connection to the database lost: password=secret');
    };
    api = await startApi(new StoreService(broken));
  });
  afterAll(() => stop(api));

  test('give 500 SERVER_ERROR without the internal error message', async () => {
    const original = console.error;
    console.error = () => {}; // keep the test output clean
    try {
      const { token } = await loggedInUser(api, 'student_9');
      const { status, body } = await api.call('GET', '/store/items', { token });

      expect([status, body]).toEqual([500, { error: 'SERVER_ERROR' }]);
    } finally {
      console.error = original;
    }
  });
});
