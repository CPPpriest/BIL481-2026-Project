import { FormEvent, useState } from 'react';
import { ApiError, FieldError } from '../api';
import { useAuth } from '../auth/AuthContext';

type Mode = 'login' | 'register';

const ERROR_MESSAGES: Record<string, string> = {
  INVALID_CREDENTIALS: 'Wrong username, e-mail, or password.',
  INVALID_INPUT: 'Please correct the marked fields.',
  USERNAME_TAKEN: 'This username is already taken.',
  EMAIL_TAKEN: 'An account with this e-mail already exists.',
  NETWORK_ERROR: 'The server cannot be reached.',
};

/** Login and registration (FR-1). It is shown whenever nobody is logged in (AC-1.11). */
export function LoginPage() {
  const { login, register } = useAuth();
  const [mode, setMode] = useState<Mode>('login');
  const [usernameOrEmail, setUsernameOrEmail] = useState('');
  const [username, setUsername] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [info, setInfo] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<FieldError[]>([]);
  const [busy, setBusy] = useState(false);

  const switchMode = (next: Mode) => {
    setMode(next);
    setError(null);
    setInfo(null);
    setFieldErrors([]);
  };

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    setInfo(null);
    setFieldErrors([]);
    try {
      if (mode === 'login') {
        await login(usernameOrEmail, password);
      } else {
        await register({ username, email, password });
        setMode('login');
        setUsernameOrEmail(username);
        setPassword('');
        setInfo('Account created. Please log in.');
      }
    } catch (caught) {
      const code = caught instanceof ApiError ? caught.code : 'SERVER_ERROR';
      if (caught instanceof ApiError && caught.fieldErrors.length > 0) setFieldErrors(caught.fieldErrors);
      setError(ERROR_MESSAGES[code] ?? 'Something went wrong on the server.');
    } finally {
      setBusy(false);
    }
  };

  const errorOf = (field: FieldError['field']) => fieldErrors.find((fieldError) => fieldError.field === field)?.message;

  return (
    <div className="login-page">
      <form className="login-card" onSubmit={submit} noValidate>
        <h1 className="brand brand-large">StudyLoft</h1>
        <div className="tabs" role="tablist">
          <button type="button" role="tab" aria-selected={mode === 'login'} className={mode === 'login' ? 'tab active' : 'tab'} onClick={() => switchMode('login')}>
            Log in
          </button>
          <button type="button" role="tab" aria-selected={mode === 'register'} className={mode === 'register' ? 'tab active' : 'tab'} onClick={() => switchMode('register')}>
            Register
          </button>
        </div>

        {mode === 'login' ? (
          <label>
            Username or e-mail
            <input value={usernameOrEmail} onChange={(e) => setUsernameOrEmail(e.target.value)} autoComplete="username" required />
          </label>
        ) : (
          <>
            <label>
              Username
              <input value={username} onChange={(e) => setUsername(e.target.value)} autoComplete="username" required />
              <small className={errorOf('username') ? 'field-error' : 'hint'}>
                {errorOf('username') ?? '3 to 30 characters: letters, digits, or _'}
              </small>
            </label>
            <label>
              E-mail
              <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} autoComplete="email" required />
              {errorOf('email') && <small className="field-error">{errorOf('email')}</small>}
            </label>
          </>
        )}
        <label>
          Password
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            autoComplete={mode === 'login' ? 'current-password' : 'new-password'}
            required
          />
          {mode === 'register' && (
            <small className={errorOf('password') ? 'field-error' : 'hint'}>{errorOf('password') ?? 'At least 8 characters'}</small>
          )}
        </label>

        {info && (
          <p className="form-info" role="status">
            {info}
          </p>
        )}
        {error && (
          <p className="form-error" role="alert">
            {error}
          </p>
        )}
        <button type="submit" className="primary" disabled={busy}>
          {busy ? 'Please wait…' : mode === 'login' ? 'Log in' : 'Create account'}
        </button>
      </form>
    </div>
  );
}
