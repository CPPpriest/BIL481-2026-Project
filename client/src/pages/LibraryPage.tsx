import { useSocket } from '../SocketContext';
import { StudyTimerPanel } from '../components/StudyTimerPanel';

/**
 * Place for the library screen (Use Case 1 and 2): the grid of six tables with
 * four seats (tasks 7-8), the chat panel, and the study timer (task 12).
 * The authenticated Socket.io connection is ready: use useSocket() (see SocketContext.tsx).
 */
export function LibraryPage() {
  const { connected } = useSocket();

  return (
    <section className="library-placeholder">
      <h1>Library</h1>
      <p className="muted">The library grid, the chat panel, and the study timer are added here.</p>
      <p data-testid="socket-status">
        Real-time connection: <strong>{connected ? 'connected' : 'not connected'}</strong>
      </p>
      <StudyTimerPanel />
    </section>
  );
}
