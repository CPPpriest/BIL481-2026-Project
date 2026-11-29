import { createServer, Server as HttpServer } from 'http';
import { AddressInfo } from 'net';
import { Server } from 'socket.io';
import { io as connect, Socket as ClientSocket } from 'socket.io-client';
import { JwtTokenService } from '../../src/auth/TokenService';
import { LibraryRoom } from '../../src/library/LibraryRoom';
import { RoomState } from '../../src/library/RoomState';
import { registerLibraryHandlers } from '../../src/sockets/libraryHandlers';
import { socketAuth } from '../../src/sockets/socketAuth';
import { registerTimerHandlers } from '../../src/sockets/timerHandlers';
import { StudyTimer } from '../../src/timer/StudyTimer';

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

    //10 dakika(600 sn) çalış
    timer.startTimer();
    expect(timer.getStateName()).toBe('RUNNING');
    now += 600_000;

    //5 dakika(300 sn) manuel mola: pausedCount 0 kalır
    timer.pauseTimer();
    expect(timer.getStateName()).toBe('PAUSED');
    expect(timer.getPausedCount()).toBe(0);
    now += 300_000;

    //devam et ve 5 dakika(300 sn) çalış
    timer.resumeTimer();
    expect(timer.getStateName()).toBe('RUNNING');
    now += 300_000;

    //3 dakika (180 sn) otomatik duraklatma(sekme değiştirdi): pausedCount 1 olmalı
    timer.autoPauseTimer();
    expect(timer.getStateName()).toBe('PAUSED');
    expect(timer.getPausedCount()).toBe(1);
    now += 180_000;

    //zaten duraklatılmışken tekrar autoPause gelirse çift saymamalı
    timer.autoPauseTimer();
    expect(timer.getPausedCount()).toBe(1);

    //devam et ve 15 dakika(900 sn) daha çalış
    timer.resumeTimer();
    now += 900_000;

    const session = timer.finishTimer();
    expect(session).not.toBeNull();
    expect(session!.activeDurationSec).toBe(1800); //30 dk
    expect(session!.pausedCount).toBe(1);
    expect(timer.getStateName()).toBe('IDLE');
  });
});

describe('Timer WebSocket integration (UC2 + UC1 status sync)', () => {
  const tokens = new JwtTokenService('test-secret-that-is-at-least-32-characters-long');
  let httpServer: HttpServer;
  let io: Server;
  let url: string;
  let now: number;
  const clients: ClientSocket[] = [];

  beforeEach((done) => {
    now = 10_000;
    httpServer = createServer();
    io = new Server(httpServer);
    const room = new LibraryRoom();
    io.use(socketAuth(tokens));
    registerLibraryHandlers(io, room);
    registerTimerHandlers(io, { room, nowMs: () => now });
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

  test('timer:start, timer:autoPause, timer:resume update avatar status in room:state and timer:finish awards points', async () => {
    const alice = await connectAs(1, 'alice');
    const bob = await connectAs(2, 'bob');

    await new Promise<void>((res) => alice.emit('library:join', () => res()));
    await new Promise<void>((res) => bob.emit('library:join', () => res()));
    await new Promise<void>((res) => alice.emit('seat:take', { seatId: 3 }, () => res()));

    //başlat: Bob, Alice'i STUDYING olarak görür
    const bobStudying = new Promise<RoomState>((res) => {
      bob.on('room:state', (s: RoomState) => {
        if (s.users.find((u) => u.userId === 1)?.status === 'STUDYING') res(s);
      });
    });
    alice.emit('timer:start');
    await bobStudying;

    //30 dk ilerlet ve sekme gizle (autoPause):Bob, Alice'i IDLE (PAUSED) görür
    now += 30 * 60_000;
    const bobPaused = new Promise<RoomState>((res) => {
      bob.on('room:state', (s: RoomState) => {
        if (s.users.find((u) => u.userId === 1)?.status === 'IDLE (PAUSED)') res(s);
      });
    });
    alice.emit('timer:autoPause');
    await bobPaused;

    //bitir:30 dk * 5 = 150 puan sonucu döncek
    const resultPromise = new Promise<any>((res) => alice.once('session:result', res));
    alice.emit('timer:finish');
    const result = await resultPromise;
    expect(result.earnedPoints).toBe(150);
    expect(result.pausedCount).toBe(1);
  });
});