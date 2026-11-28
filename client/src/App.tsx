import { useAuth } from './auth/AuthContext';
import { TopBar } from './components/TopBar';
import { usePage } from './navigation';
import { LibraryPage } from './pages/LibraryPage';
import { LoginPage } from './pages/LoginPage';
import { StorePage } from './pages/StorePage';

/** Without a login only the login page is shown (AC-1.11); after login, the top bar and the chosen screen. */
export function App() {
  const { session } = useAuth();
  const [page, navigate] = usePage();

  if (!session) return <LoginPage />;

  return (
    <>
      <TopBar page={page} onNavigate={navigate} />
      <main>{page === 'store' ? <StorePage /> : <LibraryPage />}</main>
    </>
  );
}
