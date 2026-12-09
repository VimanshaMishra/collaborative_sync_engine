import { Check, Copy, Link2, Loader2, Mail, Trash2, UserPlus } from 'lucide-react';
import { useCallback, useEffect, useState } from 'react';
import { api } from '../../lib/api';
import { errorMessage, roleLabel } from '../../lib/format';
import type { Collaborator, PermissionRole, User } from '../../lib/types';
import { Avatar } from '../Avatar';
import { Modal } from '../Modal';
import { useToast } from '../Toast';

interface ShareDialogProps {
  open: boolean;
  onClose: () => void;
  documentId: string;
  canManage: boolean;
  owner: User;
}

export function ShareDialog({ open, onClose, documentId, canManage, owner }: ShareDialogProps) {
  const toast = useToast();
  const [collaborators, setCollaborators] = useState<Collaborator[]>([]);
  const [loading, setLoading] = useState(false);
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<PermissionRole>('EDITOR');
  const [busy, setBusy] = useState(false);
  const [inviteLink, setInviteLink] = useState<string | null>(null);
  const [copied, setCopied] = useState(false);
  const [confirmRemove, setConfirmRemove] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    setLoading(true);
    try {
      setCollaborators(await api.sharing.collaborators(documentId));
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setLoading(false);
    }
  }, [documentId, toast]);

  useEffect(() => {
    if (open) {
      setInviteLink(null);
      setCopied(false);
      setConfirmRemove(null);
      void refresh();
    }
  }, [open, refresh]);

  const grant = async () => {
    const trimmed = email.trim();
    if (!trimmed) {
      await createLink();
      return;
    }
    setBusy(true);
    try {
      const result = await api.sharing.share(documentId, { email: trimmed, role });
      if (result.type === 'collaborator') {
        toast.success(`${result.collaborator?.displayName ?? trimmed} now has ${roleLabel(role).toLowerCase()} access`);
        setEmail('');
        await refresh();
      } else if (result.inviteUrl) {
        setInviteLink(result.inviteUrl);
        toast.show('No account uses that email yet — share the invite link instead.', 'info');
      }
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  };

  const createLink = async () => {
    setBusy(true);
    try {
      const result = await api.sharing.share(documentId, { email: '', role });
      if (result.inviteUrl) {
        setInviteLink(result.inviteUrl);
        await copy(result.inviteUrl);
        toast.success('Invite link created and copied');
      }
    } catch (failure) {
      toast.error(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  };

  const copy = async (value: string) => {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
      setTimeout(() => setCopied(false), 2_000);
    } catch {
      const textarea = document.createElement('textarea');
      textarea.value = value;
      document.body.appendChild(textarea);
      textarea.select();
      document.execCommand('copy');
      textarea.remove();
      setCopied(true);
      setTimeout(() => setCopied(false), 2_000);
    }
  };

  const changeRole = async (collaborator: Collaborator, nextRole: PermissionRole) => {
    if (collaborator.role === nextRole) return;
    try {
      await api.sharing.share(documentId, { email: collaborator.email, role: nextRole });
      toast.success(`${collaborator.displayName} is now ${roleLabel(nextRole).toLowerCase()}`);
      await refresh();
    } catch (failure) {
      toast.error(errorMessage(failure));
    }
  };

  const remove = async (collaborator: Collaborator) => {
    if (confirmRemove !== collaborator.userId) {
      setConfirmRemove(collaborator.userId);
      return;
    }
    try {
      await api.sharing.remove(documentId, collaborator.userId);
      toast.success(`${collaborator.displayName} was removed`);
      setConfirmRemove(null);
      await refresh();
    } catch (failure) {
      toast.error(errorMessage(failure));
    }
  };

  const list = collaborators.length > 0
    ? collaborators
    : [
        {
          userId: owner.id,
          email: owner.email,
          username: owner.username,
          displayName: owner.displayName,
          avatarColor: owner.avatarColor,
          role: 'OWNER' as PermissionRole,
          lastAccessedAt: null,
        },
      ];

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Share document"
      description={canManage ? 'Invite people by email or with a link.' : 'People with access to this document.'}
    >
      {canManage && (
        <div className="space-y-3">
          <div className="flex flex-col gap-2 sm:flex-row">
            <div className="relative flex-1">
              <Mail className="pointer-events-none absolute left-3.5 top-3 h-4 w-4 text-ink-400" />
              <input
                className="input pl-10"
                type="email"
                placeholder="teammate@example.com"
                value={email}
                onChange={(event) => setEmail(event.target.value)}
                onKeyDown={(event) => {
                  if (event.key === 'Enter') {
                    event.preventDefault();
                    void grant();
                  }
                }}
              />
            </div>
            <select
              className="input w-full sm:w-36"
              value={role}
              onChange={(event) => setRole(event.target.value as PermissionRole)}
            >
              <option value="EDITOR">Can edit</option>
              <option value="VIEWER">Can view</option>
            </select>
            <button type="button" className="btn-primary sm:w-auto" onClick={() => void grant()} disabled={busy}>
              {busy ? <Loader2 className="h-4 w-4 animate-spin" /> : <UserPlus className="h-4 w-4" />}
              Add
            </button>
          </div>

          <button
            type="button"
            className="btn-ghost w-full justify-start px-2 text-xs"
            onClick={() => void createLink()}
            disabled={busy}
          >
            <Link2 className="h-3.5 w-3.5" />
            Create a shareable invite link instead
          </button>

          {inviteLink && (
            <div className="rounded-xl border border-indigo-200 bg-indigo-50/60 p-3 dark:border-indigo-500/30 dark:bg-indigo-500/10">
              <p className="text-xs font-medium text-indigo-700 dark:text-indigo-300">
                Invite link (expires in 72 hours)
              </p>
              <div className="mt-2 flex items-center gap-2">
                <input className="input py-2 text-xs" readOnly value={inviteLink} />
                <button
                  type="button"
                  className="btn-secondary shrink-0 px-2.5 py-2"
                  onClick={() => void copy(inviteLink)}
                >
                  {copied ? <Check className="h-4 w-4 text-emerald-500" /> : <Copy className="h-4 w-4" />}
                </button>
              </div>
            </div>
          )}
        </div>
      )}

      <div className="mt-6">
        <div className="flex items-center justify-between">
          <p className="label mb-0">People with access</p>
          {loading && <Loader2 className="h-4 w-4 animate-spin text-ink-400" />}
        </div>
        <ul className="mt-3 divide-y divide-ink-100 dark:divide-ink-800">
          {list.map((person) => {
            const isOwner = person.role === 'OWNER';
            return (
              <li key={person.userId} className="flex items-center gap-3 py-3">
                <Avatar name={person.displayName} color={person.avatarColor} size="md" />
                <div className="min-w-0 flex-1">
                  <p className="truncate text-sm font-medium">
                    {person.displayName}
                    {person.userId === owner.id && (
                      <span className="ml-2 text-[10px] font-semibold uppercase tracking-wide text-indigo-500">
                        Owner
                      </span>
                    )}
                  </p>
                  <p className="truncate text-xs text-ink-500 dark:text-ink-400">{person.email}</p>
                </div>

                {canManage && !isOwner ? (
                  <select
                    className="rounded-lg border border-ink-200 bg-white px-2 py-1 text-xs dark:border-ink-700 dark:bg-ink-900"
                    value={person.role}
                    onChange={(event) =>
                      void changeRole(person, event.target.value as PermissionRole)
                    }
                  >
                    <option value="EDITOR">Can edit</option>
                    <option value="VIEWER">Can view</option>
                  </select>
                ) : (
                  <span className="text-xs text-ink-500 dark:text-ink-400">
                    {roleLabel(person.role)}
                  </span>
                )}

                {canManage && !isOwner && (
                  <button
                    type="button"
                    className={`btn-ghost p-1.5 ${
                      confirmRemove === person.userId ? 'text-rose-600' : ''
                    }`}
                    title={confirmRemove === person.userId ? 'Click again to confirm' : 'Remove access'}
                    onClick={() => void remove(person)}
                  >
                    <Trash2 className="h-4 w-4" />
                  </button>
                )}
              </li>
            );
          })}
        </ul>
        {confirmRemove && (
          <p className="mt-2 text-xs text-rose-500">
            Click the trash icon again to remove access for this person.
          </p>
        )}
      </div>
    </Modal>
  );
}
