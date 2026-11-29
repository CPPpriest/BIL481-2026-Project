import { RoomError, RoomState, SEATS_PER_TABLE, SeatState, TABLE_COUNT } from './types';

/**
 * The seats grouped by table: element 0 holds the four seats of table 1, and so on.
 * Within a table the seats are in the order top left, top right, bottom left, bottom right.
 */
export function seatsByTable(room: RoomState): SeatState[][] {
  const tables: SeatState[][] = Array.from({ length: TABLE_COUNT }, () => []);
  for (const seat of [...room.seats].sort((a, b) => a.seatId - b.seatId)) {
    const index = Math.ceil(seat.seatId / SEATS_PER_TABLE) - 1;
    if (index >= 0 && index < TABLE_COUNT) tables[index].push(seat);
  }
  return tables;
}

/** The letter shown in the avatar circle. */
export function initialOf(username: string): string {
  return username.trim().charAt(0).toUpperCase() || '?';
}

/** The message shown when the server rejects `seat:take`. */
export const SEAT_ERROR_MESSAGES: Record<RoomError, string> = {
  SEAT_OCCUPIED: 'This seat is already taken. Please choose an empty seat.',
  INVALID_SEAT: 'This seat does not exist.',
  NOT_IN_LIBRARY: 'You are not in the library yet. Please wait a moment and try again.',
};
