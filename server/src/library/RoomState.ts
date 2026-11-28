/**
 * Data types of the library room (UC1). The room state is what the server
 * pushes to every client as `room:state` (Design Document 2.3).
 */

/** Avatar status of a user in the library (FR-3). It follows the study timer (UC2). */
export type AvatarStatus = 'AVAILABLE' | 'STUDYING' | 'IDLE (PAUSED)';

export const AVATAR_STATUSES: readonly AvatarStatus[] = ['AVAILABLE', 'STUDYING', 'IDLE (PAUSED)'];

/** The library has six tables with four seats each (Design 2.4, wf_library.png; AC-1.1). */
export const TABLE_COUNT = 6;
export const SEATS_PER_TABLE = 4;
export const SEAT_COUNT = TABLE_COUNT * SEATS_PER_TABLE;

/** A user who is in the library. */
export interface LibraryUser {
  userId: number;
  username: string;
}

/** A user as shown to the other clients: the seat is null until the user sits down. */
export interface RoomUser extends LibraryUser {
  seatId: number | null;
  status: AvatarStatus;
}

/** One seat of the grid. Seats are numbered 1 to 24; seats 1-4 are at table 1, 5-8 at table 2, and so on. */
export interface SeatState {
  seatId: number;
  table: number;
  /** The seated user, or null if the seat is empty (FR-3). */
  occupant: RoomUser | null;
}

/** The full room state sent as `room:state` after every change. */
export interface RoomState {
  seats: SeatState[];
  users: RoomUser[];
}

/** Why a request to the room was rejected. */
export type RoomError = 'NOT_IN_LIBRARY' | 'INVALID_SEAT' | 'SEAT_OCCUPIED';

export type RoomResult = { ok: true } | { ok: false; error: RoomError };

/** A chat bubble shown above the sender's avatar (FR-5), sent as `chat:new`. */
export interface ChatBubble {
  userId: number;
  username: string;
  kind: 'text' | 'emoji';
  /** The text or the emoji. Clients must show it as plain text, never as HTML (NFR-3, AC-1.10). */
  content: string;
  sentAt: string;
}

export function tableOfSeat(seatId: number): number {
  return Math.ceil(seatId / SEATS_PER_TABLE);
}
