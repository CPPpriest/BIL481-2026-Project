import { createServer, Server as HttpServer } from 'http';
import { AddressInfo } from 'net';
import { Server } from 'socket.io';
import { io as connect, Socket as ClientSocket } from 'socket.io-client';
import { JwtTokenService } from '../../src/auth/TokenService';
import { LibraryRoom } from '../../src/library/LibraryRoom';
import { RoomResult, RoomState } from '../../src/library/RoomState';
import { registerLibraryHandlers } from '../../src/sockets/libraryHandlers';
import { socketAuth } from '../../src/sockets/socketAuth';

/**
 * UC1 over real Socket.io connections: the event names of Design Document 2.3,
 * authenticated sockets (NFR-3), and the room:state pushes of the Observer Pattern.
 */

const tokens = new JwtTokenService('test-secret-that-is-at-least-32-characters-long');
let httpServer: HttpServer;
let io: Server;
let url: string;
const clients: ClientSocket[] = [];

beforeEach((done) => {
  httpServer = createServer();
  io = new Server(httpServer);
  io.use(socketAuth(tokens));
  registerLibraryHandlers(io, new LibraryRoom());
  httpServer.listen(0, () => {
    url = `http://localhost:${(httpServer.address() as AddressInfo).port}`;
    done();
  });
});

afterEach((done) => {
  clients.splice(0).forEach((c) => c.disconnect());
  io.close(() => done());
});

function connectAs(userId: number, username: string): Promise<ClientSocket> {
  const socket = connect(url, { auth: { token: tokens.issue({ userId, username }) }, transports: ['websocket'] });
  clients.push(socket);
  return new Promise((resolve, reject) => {
    socket.on('connect', () => resolve(socket));
    socket.on('connect_error', reject);
  });
}

function nextState(socket: ClientSocket): Promise<RoomState> {
  return new Promise((resolve) => socket.once('room:state', resolve));
}

function request(socket: ClientSocket, event: string, payload?: unknown): Promise<RoomResult> {
  return new Promise((resolve) => {
    if (payload === undefined) {
      socket.emit(event, resolve);
    } else {
      socket.emit(event, payload, resolve);
    }
  });
}

async function joinedClient(userId: number, username: string): Promise<ClientSocket> {
  const socket = await connectAs(userId, username);
  const firstState = nextState(socket);
  await request(socket, 'library:join');
  await firstState;
  return socket;
}

describe('Library sockets (UC1)', () => {
  test('a connection without a valid token is refused (AC-1.11, NFR-3)', async () => {
    for (const auth of [{}, { token: 'not-a-token' }]) {
      const socket = connect(url, { auth, transports: ['websocket'] });
      clients.push(socket);
      const error = await new Promise<Error>((resolve) => socket.on('connect_error', resolve));
      expect(error.message).toBe('UNAUTHORIZED');
    }
  });

  test('library:join pushes room:state with 24 seats to the joining user', async () => {
    const a = await connectAs(1, 'atest_reader_a');
    const state = nextState(a);
    expect(await request(a, 'library:join')).toEqual({ ok: true });
    const received = await state;
    expect(received.seats).toHaveLength(24);
    expect(received.users).toEqual([{ userId: 1, username: 'atest_reader_a', seatId: null, status: 'AVAILABLE' }]);
  });

  test('seat:take is pushed to the other users (AC-1.3)', async () => {
    const a = await joinedClient(1, 'atest_reader_a');
    const b = await joinedClient(2, 'atest_reader_b');
    const stateOnB = nextState(b);
    expect(await request(a, 'seat:take', { seatId: 1 })).toEqual({ ok: true });
    const state = await stateOnB;
    expect(state.seats[0].occupant).toMatchObject({ userId: 1, seatId: 1, status: 'AVAILABLE' });
  });

  test('taking an occupied seat is rejected to the sender only and the others get no push (AC-1.4)', async () => {
    const a = await joinedClient(1, 'atest_reader_a');
    const b = await joinedClient(2, 'atest_reader_b');
    await request(a, 'seat:take', { seatId: 1 });
    const pushesOnA: RoomState[] = [];
    a.on('room:state', (s: RoomState) => pushesOnA.push(s));
    expect(await request(b, 'seat:take', { seatId: 1 })).toEqual({ ok: false, error: 'SEAT_OCCUPIED' });
    await new Promise((r) => setTimeout(r, 100));
    expect(pushesOnA).toHaveLength(0);
  });

  test('seat:take before library:join is rejected', async () => {
    const a = await connectAs(1, 'atest_reader_a');
    expect(await request(a, 'seat:take', { seatId: 1 })).toEqual({ ok: false, error: 'NOT_IN_LIBRARY' });
  });

  test('library:leave frees the seat for the others (AC-1.8)', async () => {
    const a = await joinedClient(1, 'atest_reader_a');
    const c = await joinedClient(3, 'atest_reader_c');
    await request(c, 'seat:take', { seatId: 6 });
    const stateOnA = nextState(a);
    await request(c, 'library:leave');
    const state = await stateOnA;
    expect(state.seats[5].occupant).toBeNull();
    expect(state.users.map((u) => u.userId)).toEqual([1]);
  });

  test('closing the connection counts as leaving (AC-1.8)', async () => {
    const a = await joinedClient(1, 'atest_reader_a');
    const c = await joinedClient(3, 'atest_reader_c');
    await request(c, 'seat:take', { seatId: 6 });
    const stateOnA = nextState(a);
    c.disconnect();
    const state = await stateOnA;
    expect(state.seats[5].occupant).toBeNull();
  });

  test('a room update reaches another client within 200 ms (AC-1.9, local check of NFR-1)', async () => {
    const a = await joinedClient(1, 'atest_reader_a');
    const b = await joinedClient(2, 'atest_reader_b');
    const started = Date.now();
    const stateOnB = nextState(b);
    a.emit('seat:take', { seatId: 2 });
    await stateOnB;
    expect(Date.now() - started).toBeLessThanOrEqual(200);
  });
});
