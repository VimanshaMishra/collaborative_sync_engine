import { ArrowRight, Loader2, Lock, Mail } from 'lucide-react';
import { useState } from 'react';
import type { FormEvent } from 'react';
import { Link, Navigate, useLocation, useNavigate } from 'react-router-dom';
import { ApiError } from '../../lib/api';
import { useAuth } from '../../lib/auth';
import { errorMessage } from '../../lib/format';
import { AuthLayout } from './AuthLayout';

const DEMO_ACCOUNTS = [
  { label: 'Alice', email: 'alice@example.com', note: 'owns the launch doc' },
  { label: 'Bob', email: 'bob@example.com', note: 'editor on the launch doc' },
  { label: 'Carol', email: 'carol@example.com', note: 'viewer + own notes' },
];

export function LoginPage() {
  const { user, login } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const redirectTo = (location.state as { from?: string } | null)?.from ?? '/';

  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [pending, setPending] = useState(false);

  if (user) {
    return <Navigate to={redirectTo} replace />;
  }

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setError(null);
    setPending(true);
    try {
      await login({ identifier, password });
      navigate(redirectTo, { replace: true });
    } catch (failure) {
      setError(
        failure instanceof ApiError && failure.status === 401
          ? 'Invalid credentials. Check your email/username and password.'
          : errorMessage(failure),
      );
    } finally {
      setPending(false);
    }
  };

  const demoLogin = async (email: string) => {
    setError(null);
    setPending(true);
    setIdentifier(email);
    setPassword('password123');
    try {
      await login({ identifier: email, password: 'password123' });
      navigate(redirectTo, { replace: true });
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setPending(false);
    }
  };

  return (
    <AuthLayout>
      <div className="mb-7">
        <h2 className="text-2xl font-bold tracking-tight text-ink-900 dark:text-ink-50">
          Welcome back
        </h2>
        <p className="mt-1.5 text-sm text-ink-500 dark:text-ink-400">
          Sign in to open your workspace.
        </p>
      </div>

      <form onSubmit={submit} className="space-y-4">
        <div>
          <label className="label" htmlFor="identifier">
            Email or username
          </label>
          <div className="relative">
            <Mail className="pointer-events-none absolute left-3.5 top-3 h-4 w-4 text-ink-400" />
            <input
              id="identifier"
              className="input pl-10"
              value={identifier}
              onChange={(event) => setIdentifier(event.target.value)}
              autoComplete="username"
              placeholder="you@example.com"
              required
            />
          </div>
        </div>
        <div>
          <label className="label" htmlFor="password">
            Password
          </label>
          <div className="relative">
            <Lock className="pointer-events-none absolute left-3.5 top-3 h-4 w-4 text-ink-400" />
            <input
              id="password"
              type="password"
              className="input pl-10"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
              autoComplete="current-password"
              placeholder="••••••••"
              required
            />
          </div>
        </div>

        {error && (
          <p className="rounded-xl border border-rose-200 bg-rose-50 px-3.5 py-2.5 text-sm text-rose-700 dark:border-rose-500/30 dark:bg-rose-500/10 dark:text-rose-300">
            {error}
          </p>
        )}

        <button type="submit" className="btn-primary w-full" disabled={pending}>
          {pending ? <Loader2 className="h-4 w-4 animate-spin" /> : <ArrowRight className="h-4 w-4" />}
          {pending ? 'Signing in…' : 'Sign in'}
        </button>
      </form>

      <div className="my-6 flex items-center gap-3">
        <span className="h-px flex-1 bg-ink-200 dark:bg-ink-800" />
        <span className="text-[11px] font-semibold uppercase tracking-wide text-ink-400">
          Demo accounts
        </span>
        <span className="h-px flex-1 bg-ink-200 dark:bg-ink-800" />
      </div>

      <div className="grid gap-2">
        {DEMO_ACCOUNTS.map((account) => (
          <button
            key={account.email}
            type="button"
            onClick={() => void demoLogin(account.email)}
            disabled={pending}
            className="flex items-center justify-between rounded-xl border border-ink-200 px-3.5 py-2.5 text-left transition hover:border-indigo-300 hover:bg-indigo-50/50 disabled:opacity-50 dark:border-ink-800 dark:hover:border-indigo-500/40 dark:hover:bg-indigo-500/5"
          >
            <span>
              <span className="block text-sm font-medium text-ink-800 dark:text-ink-200">
                {account.label}
              </span>
              <span className="block text-xs text-ink-400">{account.note}</span>
            </span>
            <span className="text-xs font-medium text-indigo-600 dark:text-indigo-400">
              {account.email}
            </span>
          </button>
        ))}
      </div>

      <p className="mt-7 text-center text-sm text-ink-500 dark:text-ink-400">
        New here?{' '}
        <Link
          to="/register"
          className="font-semibold text-indigo-600 hover:text-indigo-500 dark:text-indigo-400"
        >
          Create an account
        </Link>
      </p>
    </AuthLayout>
  );
}
