import { LibraryRoom } from '../../src/library/LibraryRoom';
import { RoomObserver } from '../../src/library/RoomObserver';
import { ChatBubble, RoomState, SEAT_COUNT } from '../../src/library/RoomState';
import { UserClient } from '../../src/library/UserClient';

/** Observer that records what the room pushed to it. */
class RecordingObserver implements RoomObserver {
  states: RoomState[] = [];
  bubbles: ChatBubble[] = [];
  constructor(public readonly userId: number) {}
  update(roomState: RoomState): void {
    this.states.push(roomState);
  }
  receiveChat(bubble: ChatBubble): void {
    this.bubbles.push(bubble);
  }
  last(): RoomState {
    return this.states[this.states.length - 1];
  }
}

const A = { userId: 1, username: 'atest_reader_a' };
const B = { userId: 2, username: 'atest_reader_b' };
const C = { userId: 3, username: 'atest_reader_c' };

function roomWithThreeUsers() {
  const room = new LibraryRoom();
  const a = new RecordingObserver(A.userId);
  const b = new RecordingObserver(B.userId);
  const c = new RecordingObserver(C.userId);
  room.joinRoom(A, a);
  room.joinRoom(B, b);
  room.joinRoom(C, c);
  return { room, a, b, c };
}

const seatOf = (state: RoomState, seatId: number) => state.seats.find((s) => s.seatId === seatId)!;

describe('LibraryRoom grid and presence (UC1, FR-3)', () => {
  test('the room has six tables with four seats each, all empty at the start (AC-1.1)', () => {
    const state = new LibraryRoom().getRoomState();
    expect(state.seats).toHaveLength(24);
    expect(SEAT_COUNT).toBe(24);
    expect(new Set(state.seats.map((s) => s.table))).toEqual(new Set([1, 2, 3, 4, 5, 6]));
    expect(state.seats.filter((s) => s.table === 2).map((s) => s.seatId)).toEqual([5, 6, 7, 8]);
    expect(state.seats.every((s) => s.occupant === null)).toBe(true);
  });

  test('joining attaches the observer and pushes the state to every user in the room', () => {
    const { a, b, c } = roomWithThreeUsers();
    // A saw three pushes (its own join, B, C), B two, C one.
    expect(a.states).toHaveLength(3);
    expect(b.states).toHaveLength(2);
    expect(c.states).toHaveLength(1);
    expect(a.last().users.map((u) => u.username)).toEqual(['atest_reader_a', 'atest_reader_b', 'atest_reader_c']);
    expect(a.last().users.every((u) => u.status === 'AVAILABLE' && u.seatId === null)).toBe(true);
  });

  test('every client receives the same room state after a change (AC-1.1)', () => {
    const { room, a, b, c } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    expect(b.last()).toEqual(a.last());
    expect(c.last()).toEqual(a.last());
  });
});

describe('LibraryRoom seats (UC1, FR-4)', () => {
  test('a user takes an empty seat; everyone sees the avatar there with status AVAILABLE (AC-1.2, AC-1.3)', () => {
    const { room, b } = roomWithThreeUsers();
    expect(room.takeSeat(A.userId, 1)).toEqual({ ok: true });
    expect(seatOf(b.last(), 1).occupant).toEqual({ ...A, seatId: 1, status: 'AVAILABLE' });
  });

  test('two users can sit at adjacent tables and see each other (FR-4)', () => {
    const { room, a, b } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1); // table 1
    room.takeSeat(B.userId, 5); // table 2
    for (const observer of [a, b]) {
      expect(seatOf(observer.last(), 1).occupant?.userId).toBe(A.userId);
      expect(seatOf(observer.last(), 5).occupant?.userId).toBe(B.userId);
      expect(seatOf(observer.last(), 5).table).toBe(2);
    }
  });

  test('an occupied seat cannot be taken and nothing is pushed (AC-1.4, QA TC-02)', () => {
    const { room, a, b, c } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    const pushesBefore = [a.states.length, b.states.length, c.states.length];
    expect(room.takeSeat(C.userId, 1)).toEqual({ ok: false, error: 'SEAT_OCCUPIED' });
    expect([a.states.length, b.states.length, c.states.length]).toEqual(pushesBefore);
    expect(seatOf(room.getRoomState(), 1).occupant?.userId).toBe(A.userId);
    expect(room.getRoomState().users.find((u) => u.userId === C.userId)?.seatId).toBeNull();
  });

  test('seat ids outside 1-24 are rejected', () => {
    const { room } = roomWithThreeUsers();
    for (const seatId of [0, 25, -1, 1.5, Number.NaN]) {
      expect(room.takeSeat(A.userId, seatId)).toEqual({ ok: false, error: 'INVALID_SEAT' });
    }
  });

  test('a user who is not in the library cannot take a seat', () => {
    expect(new LibraryRoom().takeSeat(99, 1)).toEqual({ ok: false, error: 'NOT_IN_LIBRARY' });
  });

  test('taking another seat moves the user and frees the old seat', () => {
    const { room } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    room.takeSeat(A.userId, 9);
    const state = room.getRoomState();
    expect(seatOf(state, 1).occupant).toBeNull();
    expect(seatOf(state, 9).occupant?.userId).toBe(A.userId);
  });

  test('taking the own seat again changes nothing', () => {
    const { room, a } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    const pushes = a.states.length;
    expect(room.takeSeat(A.userId, 1)).toEqual({ ok: true });
    expect(a.states).toHaveLength(pushes);
  });

  test('releaseSeat frees the seat and sets status to AVAILABLE after a finished session (AC-2.8)', () => {
    const { room, b } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    room.setStatus(A.userId, 'STUDYING');
    room.releaseSeat(A.userId);

    expect(seatOf(b.last(), 1).occupant).toBeNull();
    expect(b.last().users.find((u) => u.userId === A.userId)).toEqual({
      ...A,
      seatId: null,
      status: 'AVAILABLE',
    });
  });
});

describe('LibraryRoom status and leaving (UC1, FR-3)', () => {
  test('the timer status is shown to everyone: STUDYING, IDLE (PAUSED), AVAILABLE (AC-1.2)', () => {
    const { room, b, c } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    room.setStatus(A.userId, 'STUDYING');
    expect(seatOf(b.last(), 1).occupant?.status).toBe('STUDYING');
    room.setStatus(A.userId, 'IDLE (PAUSED)');
    expect(seatOf(c.last(), 1).occupant?.status).toBe('IDLE (PAUSED)');
    room.setStatus(A.userId, 'AVAILABLE');
    expect(seatOf(b.last(), 1).occupant?.status).toBe('AVAILABLE');
  });

  test('setting the same status again pushes nothing', () => {
    const { room, b } = roomWithThreeUsers();
    const pushes = b.states.length;
    room.setStatus(A.userId, 'AVAILABLE');
    expect(b.states).toHaveLength(pushes);
  });

  test('a user who leaves frees the seat and disappears for the others (AC-1.8)', () => {
    const { room, a, b, c } = roomWithThreeUsers();
    room.takeSeat(C.userId, 6);
    const cPushes = c.states.length;
    room.leaveRoom(C.userId);
    for (const observer of [a, b]) {
      expect(seatOf(observer.last(), 6).occupant).toBeNull();
      expect(observer.last().users.map((u) => u.userId)).toEqual([A.userId, B.userId]);
    }
    // C is detached and receives nothing more.
    room.takeSeat(A.userId, 2);
    expect(c.states).toHaveLength(cPushes);
    expect(room.isInRoom(C.userId)).toBe(false);
  });

  test('the freed seat can be taken by another user', () => {
    const { room } = roomWithThreeUsers();
    room.takeSeat(A.userId, 1);
    room.leaveRoom(A.userId);
    expect(room.takeSeat(B.userId, 1)).toEqual({ ok: true });
  });

  test('a second connection of the same user replaces the first observer', () => {
    const room = new LibraryRoom();
    const firstTab = new RecordingObserver(A.userId);
    const secondTab = new RecordingObserver(A.userId);
    room.joinRoom(A, firstTab);
    room.joinRoom(A, secondTab);
    expect(room.isAttached(firstTab)).toBe(false);
    expect(room.isAttached(secondTab)).toBe(true);
    expect(room.getRoomState().users).toHaveLength(1);
  });
});

describe('LibraryRoom chat broadcast (UC1, FR-5)', () => {
  test('a message reaches every user in the room with the sender, so it is shown above the right avatar', () => {
    const { room, a, b, c } = roomWithThreeUsers();
    expect(room.receiveMessage(A.userId, 'text', 'Hello from A')).toEqual({ ok: true });
    for (const observer of [a, b, c]) {
      expect(observer.bubbles).toHaveLength(1);
      expect(observer.bubbles[0]).toMatchObject({ userId: A.userId, username: 'atest_reader_a', kind: 'text', content: 'Hello from A' });
    }
  });

  test('a user who is not in the library cannot send chat', () => {
    const { room, a } = roomWithThreeUsers();
    expect(room.receiveMessage(99, 'text', 'hi')).toEqual({ ok: false, error: 'NOT_IN_LIBRARY' });
    expect(a.bubbles).toHaveLength(0);
  });
});

describe('UserClient (Concrete Observer)', () => {
  test('forwards the room state as room:state and chat as chat:new', () => {
    const emit = jest.fn();
    const client = new UserClient(1, { emit });
    const state = new LibraryRoom().getRoomState();
    client.update(state);
    const bubble: ChatBubble = { userId: 1, username: 'a', kind: 'emoji', content: '👍', sentAt: 'now' };
    client.receiveChat(bubble);
    expect(emit).toHaveBeenNthCalledWith(1, 'room:state', state);
    expect(emit).toHaveBeenNthCalledWith(2, 'chat:new', bubble);
  });
});
