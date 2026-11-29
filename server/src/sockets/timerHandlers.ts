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
  users: UserRepository;
  sessions: SessionRepository;
  pointService?: PointService;
  nowMs?: () => number;
}

type TimerAck = (res: { ok: true; timer: TimerSnapshot } | { ok: false; error: string }) => void;

function statusForTimer(state: TimerSnapshot['state']): AvatarStatus {
  if (state === 'RUNNING') return 'STUDYING';
  if (state === 'PAUSED') return 'IDLE (PAUSED)';
  return 'AVAILABLE';
}

/**
 * Use Case 2 WebSocket olayları (FR-6, FR-7, FR-8, FR-15, FR-16, AC-2.8, Design Document 2.3 & 3.2):
 *   client -> server: timer:start, timer:pause, timer:resume, timer:autoPause, timer:finish
 *   server -> client: timer:state, session:result ve room:state
 */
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

    // Bağlantı kurulduğunda veya yeniden bağlanıldığında mevcut sayaç durumunu gönder (FR-15)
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

      try {
        const record = await deps.users.findById(user.userId);
        const domainUser = new User(
          user.userId,
          record?.points ?? 0,
          record?.lifetimePoints ?? 0,
        );
        const earnedToday = await deps.sessions.pointsEarnedToday(user.userId);
        const pointResult = pointService.awardPoints(domainUser, session, earnedToday);
        const saved = await deps.sessions.saveFinishedSession(session);
        pointResult.newBalance = saved.points;

        // Design Document 3.2 step 6 & AC-2.8: oturum bitince koltuğu boşalt ve durumu AVAILABLE yap
        deps.room.releaseSeat(user.userId);
        const snapshot = timer.getSnapshot();
        socket.emit('timer:state', snapshot);
        if (typeof ack === 'function') {
          ack({ ok: true, timer: snapshot });
        }

        socket.emit('session:result', {
          ...pointResult,
          lifetimePoints: saved.lifetimePoints,
          activeDurationSec: session.activeDurationSec,
          pausedCount: session.pausedCount,
        });
      } catch (err) {
        console.error('Failed to finish study session:', err);
        if (typeof ack === 'function') {
          ack({ ok: false, error: 'SAVE_FAILED' });
        }
      }
    });
  });

  return timers;
}