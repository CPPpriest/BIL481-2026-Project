import { describe, expect, it } from 'vitest';
import {
  addMessage,
  ChatBubble,
  chatErrorMessage,
  counterText,
  EMOJI_REACTIONS,
  MAX_MESSAGE_LENGTH,
  MAX_SHOWN_MESSAGES,
  textProblem,
} from './chatRules';

// The 140- and 141-character messages of Appendix B.4 of the acceptance tests (AT-1 steps 10 and 11).
const MSG_140 = '1234567890'.repeat(14);
const MSG_141 = MSG_140 + '1';

const bubble = (n: number): ChatBubble => ({
  userId: 1,
  username: 'a',
  kind: 'text',
  content: `m${n}`,
  sentAt: new Date(2026, 10, 29, 12, 0, n).toISOString(),
});

describe('chat rules (FR-5)', () => {
  it('accepts a message of exactly 140 characters (AC-1.5)', () => {
    expect(MSG_140).toHaveLength(140);
    expect(textProblem(MSG_140)).toBeNull();
  });

  it('rejects a message of 141 characters (AC-1.6)', () => {
    expect(textProblem(MSG_141)).toBe('TOO_LONG');
  });

  it('rejects an empty or blank message', () => {
    expect(textProblem('')).toBe('EMPTY');
    expect(textProblem('   ')).toBe('EMPTY');
  });

  it('accepts script text as an ordinary message; it is shown as text (AC-1.10)', () => {
    expect(textProblem("<script>alert('xss')</script>")).toBeNull();
  });

  it('shows the counter of the wireframe', () => {
    expect(counterText('')).toBe('0 / 140 (max 140 characters)');
    expect(counterText('hello')).toBe('5 / 140 (max 140 characters)');
    expect(MAX_MESSAGE_LENGTH).toBe(140);
  });

  it('offers the five emoji reactions of the wireframe', () => {
    expect(EMOJI_REACTIONS).toEqual(['🙂', '💪', '👍', '🎉', '☕']);
  });

  it('keeps only the newest messages', () => {
    let list: ChatBubble[] = [];
    for (let n = 1; n <= MAX_SHOWN_MESSAGES + 5; n++) list = addMessage(list, bubble(n));
    expect(list).toHaveLength(MAX_SHOWN_MESSAGES);
    expect(list[0].content).toBe('m6');
    expect(list[list.length - 1].content).toBe(`m${MAX_SHOWN_MESSAGES + 5}`);
  });

  it('explains a rejection of the server', () => {
    expect(chatErrorMessage('NOT_IN_LIBRARY')).toBe('Join the library to chat.');
    expect(chatErrorMessage('TOO_LONG')).toContain('140');
    expect(chatErrorMessage('SOMETHING_ELSE')).toBe('The message could not be sent.');
  });
});
