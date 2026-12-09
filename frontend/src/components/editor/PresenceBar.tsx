import { Loader2, Users, WifiOff } from 'lucide-react';
import { Avatar } from '../Avatar';
import type { ConnectionStatus } from '../../lib/collab';
import type { PresenceUser } from '../../lib/types';

interface PresenceBarProps {
  users: PresenceUser[];
  status: ConnectionStatus;
}

const STATUS_LABEL: Record<ConnectionStatus, string> = {
  connecting: 'Connecting',
  connected: 'Live',
  reconnecting: 'Reconnecting',
  disconnected: 'Offline',
  error: 'Connection error',
};

const STATUS_STYLE: Record<ConnectionStatus, string> = {
  connecting: 'bg-amber-100 text-amber-700 dark:bg-amber-500/15 dark:text-amber-300',
  connected: 'bg-emerald-100 text-emerald-700 dark:bg-emerald-500/15 dark:text-emerald-300',
  reconnecting: 'bg-amber-100 text-amber-700 dark:bg-amber-500/15 dark:text-amber-300',
  disconnected: 'bg-rose-100 text-rose-700 dark:bg-rose-500/15 dark:text-rose-300',
  error: 'bg-rose-100 text-rose-700 dark:bg-rose-500/15 dark:text-rose-300',
};

export function PresenceBar({ users, status }: PresenceBarProps) {
  const unique = dedupe(users);
  const shown = unique.slice(0, 5);
  const extra = unique.length - shown.length;

  return (
    <div className="flex items-center gap-3">
      <div className="flex items-center -space-x-2">
        {shown.map((user) => (
          <Avatar
            key={user.userId}
            name={user.displayName}
            color={user.avatarColor}
            size="sm"
            title={`${user.displayName} is here`}
            className="ring-2"
          />
        ))}
        {extra > 0 && (
          <span className="flex h-8 w-8 items-center justify-center rounded-full bg-ink-200 text-[11px] font-semibold text-ink-600 ring-2 ring-white dark:bg-ink-700 dark:text-ink-200 dark:ring-ink-900">
            +{extra}
          </span>
        )}
      </div>

      <span className="hidden items-center gap-1.5 text-xs text-ink-500 dark:text-ink-400 sm:inline-flex">
        {unique.length <= 1 ? (
          <>
            <Users className="h-3.5 w-3.5" />
            Only you
          </>
        ) : (
          <>
            <Users className="h-3.5 w-3.5" />
            {unique.length} here
          </>
        )}
      </span>

      <span
        className={`badge ${STATUS_STYLE[status]} normal-case tracking-normal`}
        title={STATUS_LABEL[status]}
      >
        {status === 'connected' ? (
          <span className="h-1.5 w-1.5 rounded-full bg-emerald-500" />
        ) : status === 'connecting' || status === 'reconnecting' ? (
          <Loader2 className="h-3 w-3 animate-spin" />
        ) : (
          <WifiOff className="h-3 w-3" />
        )}
        {STATUS_LABEL[status]}
      </span>
    </div>
  );
}

function dedupe(users: PresenceUser[]): PresenceUser[] {
  const byUser = new Map<string, PresenceUser>();
  for (const user of users) {
    if (!byUser.has(user.userId)) {
      byUser.set(user.userId, user);
    }
  }
  return [...byUser.values()];
}
