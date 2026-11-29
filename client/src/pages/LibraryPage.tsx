import { useState } from 'react';
import { useSession } from '../auth/AuthContext';
import { SeatGrid } from '../components/SeatGrid';
import { StudyTimerPanel } from '../components/StudyTimerPanel';
import { SEAT_ERROR_MESSAGES } from '../library/layout';
import { useLibraryRoom } from '../library/useLibraryRoom';
import { useSocket } from '../SocketContext';

/**
 * The library screen (Use Case 1 and 2, Design Document 2.4, wf_library.png):
 * the grid of six tables on the left; the study timer and the chat on the right.
 * Opening the screen joins the library; leaving the screen leaves it (FR-3, AC-1.8).
 */
export function LibraryPage() {
  const { connected } = useSocket();
  const { user } = useSession();
  const { room, bubbles, takeSeat } = useLibraryRoom();
  const [pendingSeat, setPendingSeat] = useState<number | null>(null);
  const [seatError, setSeatError] = useState<string | null>(null);

  const onTakeSeat = async (seatId: number) => {
    setPendingSeat(seatId);
    setSeatError(null);
    const result = await takeSeat(seatId);
    setPendingSeat(null);
    if (!result.ok) setSeatError(SEAT_ERROR_MESSAGES[result.error]);
  };

  const me = room?.users.find((roomUser) => roomUser.userId === user.userId);

  return (
    <div className="library">
      <section className="library-main">
        <div className="library-header">
          <h1>Ground-floor library</h1>
          <span className="muted">3 × 2 tables, 4 seats each</span>
          <div className="legend" aria-label="Status legend">
            <span className="status-pill status-studying">STUDYING</span>
            <span className="status-pill status-paused">IDLE (PAUSED)</span>
            <span className="status-pill status-available">AVAILABLE</span>
            <span className="muted">○ empty seat</span>
          </div>
        </div>

        {!connected && (
          <p className="reconnect-banner" role="status">
            Reconnecting… The library is shown again when the connection is back.
          </p>
        )}
        {seatError && (
          <p className="form-error" role="alert">
            {seatError}
          </p>
        )}
        {room && !me?.seatId && <p className="muted">Click an empty seat to sit down. The study timer starts only while you are seated.</p>}

        {room ? (
          <SeatGrid room={room} bubbles={bubbles} myUserId={user.userId} pendingSeat={pendingSeat} onTakeSeat={onTakeSeat} />
        ) : (
          <p className="muted">Joining the library…</p>
        )}
      </section>

      <aside className="library-side">
        <StudyTimerPanel />
        {/* Chat panel (FR-5, task of Nildeniz): replace this placeholder with <ChatPanel />. */}
        <section className="chat-slot" aria-label="Chat">
          <h2>Chat (text and emoji only)</h2>
          <p className="muted">The chat panel is added here.</p>
        </section>
      </aside>
    </div>
  );
}
