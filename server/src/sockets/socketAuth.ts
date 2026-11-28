import type { Socket } from 'socket.io';
import { TokenPayload, TokenService } from '../auth/TokenService';

/** What the server knows about the user of an authenticated socket. */
export interface SocketUser {
  user: TokenPayload;
}

/**
 * Socket.io middleware that accepts a connection only with a valid login token
 * (NFR-3: every WebSocket connection is authenticated; AC-1.11).
 * The client sends the token of /api/auth/login as `io(url, { auth: { token } })`.
 */
export function socketAuth(tokens: TokenService) {
  return (socket: Socket, next: (err?: Error) => void): void => {
    const token: unknown = socket.handshake.auth?.token;
    const user = typeof token === 'string' ? tokens.verify(token) : null;
    if (!user) {
      next(new Error('UNAUTHORIZED'));
      return;
    }
    (socket.data as SocketUser).user = user;
    next();
  };
}
