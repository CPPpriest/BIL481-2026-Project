import { RoomObserver } from './RoomObserver';
import {
  AvatarStatus,
  ChatBubble,
  LibraryUser,
  RoomResult,
  RoomState,
  RoomUser,
  SEAT_COUNT,
  tableOfSeat,
} from './RoomState';

/**
 * Concrete Subject of the Observer Pattern (UC1, Design Document 3.1).
 *
 * Keeps the users and seats of the shared library and pushes the new room
 * state to every attached observer after each change (FR-3, FR-4), and chat
 * bubbles to everyone in the room (FR-5). The server is the only owner of
 * this state; clients send requests and render what they receive.
 */
export class LibraryRoom {
  /** Users in the library, by user id. */
  private readonly activeUsers = new Map<number, RoomUser>();
  /** One observer per user; a new connection of the same user replaces the old one. */
  private readonly observers = new Map<number, RoomObserver>();
  /** seatId -> userId of the seated user. */
  private readonly seats = new Map<number, number>();

  /** Design step 1: the user enters the library and the client is attached as an observer. */
  joinRoom(user: LibraryUser, observer: RoomObserver): void {
    if (!this.activeUsers.has(user.userId)) {
      this.activeUsers.set(user.userId, {
        userId: user.userId,
        username: user.username,
        seatId: null,
        status: 'AVAILABLE',
      });
    }
    this.attach(observer);
    this.notifyObservers();
  }

  /** Design step 5: the user leaves, the seat becomes empty and the observer is detached. */
  leaveRoom(userId: number): void {
    const user = this.activeUsers.get(userId);
    if (!user) {
      return;
    }
    if (user.seatId !== null) {
      this.seats.delete(user.seatId);
    }
    this.activeUsers.delete(userId);
    this.detach(userId);
    this.notifyObservers();
  }

  /**
   * Design step 3 (FR-4): takes an empty seat. An occupied seat is rejected and
   * nothing changes. A user who already sits elsewhere moves to the new seat.
   */
  takeSeat(userId: number, seatId: number): RoomResult {
    const user = this.activeUsers.get(userId);
    if (!user) {
      return { ok: false, error: 'NOT_IN_LIBRARY' };
    }
    if (!Number.isInteger(seatId) || seatId < 1 || seatId > SEAT_COUNT) {
      return { ok: false, error: 'INVALID_SEAT' };
    }
    const occupant = this.seats.get(seatId);
    if (occupant !== undefined && occupant !== userId) {
      return { ok: false, error: 'SEAT_OCCUPIED' };
    }
    if (occupant === userId) {
      return { ok: true };
    }
    if (user.seatId !== null) {
      this.seats.delete(user.seatId);
    }
    this.seats.set(seatId, userId);
    user.seatId = seatId;
    this.notifyObservers();
    return { ok: true };
  }

  /** Frees the user's seat after a finished session (Design 3.2, step 6). */
  releaseSeat(userId: number): void {
    const user = this.activeUsers.get(userId);
    if (!user || user.seatId === null) {
      return;
    }
    this.seats.delete(user.seatId);
    user.seatId = null;
    user.status = 'AVAILABLE';
    this.notifyObservers();
  }

  /**
   * Changes the avatar status (FR-3). Called by the study timer (UC2):
   * AVAILABLE when idle, STUDYING when running, IDLE (PAUSED) when paused.
   */
  setStatus(userId: number, status: AvatarStatus): void {
    const user = this.activeUsers.get(userId);
    if (!user || user.status === status) {
      return;
    }
    user.status = status;
    this.notifyObservers();
  }

  /**
   * Design step 4 (FR-5): sends an already validated chat message or emoji to
   * everyone in the room. Checking the 140-character limit is the job of the
   * chat handler, before it calls this method.
   */
  receiveMessage(userId: number, kind: ChatBubble['kind'], content: string): RoomResult {
    const user = this.activeUsers.get(userId);
    if (!user) {
      return { ok: false, error: 'NOT_IN_LIBRARY' };
    }
    const bubble: ChatBubble = {
      userId,
      username: user.username,
      kind,
      content,
      sentAt: new Date().toISOString(),
    };
    for (const observer of this.observers.values()) {
      observer.receiveChat(bubble);
    }
    return { ok: true };
  }

  isInRoom(userId: number): boolean {
    return this.activeUsers.has(userId);
  }

  /** The full state pushed as `room:state`: all 24 seats and all users in the room. */
  getRoomState(): RoomState {
    const seats = [];
    for (let seatId = 1; seatId <= SEAT_COUNT; seatId++) {
      const occupantId = this.seats.get(seatId);
      const occupant = occupantId === undefined ? null : this.activeUsers.get(occupantId) ?? null;
      seats.push({ seatId, table: tableOfSeat(seatId), occupant: occupant ? { ...occupant } : null });
    }
    const users = [...this.activeUsers.values()].map((u) => ({ ...u }));
    return { seats, users };
  }

  /** True if this observer is the one attached for its user (an older tab of the same user is not). */
  isAttached(observer: RoomObserver): boolean {
    return this.observers.get(observer.userId) === observer;
  }

  attach(observer: RoomObserver): void {
    this.observers.set(observer.userId, observer);
  }

  detach(userId: number): void {
    this.observers.delete(userId);
  }

  /** Design step 2: pushes the current room state to every observer. */
  notifyObservers(): void {
    const state = this.getRoomState();
    for (const observer of this.observers.values()) {
      observer.update(state);
    }
  }
}
