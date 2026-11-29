import type { Server, Socket } from 'socket.io';
import { SessionRepository } from '../db/SessionRepository';
import { UserRepository } from '../db/UserRepository';
import { LibraryRoom } from '../library/LibraryRoom';
import { AvatarStatus } from '../library/RoomState';
import { User } from '../models/User';
import { PointService } from '../points/PointService';
import { StudyTimer } from '../timer/StudyTimer';
import { TimerSnapshot } from '../timer/TimerState';
import { SocketUser } from './socketAuth';

export interface TimerHandlerDeps {
  room: LibraryRoom;
  pointService?: PointService;
  users?: UserRepository;
  sessions?: SessionRepository;
  nowMs?: () => number;
}

type TimerAck = (res: { ok: true; timer: TimerSnapshot } | { ok: false; error: string }) => void;

function statusForTimer(state: TimerSnapshot['state']): AvatarStatus {
  if (state === 'RUNNING') return 'STUDYING';
  if (state === 'PAUSED') return 'IDLE (PAUSED)';
  return 'AVAILABLE';
}

export function registerTimerHandlers(io: Server, deps: TimerHandlerDeps): Map<number, StudyTimer> {
  const timers = new Map<number, StudyTimer>();
  const pointService = deps.pointService ?? new PointService();

  const getOrCreateTimer = (userId: number): StudyTimer => {
    let timer = timers.get(userId);
    if (!timer) {
      timer = new StudyTimer(userId, deps.nowMs);
      timers.set(userId, timer);
    }
    return timer;
  };

  io.on('connection', (socket: Socket) => {
    const { user } = socket.data as SocketUser;
    const timer = getOrCreateTimer(user.userId);

    //bağlantı kurulduğunda veya yeniden bağlanıldığında mevcut sayaç durumunu gönder
    socket.emit('timer:state', timer.getSnapshot());

    const isSeated = (): boolean => {
      const state = deps.room.getRoomState();
      return state.users.some((u) => u.userId === user.userId && u.seatId !== null);
    };

    const syncState = (ack?: TimerAck): void => {
      const snapshot = timer.getSnapshot();
      deps.room.setStatus(user.userId, statusForTimer(snapshot.state));
      socket.emit('timer:state', snapshot);
      if (typeof ack === 'function') {
        ack({ ok: true, timer: snapshot });
      }
    };

    socket.on('timer:start', (ack?: TimerAck) => {
      if (!isSeated()) {
        if (typeof ack === 'function') ack({ ok: false, error: 'NOT_SEATED' });
        return;
      }
      timer.startTimer();
      syncState(ack);
    });

    socket.on('timer:pause', (ack?: TimerAck) => {
      timer.pauseTimer();
      syncState(ack);
    });

    socket.on('timer:autoPause', (ack?: TimerAck) => {
      timer.autoPauseTimer();
      syncState(ack);
    });

    socket.on('timer:resume', (ack?: TimerAck) => {
      timer.resumeTimer();
      syncState(ack);
    });

    socket.on('timer:finish', async (ack?: TimerAck) => {
      const session = timer.finishTimer();
      if (!session) {
        if (typeof ack === 'function') ack({ ok: false, error: 'TIMER_IDLE' });
        return;
      }

      const record = deps.users ? await deps.users.findById(user.userId) : null;
      const domainUser = new User(
        user.userId,
        record?.points ?? 0,
        record?.lifetimePoints ?? 0,
      );
      const earnedToday = deps.sessions ? await deps.sessions.pointsEarnedToday(user.userId) : 0;
      const pointResult = pointService.awardPoints(domainUser, session, earnedToday);

      if (deps.sessions) {
        const saved = await deps.sessions.saveFinishedSession(session);
        pointResult.newBalance = saved.points;
      }

      syncState(ack);
      socket.emit('session:result', {
        ...pointResult,
        activeDurationSec: session.activeDurationSec,
        pausedCount: session.pausedCount,
      });
    });
  });

  return timers;
}