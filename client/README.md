# StudyLoft client

React + TypeScript single-page application (Design Document 2.1), built with Vite.

## Run it

1. Start the server first (in `server/`, port 3000 by default).
2. In this folder:

   ```bash
   npm install
   npm run dev
   ```

3. Open <http://localhost:5173>.

Vite forwards `/api` and `/socket.io` to the server (see `vite.config.ts`). If the server runs on another address, create `client/.env` with `VITE_SERVER_URL=http://localhost:4000`.

Other commands: `npm test` (unit tests with Vitest) and `npm run build` (type check and production build into `dist/`).

## What is here

| File | Purpose | Requirement |
| :--- | :--- | :--- |
| `src/pages/LoginPage.tsx` | Log in with username or e-mail; register | FR-1 |
| `src/auth/AuthContext.tsx` | Login state, token (24 h) in `localStorage`, `updateUser()` for new balances | FR-1, NFR-3 |
| `src/SocketContext.tsx` | One Socket.io connection with the login token, opened after login | NFR-3 |
| `src/components/TopBar.tsx` | Navigation, points, tier, log out | FR-9 |
| `src/pages/StorePage.tsx` | Virtual store: filter, item card states, buying | FR-9, FR-10 |
| `src/store/cardState.ts` | Card state rules (owned, tier, points) and messages | FR-9, FR-10 |
| `src/pages/LibraryPage.tsx` | Place for the library grid, chat, and timer | FR-3 to FR-7 |

## Adding a screen that uses the real-time connection

```tsx
import { useEffect, useState } from 'react';
import { useAuth } from '../auth/AuthContext';
import { useSocket } from '../SocketContext';

const { socket, connected } = useSocket();
const { updateUser } = useAuth();

useEffect(() => {
  if (!socket) return;
  const onState = (state: RoomState) => setRoom(state);
  socket.on('room:state', onState);
  socket.emit('library:join');
  return () => {
    socket.off('room:state', onState);
    socket.emit('library:leave');
  };
}, [socket]);

// After session:result, show the new balance in the top bar:
// updateUser({ points: result.newBalance, tier: result.newTier, lifetimePoints: ... });
```

`connected` is `false` while the connection is being restored, which can be used for the reconnecting banner (FR-15).
