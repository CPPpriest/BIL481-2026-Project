import { useCallback, useEffect, useRef, useState } from 'react';
import { useSocket } from '../SocketContext';
import { ChatBubble, RoomResult, RoomState } from './types';

/** How long a chat bubble stays above the avatar. */
export const BUBBLE_MS = 6000;

export interface ShownBubble extends ChatBubble {
  id: number;
}

/**
 * The library room for the library screen (Use Case 1, Observer Pattern).
 * Joins the room when the screen opens (`library:join`) and leaves it when the
 * screen closes (`library:leave`), keeps the latest `room:state`, and keeps
 * the newest chat bubble of each user for a few seconds (`chat:new`).
 * After a lost connection is restored, it joins again.
 */
export function useLibraryRoom() {
  const { socket } = useSocket();
  const [room, setRoom] = useState<RoomState | null>(null);
  const [bubbles, setBubbles] = useState<Record<number, ShownBubble>>({});
  const bubbleTimers = useRef(new Map<number, number>());

  useEffect(() => {
    if (!socket) return;
    const timers = bubbleTimers.current;
    let nextId = 1;

    const join = () => {
      socket.emit('library:join');
    };
    const onState = (state: RoomState) => setRoom(state);
    const onChat = (bubble: ChatBubble) => {
      const id = nextId++;
      setBubbles((current) => ({ ...current, [bubble.userId]: { ...bubble, id } }));
      window.clearTimeout(timers.get(bubble.userId));
      timers.set(
        bubble.userId,
        window.setTimeout(() => {
          setBubbles((current) => {
            if (current[bubble.userId]?.id !== id) return current;
            const next = { ...current };
            delete next[bubble.userId];
            return next;
          });
        }, BUBBLE_MS),
      );
    };

    socket.on('room:state', onState);
    socket.on('chat:new', onChat);
    socket.on('connect', join);
    if (socket.connected) join();

    return () => {
      socket.off('room:state', onState);
      socket.off('chat:new', onChat);
      socket.off('connect', join);
      socket.emit('library:leave');
      timers.forEach((timer) => window.clearTimeout(timer));
      timers.clear();
      setRoom(null);
      setBubbles({});
    };
  }, [socket]);

  /** Asks the server for a seat (`seat:take`); the server decides (AC-1.4). */
  const takeSeat = useCallback(
    (seatId: number) =>
      new Promise<RoomResult>((resolve) => {
        if (!socket) {
          resolve({ ok: false, error: 'NOT_IN_LIBRARY' });
          return;
        }
        socket.timeout(5000).emit('seat:take', { seatId }, (error: Error | null, result?: RoomResult) => {
          resolve(error || !result ? { ok: false, error: 'NOT_IN_LIBRARY' } : result);
        });
      }),
    [socket],
  );

  return { room, bubbles, takeSeat };
}
