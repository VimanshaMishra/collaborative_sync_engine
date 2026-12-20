import {
  ArrowLeft,
  Check,
  ChevronDown,
  History,
  Loader2,
  MoreHorizontal,
  Pencil,
  ShieldCheck,
  Share2,
  Trash2,
  WifiOff,
} from 'lucide-react';
import type Quill from 'quill';
import { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { Logo } from '../components/Logo';
import { Modal } from '../components/Modal';
import { ThemeToggle } from '../components/ThemeToggle';
import { useToast } from '../components/Toast';
import { CursorOverlay } from '../components/editor/CursorOverlay';
import { PresenceBar } from '../components/editor/PresenceBar';
import { QuillEditor } from '../components/editor/QuillEditor';
import { RecoveryDialog } from '../components/editor/RecoveryDialog';
import { ShareDialog } from '../components/editor/ShareDialog';
import { VersionPanel } from '../components/editor/VersionPanel';
import { api, getAccessToken } from '../lib/api';
import { CollaborativeSession, type ConnectionStatus } from '../lib/collab';
import { errorMessage, relativeTime, roleBadgeClass, roleLabel } from '../lib/format';
import type { CursorState, DocumentResponse, PresenceUser } from '../lib/types';

export function EditorPage() {
  const { documentId } = useParams<{ documentId: string }>();
  const navigate = useNavigate();
  const toast = useToast();

  const [doc, setDoc] = useState<DocumentResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [retryKey, setRetryKey] = useState(0);

  const [quill, setQuill] = useState<Quill | null>(null);
  const quillRef = useRef<Quill | null>(null);
  const sessionRef = useRef<CollaborativeSession | null>(null);
  const [clientId] = useState(() => crypto.randomUUID());

  const [status, setStatus] = useState<ConnectionStatus>('connecting');
  const [presence, setPresence] = useState<PresenceUser[]>([]);
  const [sessionId, setSessionId] = useState<string | null>(null);
  const [cursors, setCursors] = useState<Record<string, CursorState>>({});
  const [version, setVersion] = useState(1);

  const [title, setTitle] = useState('');
  const [titleSaving, setTitleSaving] = useState(false);

  const [shareOpen, setShareOpen] = useState(false);
  const [versionsOpen, setVersionsOpen] = useState(false);
  const [recoveryOpen, setRecoveryOpen] = useState(false);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [deleting, setDeleting] = useState(false);
  const [menuOpen, setMenuOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement | null>(null);

  const canEdit = doc?.role === 'OWNER' || doc?.role === 'EDITOR';
  const canManage = doc?.role === 'OWNER';
  const readOnly = doc?.role === 'VIEWER';

  /* ------------------------------- load doc ------------------------------- */

  useEffect(() => {
    if (!documentId) {
      return;
    }
    let cancelled = false;
    setLoading(true);
    setLoadError(null);
    api.documents
      .get(documentId)
      .then((loaded) => {
        if (cancelled) return;
        setDoc(loaded);
        setTitle(loaded.title);
        setVersion(loaded.version);
      })
      .catch((failure) => {
        if (!cancelled) setLoadError(errorMessage(failure));
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [documentId, retryKey]);

  /* ----------------------------- realtime session -------------------------- */

  useEffect(() => {
    if (!doc || !quill || !documentId) {
      return;
    }
    const token = getAccessToken();
    if (!token) {
      navigate('/login', { replace: true });
      return;
    }

    const session = new CollaborativeSession({
      documentId,
      token,
      reconnectToken: async () => {
        await api.auth.me();
        return getAccessToken();
      },
      clientId,
      getQuill: () => quillRef.current,
      callbacks: {
        onStatus: setStatus,
        onInit: (init) => {
          setSessionId(init.sessionId);
          setPresence(init.users ?? []);
          setVersion(init.version);
        },
        onPresence: setPresence,
        onCursor: (cursor) => {
          setCursors((current) => ({
            ...current,
            [cursor.sessionId]: {
              userId: cursor.userId,
              displayName: cursor.displayName,
              avatarColor: cursor.avatarColor,
              sessionId: cursor.sessionId,
              index: cursor.index,
              length: cursor.length,
              updatedAt: Date.now(),
            },
          }));
        },
        onError: (error) => {
          if (error.code === 'RESYNC' || error.code === 'RESYNC_REQUIRED') {
            toast.show(error.message, 'info');
          } else {
            toast.error(error.message);
          }
        },
        onDocumentDeleted: () => {
          toast.error('This document was deleted');
          navigate('/', { replace: true });
        },
        onVersion: setVersion,
      },
    });
    sessionRef.current = session;
    session.connect();

    return () => {
      session.disconnect();
      if (sessionRef.current === session) {
        sessionRef.current = null;
      }
    };
    // `doc.id` is the identity that matters; metadata changes must not reconnect.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [doc?.id, quill, documentId, clientId, navigate, toast]);

  /* ---------------------------- stale cursor cleanup ----------------------- */

  useEffect(() => {
    const timer = setInterval(() => {
      const cutoff = Date.now() - 20_000;
      setCursors((current) => {
        const next: Record<string, CursorState> = {};
        let changed = false;
        for (const [key, cursor] of Object.entries(current)) {
          if (cursor.updatedAt >= cutoff) {
            next[key] = cursor;
          } else {
            changed = true;
          }
        }
        return changed ? next : current;
      });
    }, 5_000);
    return () => clearInterval(timer);
  }, []);

  /* -------------------------------- title save ----------------------------- */

  useEffect(() => {
    if (!doc) {
      return;
    }
    const trimmed = title.trim();
    if (!trimmed || trimmed === doc.title) {
      return;
    }
    const timer = setTimeout(async () => {
      setTitleSaving(true);
      try {
        const updated = await api.documents.update(doc.id, { title: trimmed });
        setDoc((current) =>
          current ? { ...current, title: updated.title, updatedAt: updated.updatedAt } : current,
        );
      } catch (failure) {
        toast.error(errorMessage(failure));
        setTitle(doc.title);
      } finally {
        setTitleSaving(false);
      }
    }, 700);
    return () => clearTimeout(timer);
  }, [title, doc, toast]);

  /* ------------------------------ click outside ---------------------------- */

  useEffect(() => {
    const onClick = (event: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', onClick);
    return () => document.removeEventListener('mousedown', onClick);
  }, []);

  const handleQuillReady = useCallback((instance: Quill | null) => {
    quillRef.current = instance;
    setQuill(instance);
  }, []);

  const handleDelete = async () => {
    if (!doc) return;
    setDeleting(true);
    try {
      await api.documents.delete(doc.id);
      toast.success('Document deleted');
      navigate('/', { replace: true });
    } catch (failure) {
      toast.error(errorMessage(failure));
      setDeleting(false);
    }
  };

  const cursorList = Object.values(cursors);

  if (loading) {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center gap-3 text-ink-400">
        <Loader2 className="h-6 w-6 animate-spin" />
        <p className="text-sm">Opening document…</p>
      </div>
    );
  }

  if (loadError || !doc) {
    return (
      <div className="flex min-h-screen flex-col items-center justify-center gap-3 px-6 text-center">
        <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-rose-50 text-rose-500 dark:bg-rose-500/10 dark:text-rose-400">
          <WifiOff className="h-6 w-6" />
        </span>
        <h1 className="text-xl font-bold">Could not open this document</h1>
        <p className="max-w-sm text-sm text-ink-500 dark:text-ink-400">
          {loadError ?? 'The document was not found.'}
        </p>
        <div className="mt-3 flex gap-2">
          <button type="button" className="btn-secondary" onClick={() => navigate('/')}>
            Back to workspace
          </button>
          <button type="button" className="btn-primary" onClick={() => setRetryKey((key) => key + 1)}>
            Try again
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-30 border-b border-ink-200/70 bg-ink-50/90 backdrop-blur-md dark:border-ink-800 dark:bg-ink-950/90">
        <div className="mx-auto flex h-16 max-w-7xl items-center gap-2 px-3 sm:gap-3 sm:px-6">
          <button
            type="button"
            className="btn-ghost p-2"
            onClick={() => navigate('/')}
            title="Back to workspace"
          >
            <ArrowLeft className="h-4 w-4" />
          </button>
          <div className="hidden sm:block">
            <Logo compact />
          </div>
          <div className="hidden h-7 w-px bg-ink-200 dark:bg-ink-800 sm:block" />

          <div className="min-w-0 flex-1">
            <input
              value={title}
              onChange={(event) => setTitle(event.target.value)}
              onBlur={() => {
                if (!title.trim()) setTitle(doc.title);
              }}
              readOnly={!canEdit}
              maxLength={255}
              aria-label="Document title"
              className="w-full truncate rounded-lg border-0 bg-transparent px-1 py-0.5 text-sm font-semibold text-ink-900 outline-none transition focus:bg-white focus:ring-2 focus:ring-indigo-500/20 read-only:cursor-default dark:text-ink-50 dark:focus:bg-ink-900 sm:text-[15px]"
            />
            <p className="flex items-center gap-1.5 px-1 text-[11px] text-ink-400 dark:text-ink-500">
              {titleSaving ? (
                <>
                  <Loader2 className="h-3 w-3 animate-spin" /> Saving title…
                </>
              ) : (
                <>
                  <Check className="h-3 w-3 text-emerald-500" /> Edited {relativeTime(doc.updatedAt)}
                </>
              )}
            </p>
          </div>

          <div className="hidden md:block">
            <PresenceBar users={presence} status={status} />
          </div>

          <button
            type="button"
            className="btn-secondary px-3 py-2"
            onClick={() => setShareOpen(true)}
            title="Share"
          >
            <Share2 className="h-4 w-4" />
            <span className="hidden sm:inline">Share</span>
          </button>

          <button
            type="button"
            className="btn-ghost p-2"
            onClick={() => setVersionsOpen(true)}
            title="Version history"
          >
            <History className="h-4 w-4" />
          </button>

          <div className="relative" ref={menuRef}>
            <button
              type="button"
              className="btn-ghost p-2"
              onClick={() => setMenuOpen((open) => !open)}
              title="More actions"
            >
              <MoreHorizontal className="h-4 w-4" />
            </button>
            {menuOpen && (
              <div className="absolute right-0 mt-2 w-56 animate-fade-in rounded-xl border border-ink-200 bg-white p-1.5 shadow-xl dark:border-ink-700 dark:bg-ink-900">
                {canEdit && (
                  <button
                    type="button"
                    className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-ink-600 hover:bg-ink-100 dark:text-ink-300 dark:hover:bg-ink-800"
                    onClick={() => {
                      setMenuOpen(false);
                      setRecoveryOpen(true);
                    }}
                  >
                    <ShieldCheck className="h-4 w-4" />
                    Snapshot recovery
                  </button>
                )}
                {canManage && (
                  <button
                    type="button"
                    className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-rose-600 hover:bg-rose-50 dark:text-rose-400 dark:hover:bg-rose-500/10"
                    onClick={() => {
                      setMenuOpen(false);
                      setDeleteOpen(true);
                    }}
                  >
                    <Trash2 className="h-4 w-4" />
                    Delete document
                  </button>
                )}
                {!canEdit && (
                  <p className="px-3 py-2 text-xs text-ink-400">
                    You have view-only access to this document.
                  </p>
                )}
              </div>
            )}
          </div>

          <div className="hidden sm:block">
            <ThemeToggle compact />
          </div>
        </div>

        <div className="flex items-center justify-between gap-3 border-t border-ink-100 px-4 py-2 dark:border-ink-800 md:hidden">
          <PresenceBar users={presence} status={status} />
          <ThemeToggle compact />
        </div>
      </header>

      <main className="mx-auto max-w-5xl px-3 py-6 sm:px-6 sm:py-8">
        {readOnly && (
          <div className="mb-4 flex items-center gap-2.5 rounded-xl border border-amber-200 bg-amber-50 px-4 py-2.5 text-sm text-amber-800 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-200">
            <Pencil className="h-4 w-4" />
            You have view-only access. Ask the owner for edit permission to make changes.
          </div>
        )}

        <div className="card overflow-visible p-0">
          <QuillEditor
            initialContent={doc.content}
            readOnly={readOnly || status !== 'connected'}
            onReady={handleQuillReady}
            onLocalChange={() => sessionRef.current?.onLocalChange()}
            onSelectionChange={(range) => {
              if (range) {
                sessionRef.current?.sendCursor(range.index, range.length);
              }
            }}
          >
            <CursorOverlay quill={quill} cursors={cursorList} selfSessionId={sessionId} />
          </QuillEditor>
        </div>

        <div className="mt-5 flex flex-wrap items-center gap-x-4 gap-y-2 text-xs text-ink-500 dark:text-ink-400">
          <span className={`badge ${roleBadgeClass(doc.role)}`}>{roleLabel(doc.role)}</span>
          <span className="inline-flex items-center gap-1.5">
            <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
            changes sync automatically
          </span>
          <span className="font-mono">v{version}</span>
          <span>{doc.collaborators.length} collaborator{doc.collaborators.length === 1 ? '' : 's'}</span>
          <span className="inline-flex items-center gap-1.5">
            owner
            <span
              className="inline-flex h-4 w-4 items-center justify-center rounded-full text-[8px] font-bold text-white"
              style={{ backgroundColor: doc.owner.avatarColor }}
            >
              {doc.owner.displayName.slice(0, 1)}
            </span>
            {doc.owner.displayName}
          </span>
          <span className="ml-auto hidden items-center gap-1 sm:inline-flex">
            <ChevronDown className="h-3 w-3 rotate-[-90deg]" />
            {status === 'connected' ? 'realtime connected' : status}
          </span>
        </div>
      </main>

      <ShareDialog
        open={shareOpen}
        onClose={() => setShareOpen(false)}
        documentId={doc.id}
        canManage={canManage}
        owner={doc.owner}
      />

      <VersionPanel
        open={versionsOpen}
        onClose={() => setVersionsOpen(false)}
        documentId={doc.id}
        canEdit={canEdit}
        onRestored={() => {
          toast.show('Syncing restored content…', 'info');
          sessionRef.current?.requestResync();
        }}
      />

      <RecoveryDialog
        open={recoveryOpen}
        onClose={() => setRecoveryOpen(false)}
        documentId={doc.id}
        canRepair={canEdit}
        onRepaired={() => sessionRef.current?.requestResync()}
      />

      <Modal
        open={deleteOpen}
        onClose={() => setDeleteOpen(false)}
        title="Delete this document?"
        description="This removes the document, its history, and all collaborator access. This cannot be undone."
        footer={
          <>
            <button type="button" className="btn-secondary" onClick={() => setDeleteOpen(false)}>
              Cancel
            </button>
            <button type="button" className="btn-danger" onClick={() => void handleDelete()} disabled={deleting}>
              {deleting ? <Loader2 className="h-4 w-4 animate-spin" /> : <Trash2 className="h-4 w-4" />}
              Delete permanently
            </button>
          </>
        }
      >
        <p className="text-sm text-ink-600 dark:text-ink-300">
          You are about to delete{' '}
          <span className="font-semibold text-ink-900 dark:text-ink-100">“{doc.title}”</span>. Anyone
          currently editing will be disconnected from the document.
        </p>
      </Modal>
    </div>
  );
}
