import { ArrowRight, CheckCircle2, Loader2, MailWarning } from 'lucide-react';
import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Logo } from '../components/Logo';
import { ThemeToggle } from '../components/ThemeToggle';
import { useToast } from '../components/Toast';
import { api } from '../lib/api';
import { errorMessage, roleLabel } from '../lib/format';
import type { InvitePreview } from '../lib/types';

export function InvitePage() {
  const { token } = useParams<{ token: string }>();
  const navigate = useNavigate();
  const toast = useToast();

  const [preview, setPreview] = useState<InvitePreview | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [accepting, setAccepting] = useState(false);

  useEffect(() => {
    if (!token) {
      setError('This invite link is incomplete.');
      setLoading(false);
      return;
    }
    let cancelled = false;
    api.sharing
      .previewInvite(token)
      .then((value) => {
        if (!cancelled) setPreview(value);
      })
      .catch((failure) => {
        if (!cancelled) setError(errorMessage(failure));
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [token]);

  const accept = async () => {
    if (!token) return;
    setAccepting(true);
    try {
      const accepted = await api.sharing.acceptInvite(token);
      toast.success(`You now have ${roleLabel(accepted.role).toLowerCase()} access`);
      navigate(`/documents/${accepted.documentId}`, { replace: true });
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setAccepting(false);
    }
  };

  return (
    <div className="flex min-h-screen flex-col">
      <header className="flex items-center justify-between px-6 py-5">
        <Logo />
        <ThemeToggle compact />
      </header>
      <main className="flex flex-1 items-center justify-center px-4 pb-16">
        <div className="card w-full max-w-md p-8 text-center">
          {loading ? (
            <div className="flex flex-col items-center gap-3 py-10 text-ink-400">
              <Loader2 className="h-6 w-6 animate-spin" />
              <p className="text-sm">Checking your invitation…</p>
            </div>
          ) : error ? (
            <>
              <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-rose-50 text-rose-500 dark:bg-rose-500/10 dark:text-rose-400">
                <MailWarning className="h-6 w-6" />
              </span>
              <h1 className="mt-5 text-xl font-bold">Invitation unavailable</h1>
              <p className="mt-2 text-sm text-ink-500 dark:text-ink-400">{error}</p>
              <Link to="/" className="btn-secondary mt-6">
                Back to workspace
              </Link>
            </>
          ) : preview ? (
            <>
              <span className="mx-auto flex h-14 w-14 items-center justify-center rounded-2xl bg-indigo-50 text-indigo-500 dark:bg-indigo-500/10 dark:text-indigo-400">
                <CheckCircle2 className="h-6 w-6" />
              </span>
              <h1 className="mt-5 text-xl font-bold">You're invited</h1>
              <p className="mt-2 text-sm text-ink-500 dark:text-ink-400">
                Join <span className="font-semibold text-ink-800 dark:text-ink-200">“{preview.title}”</span>{' '}
                as {roleLabel(preview.role).toLowerCase()}.
              </p>
              <p className="mt-1 text-xs text-ink-400">
                Invitation expires {new Date(preview.expiresAt).toLocaleString()}
              </p>
              <button
                type="button"
                className="btn-primary mt-6 w-full"
                onClick={() => void accept()}
                disabled={accepting}
              >
                {accepting ? <Loader2 className="h-4 w-4 animate-spin" /> : <ArrowRight className="h-4 w-4" />}
                {preview.alreadyCollaborator ? 'Open document' : 'Accept invitation'}
              </button>
            </>
          ) : null}
        </div>
      </main>
    </div>
  );
}
