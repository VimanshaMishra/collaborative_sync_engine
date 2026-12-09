import { AlertTriangle, CheckCircle2, Database, Loader2, RefreshCw, ShieldCheck } from 'lucide-react';
import { useEffect, useState } from 'react';
import { api } from '../../lib/api';
import { errorMessage } from '../../lib/format';
import type { RecoveryReport } from '../../lib/types';
import { Modal } from '../Modal';
import { useToast } from '../Toast';

interface RecoveryDialogProps {
  open: boolean;
  onClose: () => void;
  documentId: string;
  canRepair: boolean;
  onRepaired: () => void;
}

export function RecoveryDialog({ open, onClose, documentId, canRepair, onRepaired }: RecoveryDialogProps) {
  const toast = useToast();
  const [report, setReport] = useState<RecoveryReport | null>(null);
  const [loading, setLoading] = useState(false);
  const [repairing, setRepairing] = useState(false);

  useEffect(() => {
    if (!open) {
      setReport(null);
      return;
    }
    setLoading(true);
    api.recovery
      .preview(documentId)
      .then(setReport)
      .catch((failure) => toast.error(errorMessage(failure)))
      .finally(() => setLoading(false));
  }, [open, documentId, toast]);

  const repair = async () => {
    setRepairing(true);
    try {
      const result = await api.recovery.repair(documentId);
      setReport(result);
      toast.success(result.repaired ? 'Document repaired' : 'No repair was necessary');
      onRepaired();
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setRepairing(false);
    }
  };

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Snapshot recovery"
      description="Compare the live document with the latest snapshot plus replayed events."
      footer={
        <>
          <button type="button" className="btn-secondary" onClick={onClose}>
            Close
          </button>
          {canRepair && report && !report.matchesCurrent && (
            <button type="button" className="btn-primary" onClick={() => void repair()} disabled={repairing}>
              {repairing ? <Loader2 className="h-4 w-4 animate-spin" /> : <RefreshCw className="h-4 w-4" />}
              Repair document
            </button>
          )}
        </>
      }
    >
      {loading ? (
        <div className="flex items-center justify-center py-12 text-ink-400">
          <Loader2 className="h-5 w-5 animate-spin" />
        </div>
      ) : report ? (
        <div className="space-y-4">
          <div
            className={`flex items-start gap-3 rounded-xl border px-4 py-3 ${
              report.matchesCurrent
                ? 'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-500/30 dark:bg-emerald-500/10 dark:text-emerald-200'
                : 'border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-500/30 dark:bg-amber-500/10 dark:text-amber-200'
            }`}
          >
            {report.matchesCurrent ? (
              <CheckCircle2 className="mt-0.5 h-4 w-4 shrink-0" />
            ) : (
              <AlertTriangle className="mt-0.5 h-4 w-4 shrink-0" />
            )}
            <p className="text-sm">{report.message}</p>
          </div>

          <dl className="grid grid-cols-2 gap-3 text-sm">
            <Stat label="Current version" value={`v${report.currentVersion}`} />
            <Stat label="Snapshot version" value={report.snapshotVersion > 0 ? `v${report.snapshotVersion}` : 'none'} />
            <Stat label="Replay source" value={report.source.toLowerCase()} />
            <Stat label="Events replayed" value={String(report.eventsReplayed)} />
          </dl>

          <div className="flex items-start gap-2.5 rounded-xl bg-ink-50 px-4 py-3 text-xs leading-relaxed text-ink-500 dark:bg-ink-950 dark:text-ink-400">
            <Database className="mt-0.5 h-4 w-4 shrink-0" />
            <p>
              Recovery prefers the Kafka event stream and falls back to the PostgreSQL operation log.
              A repair is applied as a normal operational-transform edit, so connected clients
              receive it live and history is preserved.
            </p>
          </div>

          {report.repaired && (
            <p className="flex items-center gap-2 text-xs text-emerald-600 dark:text-emerald-400">
              <ShieldCheck className="h-4 w-4" />
              Repaired at version v{report.newVersion}.
            </p>
          )}
        </div>
      ) : (
        <p className="py-8 text-center text-sm text-ink-400">No recovery information available.</p>
      )}
    </Modal>
  );
}

function Stat({ label, value }: { label: string; value: string }) {
  return (
    <div className="rounded-xl border border-ink-100 px-3 py-2.5 dark:border-ink-800">
      <dt className="text-[11px] font-semibold uppercase tracking-wide text-ink-400">{label}</dt>
      <dd className="mt-0.5 font-mono text-sm">{value}</dd>
    </div>
  );
}
