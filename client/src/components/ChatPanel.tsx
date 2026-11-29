import { FormEvent, useEffect, useRef, useState } from 'react';
import { useSession } from '../auth/AuthContext';
import { useSocket } from '../SocketContext';
import {
  addMessage,
  ChatBubble,
  chatErrorMessage,
  counterText,
  EMOJI_REACTIONS,
  MAX_MESSAGE_LENGTH,
  textProblem,
} from '../chat/chatRules';
import './ChatPanel.css';

/** Answer of the server to `chat:message` and `chat:emoji`, if it sends one. */
type ChatAck = { ok: true } | { ok: false; error?: string };

/**
 * Chat panel of the library (Use Case 1, FR-5; Design Document 2.4 and 3.1 step 4).
 *
 *   client -> server: `chat:message` { text }   (at most 140 characters)
 *                     `chat:emoji`   { emoji }
 *   server -> client: `chat:new`     { userId, username, kind, content, sentAt }
 *
 * Text and emoji only: there are no voice or video controls (AC-1.7).
 * Every message, also the user's own, is shown when it comes back from the
 * server as `chat:new`, so all users see the same list.
 * Content is rendered as a React text node, never as HTML (NFR-3, AC-1.10).
 */
export function ChatPanel() {
  const { socket, connected } = useSocket();
  const { user } = useSession();
  const [messages, setMessages] = useState<ChatBubble[]>([]);
  const [text, setText] = useState('');
  const [error, setError] = useState<string | null>(null);
  const listRef = useRef<HTMLOListElement>(null);

  useEffect(() => {
    if (!socket) return;
    const onNew = (bubble: ChatBubble) => setMessages((list) => addMessage(list, bubble));
    socket.on('chat:new', onNew);
    return () => {
      socket.off('chat:new', onNew);
    };
  }, [socket]);

  // Keep the newest message in view.
  useEffect(() => {
    const list = listRef.current;
    if (list) list.scrollTop = list.scrollHeight;
  }, [messages]);

  const onAck = (ack: ChatAck | undefined) => {
    if (ack && ack.ok === false) setError(chatErrorMessage(ack.error));
  };

  const sendText = (event: FormEvent) => {
    event.preventDefault();
    const problem = textProblem(text);
    if (problem) {
      setError(chatErrorMessage(problem));
      return;
    }
    if (!socket || !connected) return;
    setError(null);
    socket.emit('chat:message', { text }, onAck);
    setText('');
  };

  const sendEmoji = (emoji: string) => {
    if (!socket || !connected) return;
    setError(null);
    socket.emit('chat:emoji', { emoji }, onAck);
  };

  const problem = textProblem(text);

  return (
    <section className="chat-panel" aria-label="Chat">
      <h2>Chat (text and emoji only)</h2>

      <ol className="chat-list" ref={listRef} aria-live="polite" data-testid="chat-list">
        {messages.length === 0 && <li className="chat-empty muted">No messages yet.</li>}
        {messages.map((m, index) => {
          const own = m.userId === user.userId;
          return (
            <li
              key={`${m.sentAt}-${m.userId}-${index}`}
              className={`chat-message${own ? ' own' : ''}${m.kind === 'emoji' ? ' emoji' : ''}`}
              title={new Date(m.sentAt).toLocaleTimeString()}
            >
              <strong>{own ? 'You' : m.username}:</strong> <span className="chat-content">{m.content}</span>
            </li>
          );
        })}
      </ol>

      <form className="chat-form" onSubmit={sendText}>
        <input
          value={text}
          onChange={(e) => {
            setText(e.target.value);
            setError(null);
          }}
          maxLength={MAX_MESSAGE_LENGTH}
          placeholder="Type a message..."
          aria-label="Message"
          disabled={!connected}
        />
        <button type="submit" disabled={!connected || problem !== null}>
          Send
        </button>
      </form>
      <div className="chat-counter muted" data-testid="chat-counter">
        {counterText(text)}
      </div>

      <div className="chat-emojis" role="group" aria-label="Emoji reactions">
        {EMOJI_REACTIONS.map((emoji) => (
          <button key={emoji} type="button" onClick={() => sendEmoji(emoji)} disabled={!connected} aria-label={`Send ${emoji}`}>
            {emoji}
          </button>
        ))}
      </div>

      {error && (
        <p className="chat-error" role="alert">
          {error}
        </p>
      )}
      {!connected && <p className="muted chat-note">Connecting to the library…</p>}
      <p className="muted chat-note">No voice or video controls.</p>
    </section>
  );
}
