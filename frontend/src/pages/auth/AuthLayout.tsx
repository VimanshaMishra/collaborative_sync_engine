import { History, ShieldCheck, Users, Zap } from 'lucide-react';
import type { ReactNode } from 'react';
import { Logo } from '../../components/Logo';
import { ThemeToggle } from '../../components/ThemeToggle';

const FEATURES = [
  {
    icon: Users,
    title: 'Live multiplayer editing',
    detail: 'Presence, remote cursors, and operational transformation that converges.',
  },
  {
    icon: Zap,
    title: 'Multi-node by design',
    detail: 'Redis fan-out, consistent-hash routing, and PostgreSQL-serialized edits.',
  },
  {
    icon: History,
    title: 'History you can trust',
    detail: 'Automatic checkpoints, version preview, and one-click restore.',
  },
  {
    icon: ShieldCheck,
    title: 'Durable event stream',
    detail: 'Kafka-backed snapshots and recovery, with role-based access control.',
  },
];

export function AuthLayout({ children }: { children: ReactNode }) {
  return (
    <div className="min-h-screen lg:grid lg:grid-cols-[1.05fr_1fr]">
      <aside className="relative hidden overflow-hidden bg-ink-950 p-12 text-white lg:flex lg:flex-col lg:justify-between">
        <div
          className="pointer-events-none absolute inset-0 opacity-70"
          style={{
            background:
              'radial-gradient(ellipse 60% 45% at 20% 10%, rgba(99,102,241,0.35), transparent), radial-gradient(ellipse 50% 40% at 85% 85%, rgba(139,92,246,0.28), transparent)',
          }}
        />
        <div className="relative">
          <div className="[&_span]:!text-white">
            <Logo />
          </div>
          <h1 className="mt-16 max-w-md text-4xl font-bold leading-[1.15] tracking-tight">
            Write together,
            <br />
            <span className="bg-gradient-to-r from-indigo-300 to-violet-300 bg-clip-text text-transparent">
              without stepping on each other.
            </span>
          </h1>
          <p className="mt-4 max-w-md text-[15px] leading-relaxed text-ink-300">
            A production-grade collaborative editor: real operational transformation,
            cross-instance presence, durable history, and snapshot recovery.
          </p>

          <ul className="mt-10 space-y-5">
            {FEATURES.map((feature) => (
              <li key={feature.title} className="flex gap-3.5">
                <span className="mt-0.5 flex h-9 w-9 shrink-0 items-center justify-center rounded-xl border border-white/10 bg-white/5">
                  <feature.icon className="h-4 w-4 text-indigo-300" />
                </span>
                <div>
                  <p className="text-sm font-semibold">{feature.title}</p>
                  <p className="mt-0.5 max-w-sm text-[13px] leading-relaxed text-ink-400">
                    {feature.detail}
                  </p>
                </div>
              </li>
            ))}
          </ul>
        </div>
        <p className="relative text-xs text-ink-500">
          Spring Boot · PostgreSQL · Redis · Kafka · React
        </p>
      </aside>

      <main className="relative flex min-h-screen flex-col px-5 py-8 sm:px-10">
        <div className="flex items-center justify-between">
          <div className="lg:hidden">
            <Logo />
          </div>
          <div className="ml-auto">
            <ThemeToggle />
          </div>
        </div>
        <div className="flex flex-1 items-center justify-center py-10">
          <div className="w-full max-w-sm">{children}</div>
        </div>
        <p className="text-center text-xs text-ink-400 dark:text-ink-500">
          Built for the Real-Time Collaborative Sync Engine
        </p>
      </main>
    </div>
  );
}
