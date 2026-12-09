import {
  Clock,
  FilePlus2,
  FileText,
  Loader2,
  LogOut,
  Search,
  Sparkles,
  Users,
  X,
} from 'lucide-react';
import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Avatar } from '../components/Avatar';
import { Logo } from '../components/Logo';
import { Modal } from '../components/Modal';
import { ThemeToggle } from '../components/ThemeToggle';
import { useToast } from '../components/Toast';
import { api } from '../lib/api';
import { useAuth } from '../lib/auth';
import { errorMessage, relativeTime, roleBadgeClass, roleLabel } from '../lib/format';
import { TEMPLATES } from '../lib/templates';
import type { DocumentSummary, SystemInfo } from '../lib/types';

type Filter = 'all' | 'owned' | 'shared';

export function DashboardPage() {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const toast = useToast();

  const [documents, setDocuments] = useState<DocumentSummary[]>([]);
  const [loading, setLoading] = useState(true);
  const [query, setQuery] = useState('');
  const [filter, setFilter] = useState<Filter>('all');
  const [createOpen, setCreateOpen] = useState(false);
  const [newTitle, setNewTitle] = useState('Untitled document');
  const [templateId, setTemplateId] = useState('blank');
  const [creating, setCreating] = useState(false);
  const [system, setSystem] = useState<SystemInfo | null>(null);
  const [menuOpen, setMenuOpen] = useState(false);
  const menuRef = useRef<HTMLDivElement | null>(null);

  const load = useCallback(
    async (search: string) => {
      setLoading(true);
      try {
        const list = await api.documents.list(search);
        setDocuments(list);
      } catch (failure) {
        toast.error(errorMessage(failure));
      } finally {
        setLoading(false);
      }
    },
    [toast],
  );

  useEffect(() => {
    const timer = setTimeout(() => {
      void load(query);
    }, query ? 250 : 0);
    return () => clearTimeout(timer);
  }, [query, load]);

  useEffect(() => {
    api.system
      .info()
      .then(setSystem)
      .catch(() => setSystem(null));
  }, []);

  useEffect(() => {
    const onClick = (event: MouseEvent) => {
      if (menuRef.current && !menuRef.current.contains(event.target as Node)) {
        setMenuOpen(false);
      }
    };
    document.addEventListener('mousedown', onClick);
    return () => document.removeEventListener('mousedown', onClick);
  }, []);

  const visible = useMemo(() => {
    if (filter === 'owned') {
      return documents.filter((document) => document.role === 'OWNER');
    }
    if (filter === 'shared') {
      return documents.filter((document) => document.role !== 'OWNER');
    }
    return documents;
  }, [documents, filter]);

  const ownedCount = documents.filter((document) => document.role === 'OWNER').length;
  const sharedCount = documents.length - ownedCount;

  const create = async () => {
    const template = TEMPLATES.find((entry) => entry.id === templateId) ?? TEMPLATES[0];
    setCreating(true);
    try {
      const created = await api.documents.create({
        title: newTitle.trim() || template.title,
        content: template.content,
      });
      setCreateOpen(false);
      navigate(`/documents/${created.id}`);
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setCreating(false);
    }
  };

  return (
    <div className="min-h-screen">
      <header className="sticky top-0 z-30 border-b border-ink-200/70 bg-ink-50/85 backdrop-blur-md dark:border-ink-800 dark:bg-ink-950/85">
        <div className="mx-auto flex h-16 max-w-6xl items-center gap-4 px-4 sm:px-6">
          <Logo />
          <div className="relative ml-auto hidden w-full max-w-xs sm:block">
            <Search className="pointer-events-none absolute left-3 top-2.5 h-4 w-4 text-ink-400" />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              className="input py-2 pl-9 pr-8 text-sm"
              placeholder="Search documents…"
            />
            {query && (
              <button
                type="button"
                className="absolute right-2.5 top-2.5 text-ink-400 hover:text-ink-600"
                onClick={() => setQuery('')}
              >
                <X className="h-4 w-4" />
              </button>
            )}
          </div>
          <ThemeToggle compact />
          <div className="relative" ref={menuRef}>
            <button
              type="button"
              className="flex items-center gap-2 rounded-full py-1 pl-1 pr-2 transition hover:bg-ink-100 dark:hover:bg-ink-800"
              onClick={() => setMenuOpen((open) => !open)}
            >
              <Avatar name={user?.displayName ?? '?'} color={user?.avatarColor} size="sm" />
              <span className="hidden text-sm font-medium sm:block">{user?.displayName}</span>
            </button>
            {menuOpen && (
              <div className="absolute right-0 mt-2 w-60 animate-fade-in rounded-xl border border-ink-200 bg-white p-1.5 shadow-xl dark:border-ink-700 dark:bg-ink-900">
                <div className="px-3 py-2">
                  <p className="text-sm font-semibold">{user?.displayName}</p>
                  <p className="truncate text-xs text-ink-500">{user?.email}</p>
                </div>
                <div className="my-1 h-px bg-ink-100 dark:bg-ink-800" />
                <button
                  type="button"
                  className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-sm text-ink-600 hover:bg-ink-100 dark:text-ink-300 dark:hover:bg-ink-800"
                  onClick={() => {
                    setMenuOpen(false);
                    void logout();
                  }}
                >
                  <LogOut className="h-4 w-4" />
                  Sign out
                </button>
              </div>
            )}
          </div>
        </div>
      </header>

      <main className="mx-auto max-w-6xl px-4 py-10 sm:px-6">
        <div className="flex flex-wrap items-end justify-between gap-4">
          <div>
            <p className="text-xs font-semibold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
              Workspace
            </p>
            <h1 className="mt-1 text-3xl font-bold tracking-tight">
              Good {greeting()}, {user?.displayName.split(' ')[0]}
            </h1>
            <p className="mt-1.5 text-sm text-ink-500 dark:text-ink-400">
              {documents.length} document{documents.length === 1 ? '' : 's'} ·{' '}
              {ownedCount} owned · {sharedCount} shared with you
            </p>
          </div>
          <button type="button" className="btn-primary" onClick={() => setCreateOpen(true)}>
            <FilePlus2 className="h-4 w-4" />
            New document
          </button>
        </div>

        <div className="mt-8 flex flex-wrap items-center gap-2">
          <div className="relative mr-auto w-full sm:hidden">
            <Search className="pointer-events-none absolute left-3 top-3 h-4 w-4 text-ink-400" />
            <input
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              className="input pl-9"
              placeholder="Search documents…"
            />
          </div>
          {(['all', 'owned', 'shared'] as Filter[]).map((value) => (
            <button
              key={value}
              type="button"
              onClick={() => setFilter(value)}
              className={`rounded-full px-3.5 py-1.5 text-sm font-medium capitalize transition ${
                filter === value
                  ? 'bg-ink-900 text-white dark:bg-ink-100 dark:text-ink-900'
                  : 'text-ink-500 hover:bg-ink-100 dark:text-ink-400 dark:hover:bg-ink-800'
              }`}
            >
              {value === 'all' ? 'All documents' : value}
            </button>
          ))}
        </div>

        <div className="mt-5">
          {loading ? (
            <div className="flex items-center justify-center py-24 text-ink-400">
              <Loader2 className="h-5 w-5 animate-spin" />
            </div>
          ) : visible.length === 0 ? (
            <EmptyState
              hasQuery={Boolean(query)}
              onCreate={() => setCreateOpen(true)}
              onClear={() => {
                setQuery('');
                setFilter('all');
              }}
            />
          ) : (
            <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
              {visible.map((document) => (
                <button
                  key={document.id}
                  type="button"
                  onClick={() => navigate(`/documents/${document.id}`)}
                  className="card group flex flex-col p-5 text-left transition hover:-translate-y-0.5 hover:border-indigo-300 hover:shadow-md dark:hover:border-indigo-500/40"
                >
                  <div className="flex items-start justify-between gap-3">
                    <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-indigo-50 text-indigo-600 dark:bg-indigo-500/10 dark:text-indigo-400">
                      <FileText className="h-5 w-5" />
                    </span>
                    <span className={`badge ${roleBadgeClass(document.role)}`}>
                      {roleLabel(document.role)}
                    </span>
                  </div>
                  <h3 className="mt-4 line-clamp-2 text-[15px] font-semibold leading-snug text-ink-900 group-hover:text-indigo-600 dark:text-ink-100 dark:group-hover:text-indigo-400">
                    {document.title}
                  </h3>
                  <div className="mt-4 flex items-center gap-2 text-xs text-ink-500 dark:text-ink-400">
                    <Avatar
                      name={document.owner.displayName}
                      color={document.owner.avatarColor}
                      size="xs"
                    />
                    <span className="truncate">
                      {document.role === 'OWNER' ? 'You' : document.owner.displayName}
                    </span>
                  </div>
                  <div className="mt-3 flex items-center justify-between border-t border-ink-100 pt-3 text-[11px] text-ink-400 dark:border-ink-800">
                    <span className="inline-flex items-center gap-1.5">
                      <Clock className="h-3.5 w-3.5" />
                      {relativeTime(document.updatedAt)}
                    </span>
                    <span className="font-mono">v{document.version}</span>
                  </div>
                </button>
              ))}
            </div>
          )}
        </div>

        {system && (
          <p className="mt-12 flex flex-wrap items-center gap-x-2 gap-y-1 text-[11px] text-ink-400 dark:text-ink-500">
            <span className="inline-flex items-center gap-1">
              <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
              node {system.nodeId}
            </span>
            <span>·</span>
            <span>{system.liveNodes.length} live node(s)</span>
            <span>·</span>
            <span>snapshot every {system.snapshotInterval} ops</span>
            <span>·</span>
            <span>{system.kafkaEnabled ? 'Kafka stream enabled' : 'Kafka disabled'}</span>
          </p>
        )}
      </main>

      <Modal
        open={createOpen}
        onClose={() => setCreateOpen(false)}
        title="New document"
        description="Pick a starting point. You can change everything later."
        footer={
          <>
            <button type="button" className="btn-secondary" onClick={() => setCreateOpen(false)}>
              Cancel
            </button>
            <button type="button" className="btn-primary" onClick={() => void create()} disabled={creating}>
              {creating ? <Loader2 className="h-4 w-4 animate-spin" /> : <Sparkles className="h-4 w-4" />}
              Create document
            </button>
          </>
        }
      >
        <label className="label" htmlFor="new-title">
          Title
        </label>
        <input
          id="new-title"
          className="input"
          value={newTitle}
          onChange={(event) => setNewTitle(event.target.value)}
          maxLength={255}
          autoFocus
        />
        <p className="label mt-5">Template</p>
        <div className="space-y-2">
          {TEMPLATES.map((template) => (
            <button
              key={template.id}
              type="button"
              onClick={() => {
                setTemplateId(template.id);
                if (newTitle === 'Untitled document' || TEMPLATES.some((t) => t.title === newTitle)) {
                  setNewTitle(template.title);
                }
              }}
              className={`flex w-full items-start gap-3 rounded-xl border px-3.5 py-3 text-left transition ${
                templateId === template.id
                  ? 'border-indigo-400 bg-indigo-50/60 ring-2 ring-indigo-500/10 dark:border-indigo-500/50 dark:bg-indigo-500/10'
                  : 'border-ink-200 hover:border-ink-300 dark:border-ink-700 dark:hover:border-ink-600'
              }`}
            >
              <span className="mt-0.5 text-indigo-500">
                <FileText className="h-4 w-4" />
              </span>
              <span>
                <span className="block text-sm font-medium">{template.name}</span>
                <span className="block text-xs text-ink-500 dark:text-ink-400">
                  {template.description}
                </span>
              </span>
            </button>
          ))}
        </div>
      </Modal>
    </div>
  );
}

function EmptyState({
  hasQuery,
  onCreate,
  onClear,
}: {
  hasQuery: boolean;
  onCreate: () => void;
  onClear: () => void;
}) {
  return (
    <div className="card flex flex-col items-center justify-center px-6 py-20 text-center">
      <span className="flex h-14 w-14 items-center justify-center rounded-2xl bg-indigo-50 text-indigo-500 dark:bg-indigo-500/10 dark:text-indigo-400">
        {hasQuery ? <Search className="h-6 w-6" /> : <Users className="h-6 w-6" />}
      </span>
      <h3 className="mt-5 text-base font-semibold">
        {hasQuery ? 'No documents match your search' : 'Your workspace is empty'}
      </h3>
      <p className="mt-1.5 max-w-sm text-sm text-ink-500 dark:text-ink-400">
        {hasQuery
          ? 'Try a different title, or clear the search to see everything.'
          : 'Create a document and share it with a teammate to see real-time collaboration in action.'}
      </p>
      <button
        type="button"
        className="btn-primary mt-5"
        onClick={hasQuery ? onClear : onCreate}
      >
        {hasQuery ? 'Clear filters' : 'Create your first document'}
      </button>
    </div>
  );
}

function greeting(): string {
  const hour = new Date().getHours();
  if (hour < 12) return 'morning';
  if (hour < 18) return 'afternoon';
  return 'evening';
}
