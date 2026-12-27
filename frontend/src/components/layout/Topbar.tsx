import { useEffect, useRef, useState } from 'react';
import {
  Bell,
  ChevronDown,
  LogOut,
  MessageSquare,
  Plus,
  Search,
  User,
} from 'lucide-react';
import { motion } from 'framer-motion';
import { Link, NavLink, useLocation, useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { NovaLogo } from '@/components/layout/NovaLogo';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { useToast } from '@/components/ui/toast';
import { useAuth } from '@/context/AuthProvider';
import { useBudgetSummary } from '@/hooks/useBudgets';
import { useCurrentUser } from '@/hooks/useCurrentUser';
import { useUpcomingRecurring } from '@/hooks/useRecurring';
import { useCopilotStore } from '@/store/copilotStore';
import { cn, formatCurrency, getInitials } from '@/lib/utils';

const primaryNav = [
  { label: 'Home', to: '/', end: true },
  { label: 'Transactions', to: '/transactions' },
  { label: 'Budgets', to: '/budgets' },
  { label: 'Goals', to: '/goals' },
  { label: 'Analytics', to: '/analytics' },
];

const moreNav = [
  { label: 'Accounts', to: '/accounts' },
  { label: 'Categories', to: '/categories' },
  { label: 'Receipts', to: '/receipts' },
];

interface TopbarProps {
  onOpenCommandPalette?: () => void;
}

export function Topbar({ onOpenCommandPalette }: TopbarProps) {
  const { logout } = useAuth();
  const { data: user } = useCurrentUser();
  const { data: upcomingBills = [] } = useUpcomingRecurring();
  const { data: budgetSummary } = useBudgetSummary();
  const openCopilot = useCopilotStore((s) => s.open);
  const navigate = useNavigate();
  const location = useLocation();
  const { toast } = useToast();

  const [moreOpen, setMoreOpen] = useState(false);
  const [profileOpen, setProfileOpen] = useState(false);
  const [bellOpen, setBellOpen] = useState(false);
  const moreRef = useRef<HTMLDivElement>(null);
  const profileRef = useRef<HTMLDivElement>(null);
  const bellRef = useRef<HTMLDivElement>(null);

  const exceededBudgets = (budgetSummary?.budgets ?? []).filter((b) => b.metrics.status === 'EXCEEDED');
  const dueBills = upcomingBills.filter((r) => r.type === 'EXPENSE');
  const alertCount = exceededBudgets.length + dueBills.length;

  useEffect(() => {
    setMoreOpen(false);
    setProfileOpen(false);
    setBellOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    const onPointerDown = (e: MouseEvent) => {
      if (moreRef.current && !moreRef.current.contains(e.target as Node)) {
        setMoreOpen(false);
      }
      if (profileRef.current && !profileRef.current.contains(e.target as Node)) {
        setProfileOpen(false);
      }
      if (bellRef.current && !bellRef.current.contains(e.target as Node)) {
        setBellOpen(false);
      }
    };
    const onKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setMoreOpen(false);
        setProfileOpen(false);
        setBellOpen(false);
      }
    };
    document.addEventListener('mousedown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('mousedown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, []);

  const handleLogout = async () => {
    setProfileOpen(false);
    await logout();
    toast({ title: 'Signed out', tone: 'default' });
    navigate('/login', { replace: true });
  };

  const displayName = user?.fullName ?? user?.email ?? 'Account';
  const initials = getInitials(user?.fullName, user?.email ?? '');
  const isMoreActive = moreNav.some((item) => location.pathname.startsWith(item.to));

  return (
    <header className="sticky top-0 z-30 border-b border-border bg-background/95 backdrop-blur-sm">
      <div className="mx-auto flex h-14 max-w-7xl items-center gap-4 px-4 sm:px-6 lg:px-8">
        <NovaLogo />

        <nav aria-label="Primary" className="hidden items-center gap-1 md:flex">
          {primaryNav.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              end={item.end}
              className={({ isActive }) =>
                cn(
                  'relative rounded-lg px-3 py-1.5 text-sm font-medium transition-colors duration-150',
                  isActive
                    ? 'text-primary-text'
                    : 'text-muted-foreground hover:bg-surface hover:text-foreground',
                )
              }
            >
              {({ isActive }) => (
                <>
                  {item.label}
                  {isActive && (
                    <motion.span
                      layoutId="nav-active-underline"
                      className="absolute inset-x-3 -bottom-[11px] h-0.5 rounded-full bg-primary"
                      transition={{ duration: 0.18, ease: 'easeOut' }}
                      aria-hidden="true"
                    />
                  )}
                </>
              )}
            </NavLink>
          ))}

          <div ref={moreRef} className="relative">
            <button
              type="button"
              onClick={() => setMoreOpen((prev) => !prev)}
              aria-expanded={moreOpen}
              aria-haspopup="menu"
              className={cn(
                'relative inline-flex items-center gap-1 rounded-lg px-3 py-1.5 text-sm font-medium transition-colors duration-150',
                isMoreActive
                  ? 'text-primary-text'
                  : 'text-muted-foreground hover:bg-surface hover:text-foreground',
              )}
            >
              More
              <ChevronDown
                className={cn('h-3.5 w-3.5 transition-transform duration-150', moreOpen && 'rotate-180')}
                aria-hidden="true"
              />
              {isMoreActive && (
                <motion.span
                  layoutId="nav-active-underline"
                  className="absolute inset-x-3 -bottom-[11px] h-0.5 rounded-full bg-primary"
                  transition={{ duration: 0.18, ease: 'easeOut' }}
                  aria-hidden="true"
                />
              )}
            </button>

            {moreOpen && (
              <div
                role="menu"
                className="absolute left-0 top-full mt-2 w-44 rounded-xl border border-border bg-surface p-1.5 shadow-lg"
              >
                {moreNav.map((item) => (
                  <NavLink
                    key={item.to}
                    to={item.to}
                    role="menuitem"
                    className={({ isActive }) =>
                      cn(
                        'block rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                        isActive
                          ? 'bg-primary/10 text-primary-text'
                          : 'text-foreground hover:bg-surface-2',
                      )
                    }
                  >
                    {item.label}
                  </NavLink>
                ))}
              </div>
            )}
          </div>
        </nav>

        <div className="ml-auto flex items-center gap-2">
          <Button
            variant="ghost"
            size="sm"
            onClick={() => (onOpenCommandPalette ? onOpenCommandPalette() : navigate('/transactions'))}
            aria-label="Search or quick add (Ctrl+K)"
            className="hidden gap-2 text-muted-foreground hover:text-foreground lg:inline-flex"
          >
            <Search className="h-4 w-4" aria-hidden="true" />
            <span className="text-xs">Search</span>
            <kbd className="rounded border border-border px-1.5 py-0.5 text-[10px] font-medium text-muted-foreground">
              ⌘K
            </kbd>
          </Button>
          <Button
            variant="ghost"
            size="icon"
            onClick={() => (onOpenCommandPalette ? onOpenCommandPalette() : navigate('/transactions'))}
            aria-label="Search transactions"
            className="lg:hidden"
          >
            <Search className="h-4 w-4" aria-hidden="true" />
          </Button>

          <Button
            variant="outline"
            size="sm"
            onClick={() => openCopilot()}
            className="hidden sm:inline-flex"
          >
            <MessageSquare className="h-4 w-4 text-primary-text" aria-hidden="true" />
            Ask Nova
          </Button>

          <Button
            variant="primary"
            size="sm"
            onClick={() => navigate('/transactions/new')}
            className="hidden md:inline-flex"
          >
            <Plus className="h-4 w-4" aria-hidden="true" />
            Add
          </Button>

          <div ref={bellRef} className="relative">
            <Button
              variant="ghost"
              size="icon"
              onClick={() => setBellOpen((prev) => !prev)}
              aria-label="Notifications"
              aria-expanded={bellOpen}
              className="relative"
            >
              <Bell className="h-4 w-4" aria-hidden="true" />
              {alertCount > 0 && (
                <span
                  className="absolute right-2 top-2 h-2 w-2 rounded-full bg-danger"
                  aria-hidden="true"
                />
              )}
            </Button>

            {bellOpen && (
              <div
                role="dialog"
                aria-label="Alerts"
                className="absolute right-0 top-full mt-2 w-72 rounded-xl border border-border bg-surface p-3 shadow-lg"
              >
                <p className="mb-2 text-xs font-semibold text-foreground">Alerts</p>
                {alertCount === 0 ? (
                  <p className="text-xs text-muted-foreground">
                    No upcoming bills or exceeded budgets.
                  </p>
                ) : (
                  <div className="space-y-3 text-xs">
                    {exceededBudgets.length > 0 && (
                      <div>
                        <p className="mb-1 font-medium text-danger">Exceeded budgets</p>
                        <ul className="space-y-1">
                          {exceededBudgets.slice(0, 4).map((b) => (
                            <li key={b.budget.id}>
                              <Link
                                to="/budgets"
                                onClick={() => setBellOpen(false)}
                                className="flex items-center justify-between rounded-md px-2 py-1 hover:bg-surface-2"
                              >
                                <span className="truncate font-medium">
                                  {b.budget.category?.name ?? 'Budget'}
                                </span>
                                <span className="tabular-nums text-danger">
                                  {Math.round(b.metrics.percentageUsed)}%
                                </span>
                              </Link>
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}
                    {dueBills.length > 0 && (
                      <div>
                        <p className="mb-1 font-medium text-muted-foreground">Upcoming bills</p>
                        <ul className="space-y-1">
                          {dueBills.slice(0, 4).map((r) => (
                            <li key={r.id}>
                              <Link
                                to="/transactions"
                                onClick={() => setBellOpen(false)}
                                className="flex items-center justify-between rounded-md px-2 py-1 hover:bg-surface-2"
                              >
                                <span className="truncate font-medium">
                                  {r.merchant || r.categoryName}
                                </span>
                                <span className="tabular-nums text-foreground">
                                  {formatCurrency(r.amount, r.currency)}
                                </span>
                              </Link>
                            </li>
                          ))}
                        </ul>
                      </div>
                    )}
                  </div>
                )}
              </div>
            )}
          </div>

          <ThemeToggle />

          <div ref={profileRef} className="relative">
            <button
              type="button"
              onClick={() => setProfileOpen((prev) => !prev)}
              aria-expanded={profileOpen}
              aria-haspopup="menu"
              aria-label="Account menu"
              className="flex h-9 w-9 items-center justify-center rounded-full border border-border bg-surface text-xs font-semibold text-foreground transition-colors hover:bg-surface-2"
            >
              {initials}
            </button>

            {profileOpen && (
              <div
                role="menu"
                className="absolute right-0 top-full mt-2 w-56 rounded-xl border border-border bg-surface p-1.5 shadow-lg"
              >
                <div className="border-b border-border px-3 py-2">
                  <p className="truncate text-sm font-semibold text-foreground">{displayName}</p>
                  {user?.email ? (
                    <p className="truncate text-xs text-muted-foreground">{user.email}</p>
                  ) : null}
                </div>
                <div className="pt-1">
                  <NavLink
                    to="/settings/profile"
                    role="menuitem"
                    className={({ isActive }) =>
                      cn(
                        'flex items-center gap-2 rounded-lg px-3 py-2 text-sm font-medium transition-colors',
                        isActive
                          ? 'bg-primary/10 text-primary-text'
                          : 'text-foreground hover:bg-surface-2',
                      )
                    }
                  >
                    <User className="h-4 w-4" aria-hidden="true" />
                    Profile
                  </NavLink>
                  <button
                    type="button"
                    role="menuitem"
                    onClick={handleLogout}
                    className="flex w-full items-center gap-2 rounded-lg px-3 py-2 text-left text-sm font-medium text-danger transition-colors hover:bg-danger/10"
                  >
                    <LogOut className="h-4 w-4" aria-hidden="true" />
                    Sign out
                  </button>
                </div>
              </div>
            )}
          </div>
        </div>
      </div>
    </header>
  );
}
