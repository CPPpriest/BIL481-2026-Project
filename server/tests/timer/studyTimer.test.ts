import { createServer, Server as HttpServer } from 'http';
import { AddressInfo } from 'net';
import { Server } from 'socket.io';
import { io as connect, Socket as ClientSocket } from 'socket.io-client';
import { JwtTokenService } from '../../src/auth/TokenService';
import { SavedSession, SessionRepository } from '../../src/db/SessionRepository';
import { NewUser, UserRecord, UserRepository, UserWithPassword } from '../../src/db/UserRepository';
import { LibraryRoom } from '../../src/library/LibraryRoom';
import { RoomState } from '../../src/library/RoomState';
import { StudySession } from '../../src/models/StudySession';
import { registerLibraryHandlers } from '../../src/sockets/libraryHandlers';
import { socketAuth } from '../../src/sockets/socketAuth';
import { registerTimerHandlers } from '../../src/sockets/timerHandlers';
import { StudyTimer } from '../../src/timer/StudyTimer';

class FakeUserRepository implements UserRepository {
  private readonly users = new Map<number, UserWithPassword>();

  seed(user: UserRecord): void {
    this.users.set(user.userId, { ...user, passwordHash: 'hash' });
  }

  async create(user: NewUser): Promise<UserRecord> {
    const created: UserWithPassword = {
      userId: this.users.size + 1,
      username: user.username,
      email: user.email,
      passwordHash: user.passwordHash,
      points: 0,
      lifetimePoints: 0,
    };
    this.users.set(created.userId, created);
    return created;
  }

  async findByLogin(): Promise<UserWithPassword | null> {
    return null;
  }

  async findById(userId: number): Promise<UserRecord | null> {
    return this.users.get(userId) ?? null;
  }

  credit(userId: number, amount: number): SavedSession {
    const user = this.users.get(userId);
    if (!user) throw new Error('User not found');
    user.points += amount;
    user.lifetimePoints += amount;
    return { sessionId: 1, points: user.points, lifetimePoints: user.lifetimePoints };
  }
}

class FakeSessionRepository implements SessionRepository {
  shouldFail = false;
  savedSessions: StudySession[] = [];

  constructor(private readonly users: FakeUserRepository) {}

  async pointsEarnedToday(): Promise<number> {
    return 0;
  }

  async saveFinishedSession(session: StudySession): Promise<SavedSession> {
    if (this.shouldFail) {
      throw new Error('DB connection lost');
    }
    this.savedSessions.push(session);
    const saved = this.users.credit(session.userId, session.pointsEarned);
    return { ...saved, sessionId: this.savedSessions.length };
  }
}

describe('StudyTimer State Pattern (UC2, FR-6, FR-7)', () => {
  test('starts in IDLE and ignores illegal pause/resume/finish calls', () => {
    let now = 1_000_000;
    const timer = new StudyTimer(1, () => now);

    expect(timer.getStateName()).toBe('IDLE');
    timer.pauseTimer();
    timer.resumeTimer();
    expect(timer.finishTimer()).toBeNull();
    expect(timer.getStateName()).toBe('IDLE');
    expect(timer.getActiveDuration()).toBe(0);
  });

  test('computes active duration excluding manual and automatic pauses, and increments pausedCount only on autoPause', () => {
    let now = 0;
    const timer = new StudyTimer(1, () => now);

    timer.startTimer();
    expect(timer.getStateName()).toBe('RUNNING');
    now += 600_000;

    timer.pauseTimer();
    expect(timer.getStateName()).toBe('PAUSED');
    expect(timer.getPausedCount()).toBe(0);
    now += 300_000;

    timer.resumeTimer();
    expect(timer.getStateName()).toBe('RUNNING');
    now += 300_000;

    timer.autoPauseTimer();
    expect(timer.getStateName()).toBe('PAUSED');
    expect(timer.getPausedCount()).toBe(1);
    now += 180_000;

    timer.autoPauseTimer();
    expect(timer.getPausedCount()).toBe(1);

    timer.resumeTimer();
    now += 900_000;

    const session = timer.finishTimer();
    expect(session).not.toBeNull();
    expect(session!.activeDurationSec).toBe(1800);
    expect(session!.pausedCount).toBe(1);
    expect(timer.getStateName()).toBe('IDLE');
  });
});

describe('Timer WebSocket integration (UC2 + UC1 status sync, AC-2.8)', () => {
  const tokens = new JwtTokenService('test-secret-that-is-at-least-32-characters-long');
  let httpServer: HttpServer;
  let io: Server;
  let url: string;
  let now: number;
  let room: LibraryRoom;
  let users: FakeUserRepository;
  let sessions: FakeSessionRepository;
  const clients: ClientSocket[] = [];

  beforeEach((done) => {
    now = 10_000;
    httpServer = createServer();
    io = new Server(httpServer);
    room = new LibraryRoom();
    users = new FakeUserRepository();
    users.seed({ userId: 1, username: 'alice', email: 'a@test.com', points: 50, lifetimePoints: 200 });
    users.seed({ userId: 2, username: 'bob', email: 'b@test.com', points: 0, lifetimePoints: 0 });
    sessions = new FakeSessionRepository(users);

    io.use(socketAuth(tokens));
    registerLibraryHandlers(io, room);
    registerTimerHandlers(io, { room, users, sessions, nowMs: () => now });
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

  test('timer:finish releases seat, returns lifetimePoints in session:result, and updates avatar status', async () => {
    const alice = await connectAs(1, 'alice');
    const bob = await connectAs(2, 'bob');

    await new Promise<void>((res) => alice.emit('library:join', () => res()));
    await new Promise<void>((res) => bob.emit('library:join', () => res()));
    await new Promise<void>((res) => alice.emit('seat:take', { seatId: 3 }, () => res()));

    const bobStudying = new Promise<RoomState>((res) => {
      bob.on('room:state', (s: RoomState) => {
        if (s.users.find((u) => u.userId === 1)?.status === 'STUDYING') res(s);
      });
    });
    alice.emit('timer:start');
    await bobStudying;

    now += 30 * 60_000;
    const bobPaused = new Promise<RoomState>((res) => {
      bob.on('room:state', (s: RoomState) => {
        if (s.users.find((u) => u.userId === 1)?.status === 'IDLE (PAUSED)') res(s);
      });
    });
    alice.emit('timer:autoPause');
    await bobPaused;

    const resultPromise = new Promise<any>((res) => alice.once('session:result', res));
    alice.emit('timer:finish');
    const result = await resultPromise;

    expect(result.earnedPoints).toBe(150);
    expect(result.newBalance).toBe(200);
    expect(result.lifetimePoints).toBe(350);
    expect(result.pausedCount).toBe(1);

    // AC-2.8: koltuk boşalmış ve kullanıcı AVAILABLE olmuş olmalı
    const state = room.getRoomState();
    expect(state.seats[2].occupant).toBeNull();
    expect(state.users.find((u) => u.userId === 1)).toMatchObject({ seatId: null, status: 'AVAILABLE' });
  });

  test('returns SAVE_FAILED without crashing when session persistence throws', async () => {
    const errSpy = jest.spyOn(console, 'error').mockImplementation(() => {});
    sessions.shouldFail = true;

    const alice = await connectAs(1, 'alice');
    await new Promise<void>((res) => alice.emit('library:join', () => res()));
    await new Promise<void>((res) => alice.emit('seat:take', { seatId: 4 }, () => res()));
    await new Promise<void>((res) => alice.emit('timer:start', () => res()));
    now += 15 * 60_000;

    const ack = await new Promise<any>((res) => alice.emit('timer:finish', res));
    expect(ack).toEqual({ ok: false, error: 'SAVE_FAILED' });
    errSpy.mockRestore();
  });
});