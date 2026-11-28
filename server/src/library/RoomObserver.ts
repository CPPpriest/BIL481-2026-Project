import { ChatBubble, RoomState } from './RoomState';

/**
 * Observer of the Observer Pattern (UC1, Design Document 3.1).
 * The library room calls these methods on every attached observer
 * whenever something changes, so clients never have to poll.
 */
export interface RoomObserver {
  /** The user this observer belongs to. */
  readonly userId: number;
  /** Called after every change of the room (join, leave, seat, status). */
  update(roomState: RoomState): void;
  /** Called when a user in the room sends a chat message or an emoji (FR-5). */
  receiveChat(bubble: ChatBubble): void;
}
