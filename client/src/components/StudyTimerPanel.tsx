import { useEffect, useRef, useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { useSocket } from '../SocketContext';

export type TimerStateName = 'IDLE' | 'RUNNING' | 'PAUSED';

export interface TimerSnapshot {
  state: TimerStateName;
  activeDurationSec: number;
  pausedCount: number;
}

export interface SessionResult {
  earnedPoints: number;
  newBalance: number;
  lifetimePoints: number;
  newTier: number;
  tierUnlocked: boolean;
  activeDurationSec: number;
  pausedCount: number;
}

function formatDuration(totalSec: number): string {
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  return `${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
}

//Yetkili süre sunucuda tutulur; sekme gizlendiğinde anti-cheat için timer:autoPause gönderilir.
export function StudyTimerPanel() {
  const { socket, connected } = useSocket();
  const { updateUser } = useAuth();

  const [timer, setTimer] = useState<TimerSnapshot>({
    state: 'IDLE',
    activeDurationSec: 0,
    pausedCount: 0,
  });
  const [displaySec, setDisplaySec] = useState<number>(0);
  const [lastResult, setLastResult] = useState<SessionResult | null>(null);
  const [error, setError] = useState<string | null>(null);

  //Yalnızca otomatik duraklatılan oturumların sekme geri gelince otomatik devam etmesi için
  const autoPausedRef = useRef<boolean>(false);
  const stateRef = useRef<TimerStateName>('IDLE');
  stateRef.current = timer.state;

  useEffect(() => {
    setDisplaySec(timer.activeDurationSec);
  }, [timer]);

  //Sunucu RUNNING durumundayken ekranda saniyeyi akıcı şekilde ilerlet
  useEffect(() => {
    if (timer.state !== 'RUNNING') return;
    const id = window.setInterval(() => {
      setDisplaySec((prev) => prev + 1);
    }, 1000);
    return () => window.clearInterval(id);
  }, [timer.state]);

  //Socket olaylarını dinle: timer:state ve session:result
  useEffect(() => {
    if (!socket) return;

    const onTimerState = (snapshot: TimerSnapshot) => {
      setTimer(snapshot);
      if (snapshot.state !== 'PAUSED') {
        autoPausedRef.current = false;
      }
    };

    const onSessionResult = (result: SessionResult) => {
      setLastResult(result);
      updateUser({
        points: result.newBalance,
        lifetimePoints: result.lifetimePoints,
        tier: result.newTier,
      });
    };

    socket.on('timer:state', onTimerState);
    socket.on('session:result', onSessionResult);

    return () => {
      socket.off('timer:state', onTimerState);
      socket.off('session:result', onSessionResult);
    };
  }, [socket, updateUser]);

  //Anti-cheat:sekme gizlenince timer:autoPause, tekrar görünür olunca timer:resume
  useEffect(() => {
    if (!socket) return;

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'hidden') {
        if (stateRef.current === 'RUNNING') {
          autoPausedRef.current = true;
          socket.emit('timer:autoPause');
        }
      } else if (document.visibilityState === 'visible') {
        if (stateRef.current === 'PAUSED' && autoPausedRef.current) {
          autoPausedRef.current = false;
          socket.emit('timer:resume');
        }
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    return () => document.removeEventListener('visibilitychange', handleVisibilityChange);
  }, [socket]);

  const sendCommand = (event: 'timer:start' | 'timer:pause' | 'timer:resume' | 'timer:finish') => {
    if (!socket) return;
    setError(null);
    if (event === 'timer:pause') {
      autoPausedRef.current = false; //Manuel mola:sekme değişiminde otomatik devam etmez
    }
    if (event === 'timer:start') {
      setLastResult(null);
    }
    socket.emit(event, (res?: { ok: boolean; error?: string }) => {
      if (res && !res.ok) {
        setError(res.error === 'NOT_SEATED' ? 'Please take a seat in the library first.' : res.error ?? 'Action failed');
      }
    });
  };

  return (
    <aside className="timer-panel" aria-label="Study Timer" style={{ border: '1.5px solid var(--ink)', borderRadius: 8, padding: 16, maxWidth: 340 }}>
      <h2 style={{ marginTop: 0 }}>Study Timer</h2>
      <div className="muted" data-testid="timer-state">
        Status: <strong>{timer.state}</strong> {timer.pausedCount > 0 && `(Auto-pauses: ${timer.pausedCount})`}
      </div>
      <div style={{ fontSize: '2.25rem', fontWeight: 700, margin: '12px 0' }} data-testid="timer-clock">
        {formatDuration(displaySec)}
      </div>

      <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
        {timer.state === 'IDLE' && (
          <button type="button" className="primary" disabled={!connected} onClick={() => sendCommand('timer:start')}>
            Start
          </button>
        )}
        {timer.state === 'RUNNING' && (
          <>
            <button type="button" className="filter" disabled={!connected} onClick={() => sendCommand('timer:pause')}>
              Pause
            </button>
            <button type="button" className="primary" disabled={!connected} onClick={() => sendCommand('timer:finish')}>
              Finish
            </button>
          </>
        )}
        {timer.state === 'PAUSED' && (
          <>
            <button type="button" className="primary" disabled={!connected} onClick={() => sendCommand('timer:resume')}>
              Resume
            </button>
            <button type="button" className="filter" disabled={!connected} onClick={() => sendCommand('timer:finish')}>
              Finish
            </button>
          </>
        )}
      </div>

      {error && (
        <p className="form-error" role="alert" style={{ marginTop: 10 }}>
          {error}
        </p>
      )}

      {lastResult && (
        <div className="notice success" style={{ position: 'static', width: '100%', marginTop: 12 }} role="status">
          <strong>Session finished!</strong>
          <span>
            Active time: {formatDuration(lastResult.activeDurationSec)} · +{lastResult.earnedPoints} pts
            {lastResult.tierUnlocked ? ` · Tier ${lastResult.newTier} unlocked!` : ''}
          </span>
        </div>
      )}
    </aside>
  );
}