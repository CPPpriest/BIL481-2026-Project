// Library room data as the server sends it (same types as server/src/library/RoomState.ts).

/** Avatar status of a user in the library (FR-3). It follows the study timer (UC2). */
export type AvatarStatus = 'AVAILABLE' | 'STUDYING' | 'IDLE (PAUSED)';

/** A user in the library: the seat is null until the user sits down. */
export interface RoomUser {
  userId: number;
  username: string;
  seatId: number | null;
  status: AvatarStatus;
}

/** One of the 24 seats. Seats 1-4 are at table 1, 5-8 at table 2, and so on. */
export interface SeatState {
  seatId: number;
  table: number;
  occupant: RoomUser | null;
}

/** The full room state of `room:state` (Design Document 2.3). */
export interface RoomState {
  seats: SeatState[];
  users: RoomUser[];
}

export type RoomError = 'NOT_IN_LIBRARY' | 'INVALID_SEAT' | 'SEAT_OCCUPIED';

/** Answer of `seat:take`. */
export type RoomResult = { ok: true } | { ok: false; error: RoomError };

/** A chat message of `chat:new` (FR-5). */
export interface ChatBubble {
  userId: number;
  username: string;
  kind: 'text' | 'emoji';
  /** Shown as plain text, never as HTML (NFR-3, AC-1.10). */
  content: string;
  sentAt: string;
}

/** Six tables with four seats each (Design Document 2.4, AC-1.1). */
export const TABLE_COUNT = 6;
export const SEATS_PER_TABLE = 4;
