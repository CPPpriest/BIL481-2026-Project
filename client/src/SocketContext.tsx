import { createContext, ReactNode, useContext, useEffect, useState } from 'react';
import { io, Socket } from 'socket.io-client';
import { useAuth } from './auth/AuthContext';

interface SocketValue {
  /** The Socket.io connection of the logged-in user, or null before login. */
  socket: Socket | null;
  /** True while the connection is open (false while it is being restored). */
  connected: boolean;
}

const SocketContext = createContext<SocketValue>({ socket: null, connected: false });

/**
 * One authenticated Socket.io connection for the whole client (NFR-3, AC-1.11).
 * It is opened after login with the login token and closed at logout. The
 * server rejects a connection without a valid token with the error UNAUTHORIZED;
 * the user is then logged out. Socket.io reconnects automatically after a drop.
 *
 * The library screen and the timer use it like this:
 *   const { socket } = useSocket();
 *   useEffect(() => {
 *     if (!socket) return;
 *     socket.emit('library:join');
 *     socket.on('room:state', setRoomState);
 *     return () => { socket.off('room:state', setRoomState); };
 *   }, [socket]);
 */
export function SocketProvider({ children }: { children: ReactNode }) {
  const { session, logout } = useAuth();
  const token = session?.token ?? null;
  const [value, setValue] = useState<SocketValue>({ socket: null, connected: false });

  useEffect(() => {
    if (!token) {
      setValue({ socket: null, connected: false });
      return;
    }
    // No address: the same address as the page; Vite forwards /socket.io to the server.
    const socket = io({ auth: { token } });
    setValue({ socket, connected: false });
    socket.on('connect', () => setValue({ socket, connected: true }));
    socket.on('disconnect', () => setValue({ socket, connected: false }));
    socket.on('connect_error', (error) => {
      if (error.message === 'UNAUTHORIZED') logout();
    });
    return () => {
      socket.removeAllListeners();
      socket.disconnect();
    };
  }, [token, logout]);

  return <SocketContext.Provider value={value}>{children}</SocketContext.Provider>;
}

export function useSocket(): SocketValue {
  return useContext(SocketContext);
}
