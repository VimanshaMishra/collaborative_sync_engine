export function initials(name: string): string {
  const parts = name.trim().split(/\s+/).filter(Boolean);
  if (parts.length === 0) {
    return '?';
  }
  if (parts.length === 1) {
    return parts[0].slice(0, 2).toUpperCase();
  }
  return `${parts[0][0]}${parts[parts.length - 1][0]}`.toUpperCase();
}

export function relativeTime(iso: string | null | undefined): string {
  if (!iso) {
    return 'never';
  }
  const date = new Date(iso);
  const deltaSeconds = Math.round((date.getTime() - Date.now()) / 1000);
  const absolute = Math.abs(deltaSeconds);

  const formatter = new Intl.RelativeTimeFormat(undefined, { numeric: 'auto' });
  if (absolute < 60) {
    return formatter.format(deltaSeconds, 'second');
  }
  if (absolute < 3_600) {
    return formatter.format(Math.round(deltaSeconds / 60), 'minute');
  }
  if (absolute < 86_400) {
    return formatter.format(Math.round(deltaSeconds / 3_600), 'hour');
  }
  if (absolute < 604_800) {
    return formatter.format(Math.round(deltaSeconds / 86_400), 'day');
  }
  return date.toLocaleDateString(undefined, {
    month: 'short',
    day: 'numeric',
    year: date.getFullYear() === new Date().getFullYear() ? undefined : 'numeric',
  });
}

export function absoluteTime(iso: string | null | undefined): string {
  if (!iso) {
    return 'Unknown';
  }
  return new Date(iso).toLocaleString(undefined, {
    month: 'short',
    day: 'numeric',
    year: 'numeric',
    hour: 'numeric',
    minute: '2-digit',
  });
}

export function roleLabel(role: string): string {
  switch (role) {
    case 'OWNER':
      return 'Owner';
    case 'EDITOR':
      return 'Can edit';
    case 'VIEWER':
      return 'Can view';
    default:
      return role;
  }
}

export function roleBadgeClass(role: string): string {
  switch (role) {
    case 'OWNER':
      return 'bg-indigo-100 text-indigo-700 dark:bg-indigo-500/15 dark:text-indigo-300';
    case 'EDITOR':
      return 'bg-emerald-100 text-emerald-700 dark:bg-emerald-500/15 dark:text-emerald-300';
    default:
      return 'bg-ink-100 text-ink-600 dark:bg-ink-800 dark:text-ink-300';
  }
}

export function errorMessage(error: unknown): string {
  if (error instanceof Error) {
    return error.message;
  }
  return 'Something went wrong';
}
