import { RoomObserver } from './RoomObserver';
import { ChatBubble, RoomState } from './RoomState';

/** The part of a Socket.io socket that a UserClient needs. */
export interface EmittingSocket {
  emit(event: string, payload: unknown): unknown;
}

/**
 * Concrete Observer (UC1): one connected browser of a user.
 * It forwards every notification of the room to its socket, using the
 * server-to-client event names of Design Document 2.3.
 */
export class UserClient implements RoomObserver {
  constructor(
    public readonly userId: number,
    private readonly socket: EmittingSocket,
  ) {}

  update(roomState: RoomState): void {
    this.socket.emit('room:state', roomState);
  }

  receiveChat(bubble: ChatBubble): void {
    this.socket.emit('chat:new', bubble);
  }
}
