export function Logo({ compact = false }: { compact?: boolean }) {
  return (
    <div className="flex items-center gap-2.5">
      <span className="relative flex h-9 w-9 items-center justify-center rounded-xl bg-gradient-to-br from-indigo-500 to-violet-600 text-white shadow-md shadow-indigo-500/25">
        <svg viewBox="0 0 24 24" className="h-5 w-5" fill="none" stroke="currentColor" strokeWidth="2">
          <path d="M4 7h9M4 12h16M4 17h7" strokeLinecap="round" />
          <circle cx="17" cy="7" r="2.2" fill="currentColor" stroke="none" opacity="0.9" />
          <circle cx="14" cy="17" r="2.2" fill="currentColor" stroke="none" opacity="0.65" />
        </svg>
      </span>
      {!compact && (
        <span className="text-[17px] font-bold tracking-tight text-ink-900 dark:text-ink-50">
          Collab<span className="text-indigo-600 dark:text-indigo-400">Sync</span>
        </span>
      )}
    </div>
  );
}
