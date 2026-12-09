import { ArrowLeft, Clock, History, Loader2, RotateCcw, Save, X } from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { api } from '../../lib/api';
import { errorMessage, relativeTime } from '../../lib/format';
import type { VersionDetail, VersionSummary } from '../../lib/types';
import { QuillEditor } from './QuillEditor';
import { useToast } from '../Toast';

interface VersionPanelProps {
  open: boolean;
  onClose: () => void;
  documentId: string;
  canEdit: boolean;
  onRestored: () => void;
}

export function VersionPanel({ open, onClose, documentId, canEdit, onRestored }: VersionPanelProps) {
  const toast = useToast();
  const [versions, setVersions] = useState<VersionSummary[]>([]);
  const [selected, setSelected] = useState<VersionSummary | null>(null);
  const [detail, setDetail] = useState<VersionDetail | null>(null);
  const [loading, setLoading] = useState(false);
  const [loadingDetail, setLoadingDetail] = useState(false);
  const [restoring, setRestoring] = useState(false);
  const [label, setLabel] = useState('');
  const [savingCheckpoint, setSavingCheckpoint] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setVersions(await api.versions.list(documentId));
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setLoading(false);
    }
  }, [documentId, toast]);

  useEffect(() => {
    if (!open) {
      setSelected(null);
      setDetail(null);
      setLabel('');
      return;
    }
    void load();
    const previous = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = previous;
    };
  }, [open, load]);

  const openVersion = async (version: VersionSummary) => {
    setSelected(version);
    setDetail(null);
    setLoadingDetail(true);
    try {
      setDetail(await api.versions.get(documentId, version.id));
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setLoadingDetail(false);
    }
  };

  const restore = async () => {
    if (!selected) return;
    setRestoring(true);
    try {
      await api.versions.restore(documentId, selected.id);
      toast.success(`Restored version ${selected.version}`);
      onRestored();
      onClose();
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setRestoring(false);
    }
  };

  const createCheckpoint = async () => {
    setSavingCheckpoint(true);
    try {
      await api.versions.createCheckpoint(documentId, label.trim() || 'Manual checkpoint');
      setLabel('');
      toast.success('Checkpoint saved');
      await load();
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setSavingCheckpoint(false);
    }
  };

  if (!open) {
    return null;
  }

  return (
    <div className="fixed inset-0 z-40">
      <button
        type="button"
        aria-label="Close version history"
        className="absolute inset-0 bg-ink-950/40 backdrop-blur-[2px]"
        onClick={onClose}
      />
      <aside className="absolute right-0 top-0 flex h-full w-full max-w-md animate-fade-in flex-col border-l border-ink-200 bg-white shadow-2xl dark:border-ink-800 dark:bg-ink-900">
        <div className="flex items-center gap-3 border-b border-ink-100 px-5 py-4 dark:border-ink-800">
          {selected ? (
            <button type="button" className="btn-ghost p-2" onClick={() => setSelected(null)}>
              <ArrowLeft className="h-4 w-4" />
            </button>
          ) : (
            <span className="flex h-9 w-9 items-center justify-center rounded-xl bg-indigo-50 text-indigo-600 dark:bg-indigo-500/10 dark:text-indigo-400">
              <History className="h-4 w-4" />
            </span>
          )}
          <div className="min-w-0 flex-1">
            <h2 className="truncate text-sm font-semibold">
              {selected ? `Version ${selected.version}` : 'Version history'}
            </h2>
            <p className="text-xs text-ink-500 dark:text-ink-400">
              {selected ? selected.label ?? 'Checkpoint' : 'Automatic checkpoints every 10 edits'}
            </p>
          </div>
          <button type="button" className="btn-ghost p-2" onClick={onClose}>
            <X className="h-4 w-4" />
          </button>
        </div>

        {selected ? (
          <div className="flex-1 overflow-y-auto px-5 py-5">
            <div className="mb-4 flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-ink-500 dark:text-ink-400">
              <span className="inline-flex items-center gap-1">
                <Clock className="h-3.5 w-3.5" />
                {relativeTime(selected.createdAt)}
              </span>
              {selected.createdBy && <span>by {selected.createdBy.displayName}</span>}
            </div>

            {loadingDetail ? (
              <div className="flex items-center justify-center py-16 text-ink-400">
                <Loader2 className="h-5 w-5 animate-spin" />
              </div>
            ) : detail ? (
              <>
                <QuillEditor
                  key={detail.id}
                  initialContent={detail.content}
                  readOnly
                  hideToolbar
                  onReady={() => undefined}
                />
                {canEdit && (
                  <button
                    type="button"
                    className="btn-primary mt-4 w-full"
                    onClick={() => void restore()}
                    disabled={restoring}
                  >
                    {restoring ? (
                      <Loader2 className="h-4 w-4 animate-spin" />
                    ) : (
                      <RotateCcw className="h-4 w-4" />
                    )}
                    Restore this version
                  </button>
                )}
                <p className="mt-2 text-center text-[11px] text-ink-400">
                  Restoring applies the difference as a new edit, so collaborators stay in sync.
                </p>
              </>
            ) : (
              <p className="py-10 text-center text-sm text-ink-400">Version content unavailable.</p>
            )}
          </div>
        ) : (
          <>
            {canEdit && (
              <div className="border-b border-ink-100 px-5 py-3 dark:border-ink-800">
                <div className="flex gap-2">
                  <input
                    className="input py-2 text-sm"
                    placeholder="Checkpoint label (optional)"
                    value={label}
                    maxLength={255}
                    onChange={(event) => setLabel(event.target.value)}
                    onKeyDown={(event) => {
                      if (event.key === 'Enter') {
                        event.preventDefault();
                        void createCheckpoint();
                      }
                    }}
                  />
                  <button
                    type="button"
                    className="btn-secondary shrink-0 px-3 py-2"
                    onClick={() => void createCheckpoint()}
                    disabled={savingCheckpoint}
                    title="Save a checkpoint now"
                  >
                    {savingCheckpoint ? (
                      <Loader2 className="h-4 w-4 animate-spin" />
                    ) : (
                      <Save className="h-4 w-4" />
                    )}
                  </button>
                </div>
              </div>
            )}

            <div className="flex-1 overflow-y-auto px-3 py-3">
              {loading ? (
                <div className="flex items-center justify-center py-16 text-ink-400">
                  <Loader2 className="h-5 w-5 animate-spin" />
                </div>
              ) : versions.length === 0 ? (
                <p className="px-3 py-12 text-center text-sm text-ink-400">
                  No versions yet. Keep editing — checkpoints are created automatically.
                </p>
              ) : (
                <ul className="space-y-1">
                  {versions.map((version) => (
                    <li key={version.id}>
                      <button
                        type="button"
                        onClick={() => void openVersion(version)}
                        className="flex w-full items-start gap-3 rounded-xl px-3 py-3 text-left transition hover:bg-ink-50 dark:hover:bg-ink-800"
                      >
                        <span className="mt-0.5 flex h-8 w-8 shrink-0 items-center justify-center rounded-lg bg-ink-100 font-mono text-[11px] font-semibold text-ink-600 dark:bg-ink-800 dark:text-ink-300">
                          v{version.version}
                        </span>
                        <span className="min-w-0 flex-1">
                          <span className="block truncate text-sm font-medium">
                            {version.label ?? `Version ${version.version}`}
                          </span>
                          <span className="mt-0.5 block text-xs text-ink-500 dark:text-ink-400">
                            {version.createdBy?.displayName ?? 'System'} ·{' '}
                            {relativeTime(version.createdAt)}
                          </span>
                        </span>
                      </button>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          </>
        )}
      </aside>
    </div>
  );
}
