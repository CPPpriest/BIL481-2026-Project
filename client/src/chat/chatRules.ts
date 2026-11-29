// Rules of the library chat (FR-5, Design Document 3.1 step 4, AC-1.5 to AC-1.7).
// The server checks the same rules again; these only help the user before sending.

/** Longest text message in characters (FR-5). */
export const MAX_MESSAGE_LENGTH = 140;

/** The emoji reactions of the library wireframe (Design Document 2.4). */
export const EMOJI_REACTIONS = ['🙂', '💪', '👍', '🎉', '☕'] as const;

/** How many messages the panel keeps; older ones are dropped. */
export const MAX_SHOWN_MESSAGES = 50;

/** A chat bubble as the server sends it with `chat:new`. */
export interface ChatBubble {
  userId: number;
  username: string;
  kind: 'text' | 'emoji';
  /** Shown as plain text, never as HTML (NFR-3, AC-1.10). */
  content: string;
  sentAt: string;
}

/**
 * Length of a message as the limit counts it: JavaScript string length, the same
 * value as the maxLength of the input field, so the counter and the field agree.
 */
export function messageLength(text: string): number {
  return text.length;
}

/** Why a text cannot be sent, or null when it can. */
export function textProblem(text: string): 'EMPTY' | 'TOO_LONG' | null {
  if (text.trim().length === 0) return 'EMPTY';
  if (messageLength(text) > MAX_MESSAGE_LENGTH) return 'TOO_LONG';
  return null;
}

/** The counter under the input field, as in the wireframe: "0 / 140 (max 140 characters)". */
export function counterText(text: string): string {
  return `${messageLength(text)} / ${MAX_MESSAGE_LENGTH} (max ${MAX_MESSAGE_LENGTH} characters)`;
}

/** Adds a received bubble and keeps only the newest MAX_SHOWN_MESSAGES. */
export function addMessage(list: readonly ChatBubble[], bubble: ChatBubble): ChatBubble[] {
  const next = [...list, bubble];
  return next.length > MAX_SHOWN_MESSAGES ? next.slice(next.length - MAX_SHOWN_MESSAGES) : next;
}

/** The message shown when the server rejects a chat request. */
export function chatErrorMessage(code: string | undefined): string {
  switch (code) {
    case 'NOT_IN_LIBRARY':
      return 'Join the library to chat.';
    case 'TOO_LONG':
    case 'MESSAGE_TOO_LONG':
      return `Messages can have at most ${MAX_MESSAGE_LENGTH} characters.`;
    case 'EMPTY':
    case 'EMPTY_MESSAGE':
      return 'Write a message first.';
    case 'INVALID_EMOJI':
      return 'This emoji cannot be sent.';
    default:
      return 'The message could not be sent.';
  }
}
