import { initialOf, seatsByTable } from '../library/layout';
import type { ShownBubble } from '../library/useLibraryRoom';
import type { RoomState, SeatState } from '../library/types';

interface SeatGridProps {
  room: RoomState;
  bubbles: Record<number, ShownBubble>;
  myUserId: number;
  /** The seat that is being requested right now, or null. */
  pendingSeat: number | null;
  onTakeSeat(seatId: number): void;
}

const STATUS_CLASS = {
  AVAILABLE: 'available',
  STUDYING: 'studying',
  'IDLE (PAUSED)': 'paused',
} as const;

/**
 * The library grid of Design Document 2.4: six tables with four seats each
 * (FR-3, AC-1.1). Every seated user is shown with an avatar and the status
 * AVAILABLE, STUDYING, or IDLE (PAUSED) (AC-1.2). An empty seat can be taken
 * with a click (FR-4, AC-1.3); an occupied seat cannot be selected (AC-1.4).
 * The newest chat message of a user is shown above the avatar (FR-5).
 */
export function SeatGrid({ room, bubbles, myUserId, pendingSeat, onTakeSeat }: SeatGridProps) {
  const renderSeat = (seat: SeatState) => {
    const occupant = seat.occupant;
    if (!occupant) {
      return (
        <button
          key={seat.seatId}
          type="button"
          className="seat seat-empty"
          data-testid={`seat-${seat.seatId}`}
          disabled={pendingSeat !== null}
          onClick={() => onTakeSeat(seat.seatId)}
          aria-label={`Seat ${seat.seatId} at table ${seat.table}, empty: take this seat`}
          title="Take this seat"
        >
          <span className="avatar avatar-empty" aria-hidden="true" />
          <span className="seat-name muted">{pendingSeat === seat.seatId ? 'taking…' : 'empty'}</span>
        </button>
      );
    }
    const bubble = bubbles[occupant.userId];
    const isMe = occupant.userId === myUserId;
    return (
      <div
        key={seat.seatId}
        className={isMe ? 'seat seat-taken seat-me' : 'seat seat-taken'}
        data-testid={`seat-${seat.seatId}`}
        aria-label={`Seat ${seat.seatId} at table ${seat.table}: ${occupant.username}, ${occupant.status}`}
      >
        {bubble && (
          <span
            className={bubble.kind === 'emoji' ? 'bubble bubble-emoji' : 'bubble'}
            data-testid={`bubble-${occupant.userId}`}
            title={bubble.content}
          >
            {bubble.content}
          </span>
        )}
        <span className={`avatar avatar-${STATUS_CLASS[occupant.status]}`} aria-hidden="true">
          {initialOf(occupant.username)}
        </span>
        <span className="seat-name">{isMe ? 'You' : occupant.username}</span>
        <span className={`status-pill status-${STATUS_CLASS[occupant.status]}`}>{occupant.status}</span>
      </div>
    );
  };

  return (
    <div className="table-grid">
      {seatsByTable(room).map((seats, index) => (
        <div key={index} className="library-table" data-testid={`table-${index + 1}`}>
          <div className="seat-row">{seats.slice(0, 2).map(renderSeat)}</div>
          <div className="table-bar">Table {index + 1}</div>
          <div className="seat-row">{seats.slice(2, 4).map(renderSeat)}</div>
        </div>
      ))}
    </div>
  );
}
