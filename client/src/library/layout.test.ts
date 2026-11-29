import { describe, expect, test } from 'vitest';
import { initialOf, seatsByTable, SEAT_ERROR_MESSAGES } from './layout';
import type { RoomState, SeatState } from './types';

function emptyRoom(): RoomState {
  const seats: SeatState[] = [];
  for (let seatId = 24; seatId >= 1; seatId--) {
    seats.push({ seatId, table: Math.ceil(seatId / 4), occupant: null });
  }
  return { seats, users: [] };
}

describe('Library grid layout (FR-3, AC-1.1)', () => {
  test('groups the 24 seats into 6 tables of 4 seats, in seat order', () => {
    const tables = seatsByTable(emptyRoom());

    expect(tables).toHaveLength(6);
    expect(tables.map((seats) => seats.length)).toEqual([4, 4, 4, 4, 4, 4]);
    expect(tables[0].map((seat) => seat.seatId)).toEqual([1, 2, 3, 4]);
    expect(tables[1].map((seat) => seat.seatId)).toEqual([5, 6, 7, 8]);
    expect(tables[5].map((seat) => seat.seatId)).toEqual([21, 22, 23, 24]);
  });

  test('keeps the occupant of a seat', () => {
    const room = emptyRoom();
    const seven = room.seats.find((seat) => seat.seatId === 7)!;
    seven.occupant = { userId: 3, username: 'atest_reader_c', seatId: 7, status: 'STUDYING' };

    expect(seatsByTable(room)[1][2].occupant).toEqual({ userId: 3, username: 'atest_reader_c', seatId: 7, status: 'STUDYING' });
  });

  test('the avatar shows the first letter of the username', () => {
    expect(initialOf('atest_reader_a')).toBe('A');
    expect(initialOf('çınar')).toBe('Ç');
    expect(initialOf('  ')).toBe('?');
  });

  test('an occupied seat gives a clear message (AC-1.4)', () => {
    expect(SEAT_ERROR_MESSAGES.SEAT_OCCUPIED).toMatch(/already taken/);
  });
});
