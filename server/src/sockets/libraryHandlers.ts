import type { Server, Socket } from 'socket.io';
import { LibraryRoom } from '../library/LibraryRoom';
import { RoomResult } from '../library/RoomState';
import { UserClient } from '../library/UserClient';
import { SocketUser } from './socketAuth';

/** Optional acknowledgement callback of a client request. */
type Ack = (result: RoomResult) => void;

/**
 * Library events of Design Document 2.3 (UC1, FR-3, FR-4):
 *   client -> server: `library:join`, `library:leave`, `seat:take` { seatId }
 *   server -> client: `room:state` (through UserClient, the observer)
 * A rejected `seat:take` changes nothing and is answered only to the sender,
 * through the acknowledgement: { ok: false, error: 'SEAT_OCCUPIED' } (AC-1.4).
 * The sockets must already be authenticated by socketAuth (NFR-3).
 */
export function registerLibraryHandlers(io: Server, room: LibraryRoom): void {
  io.on('connection', (socket: Socket) => {
    const { user } = socket.data as SocketUser;
    const client = new UserClient(user.userId, socket);

    socket.on('library:join', (ack?: Ack) => {
      room.joinRoom({ userId: user.userId, username: user.username }, client);
      reply(ack, { ok: true });
    });

    socket.on('seat:take', (payload: { seatId?: unknown } | undefined, ack?: Ack) => {
      if (!room.isAttached(client)) {
        reply(ack, { ok: false, error: 'NOT_IN_LIBRARY' });
        return;
      }
      reply(ack, room.takeSeat(user.userId, Number(payload?.seatId)));
    });

    socket.on('library:leave', (ack?: Ack) => {
      if (room.isAttached(client)) {
        room.leaveRoom(user.userId);
      }
      reply(ack, { ok: true });
    });

    // Closing the tab counts as leaving, so the seat becomes empty for the others (AC-1.8).
    // Reconnection that keeps the seat is FR-15 (Sprint 2).
    socket.on('disconnect', () => {
      if (room.isAttached(client)) {
        room.leaveRoom(user.userId);
      }
    });
  });
}

function reply(ack: Ack | undefined, result: RoomResult): void {
  if (typeof ack === 'function') {
    ack(result);
  }
}
