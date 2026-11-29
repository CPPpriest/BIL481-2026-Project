import type { Server, Socket } from 'socket.io';
import { LibraryRoom } from '../library/LibraryRoom';
import { RoomResult } from '../library/RoomState';
import { SocketUser } from './socketAuth';

/** FR-5: a chat message has at most 140 characters. */
export const MAX_MESSAGE_LENGTH = 140;
/** An emoji may be a sequence (flag, family, skin tone); this many characters is plenty. */
export const MAX_EMOJI_LENGTH = 16;

export type ChatError = 'EMPTY_MESSAGE' | 'MESSAGE_TOO_LONG' | 'INVALID_EMOJI';

/** Answer of a chat request: a room error (NOT_IN_LIBRARY) or a validation error of this file. */
export type ChatResult = RoomResult | { ok: false; error: ChatError };

type Ack = (result: ChatResult) => void;

/** Length in characters as a user sees them: an emoji counts as one, not as two UTF-16 units. */
function characterCount(text: string): number {
  return [...text].length;
}

/**
 * Checks a chat text (FR-5, AC-1.9). Returns the text to send (trimmed) or an error.
 * The text is only passed on as plain text; clients must never render it as HTML (NFR-3).
 */
export function validateMessage(input: unknown): { ok: true; text: string } | { ok: false; error: ChatError } {
  if (typeof input !== 'string' || input.trim().length === 0) {
    return { ok: false, error: 'EMPTY_MESSAGE' };
  }
  const text = input.trim();
  if (characterCount(text) > MAX_MESSAGE_LENGTH) {
    return { ok: false, error: 'MESSAGE_TOO_LONG' };
  }
  return { ok: true, text };
}

/** Checks an emoji: it must contain emoji only (no letters or digits), so `chat:emoji` cannot carry free text. */
export function validateEmoji(input: unknown): { ok: true; emoji: string } | { ok: false; error: ChatError } {
  if (typeof input !== 'string') {
    return { ok: false, error: 'INVALID_EMOJI' };
  }
  const emoji = input.trim();
  const onlyEmoji = /^(?:\p{Extended_Pictographic}|\p{Emoji_Modifier}|‍|️|\p{Regional_Indicator}|⃣)+$/u;
  if (emoji.length === 0 || characterCount(emoji) > MAX_EMOJI_LENGTH || !onlyEmoji.test(emoji)) {
    return { ok: false, error: 'INVALID_EMOJI' };
  }
  return { ok: true, emoji };
}

/**
 * Chat events of Design Document 2.3 (UC1, FR-5):
 *   client -> server: `chat:message` { text }, `chat:emoji` { emoji }
 *   server -> client: `chat:new` bubble, sent to everyone in the room (by LibraryRoom/UserClient)
 * A rejected request is answered only to the sender through the acknowledgement and
 * nobody else receives anything. The sockets must already be authenticated by socketAuth (NFR-3).
 */
export function registerChatHandlers(io: Server, room: LibraryRoom): void {
  io.on('connection', (socket: Socket) => {
    const { user } = socket.data as SocketUser;

    socket.on('chat:message', (payload: { text?: unknown } | undefined, ack?: Ack) => {
      const checked = validateMessage(payload?.text);
      if (!checked.ok) {
        reply(ack, checked);
        return;
      }
      reply(ack, room.receiveMessage(user.userId, 'text', checked.text));
    });

    socket.on('chat:emoji', (payload: { emoji?: unknown } | undefined, ack?: Ack) => {
      const checked = validateEmoji(payload?.emoji);
      if (!checked.ok) {
        reply(ack, checked);
        return;
      }
      reply(ack, room.receiveMessage(user.userId, 'emoji', checked.emoji));
    });
  });
}

function reply(ack: Ack | undefined, result: ChatResult): void {
  if (typeof ack === 'function') {
    ack(result);
  }
}
