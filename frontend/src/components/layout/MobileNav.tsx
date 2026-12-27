import { useEffect, useState } from 'react';
import {
  ArrowLeftRight,
  BarChart3,
  Camera,
  CreditCard,
  Home,
  LogOut,
  MessageSquare,
  MoreHorizontal,
  PieChart,
  Plus,
  Target,
  User,
  Wallet,
  X,
} from 'lucide-react';
import { NavLink, useLocation, useNavigate } from 'react-router-dom';
import { useAuth } from '@/context/AuthProvider';
import { useCopilotStore } from '@/store/copilotStore';
import { useToast } from '@/components/ui/toast';
import { cn } from '@/lib/utils';

const secondaryRoutes = [
  { label: 'Goals', to: '/goals', icon: Target },
  { label: 'Analytics', to: '/analytics', icon: BarChart3 },
  { label: 'Accounts', to: '/accounts', icon: CreditCard },
  { label: 'Categories', to: '/categories', icon: PieChart },
  { label: 'Receipts', to: '/receipts', icon: Camera },
  { label: 'Profile', to: '/settings/profile', icon: User },
];

export function MobileNav() {
  const [moreOpen, setMoreOpen] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const { logout } = useAuth();
  const { toast } = useToast();
  const openCopilot = useCopilotStore((s) => s.open);

  useEffect(() => {
    setMoreOpen(false);
  }, [location.pathname]);

  useEffect(() => {
    if (!moreOpen) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') setMoreOpen(false);
    };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [moreOpen]);

  const handleLogout = async () => {
    setMoreOpen(false);
    await logout();
    toast({ title: 'Signed out', tone: 'default' });
    navigate('/login', { replace: true });
  };

  const isMoreRouteActive = secondaryRoutes.some((r) => location.pathname.startsWith(r.to));

  return (
    <>
      {moreOpen && (
        <div
          className="fixed inset-0 z-40 bg-black/60 md:hidden"
          onClick={() => setMoreOpen(false)}
          aria-hidden="true"
        />
      )}

      {moreOpen && (
        <div
          role="dialog"
          aria-modal="true"
          aria-label="More navigation"
          className="fixed inset-x-0 bottom-0 z-50 rounded-t-xl border-t border-border bg-surface p-4 pb-[calc(1rem+env(safe-area-inset-bottom))] shadow-xl md:hidden"
        >
          <div className="mb-3 flex items-center justify-between">
            <span className="text-sm font-semibold text-foreground">More</span>
            <button
              type="button"
              onClick={() => setMoreOpen(false)}
              aria-label="Close menu"
              className="rounded-lg p-1.5 text-muted-foreground hover:bg-surface-2 hover:text-foreground"
            >
              <X className="h-5 w-5" aria-hidden="true" />
            </button>
          </div>

          <div className="grid grid-cols-2 gap-2">
            {secondaryRoutes.map((item) => (
              <NavLink
                key={item.to}
                to={item.to}
                className={({ isActive }) =>
                  cn(
                    'flex items-center gap-2.5 rounded-lg border border-border px-3 py-2.5 text-sm font-medium transition-colors',
                    isActive
                      ? 'border-primary/40 bg-primary/10 text-primary-text'
                      : 'bg-background text-foreground hover:bg-surface-2',
                  )
                }
              >
                <item.icon className="h-4 w-4 shrink-0" aria-hidden="true" />
                {item.label}
              </NavLink>
            ))}

            <button
              type="button"
              onClick={() => {
                setMoreOpen(false);
                openCopilot();
              }}
              className="flex items-center gap-2.5 rounded-lg border border-border bg-background px-3 py-2.5 text-sm font-medium text-foreground transition-colors hover:bg-surface-2"
            >
              <MessageSquare className="h-4 w-4 shrink-0 text-primary-text" aria-hidden="true" />
              Ask Nova
            </button>

            <button
              type="button"
              onClick={handleLogout}
              className="flex items-center gap-2.5 rounded-lg border border-border bg-background px-3 py-2.5 text-sm font-medium text-danger transition-colors hover:bg-danger/10"
            >
              <LogOut className="h-4 w-4 shrink-0" aria-hidden="true" />
              Sign out
            </button>
          </div>
        </div>
      )}

      <nav
        aria-label="Mobile navigation"
        className="fixed inset-x-0 bottom-0 z-30 border-t border-border bg-background/95 backdrop-blur-sm pb-[env(safe-area-inset-bottom)] md:hidden"
      >
        <div className="grid h-16 grid-cols-5 items-center">
          <NavLink
            to="/"
            end
            className={({ isActive }) =>
              cn(
                'flex flex-col items-center justify-center gap-1 py-1 text-[11px] font-medium transition-colors',
                isActive ? 'text-primary-text' : 'text-muted-foreground',
              )
            }
          >
            <Home className="h-5 w-5" aria-hidden="true" />
            <span>Home</span>
          </NavLink>

          <NavLink
            to="/transactions"
            className={({ isActive }) =>
              cn(
                'flex flex-col items-center justify-center gap-1 py-1 text-[11px] font-medium transition-colors',
                isActive ? 'text-primary-text' : 'text-muted-foreground',
              )
            }
          >
            <ArrowLeftRight className="h-5 w-5" aria-hidden="true" />
            <span>Transactions</span>
          </NavLink>

          <div className="flex items-center justify-center">
            <NavLink
              to="/transactions/new"
              aria-label="Add transaction"
              className="flex h-10 w-10 items-center justify-center rounded-full bg-primary text-primary-foreground transition-transform active:scale-[0.96]"
            >
              <Plus className="h-5 w-5" aria-hidden="true" />
            </NavLink>
          </div>

          <NavLink
            to="/budgets"
            className={({ isActive }) =>
              cn(
                'flex flex-col items-center justify-center gap-1 py-1 text-[11px] font-medium transition-colors',
                isActive ? 'text-primary-text' : 'text-muted-foreground',
              )
            }
          >
            <Wallet className="h-5 w-5" aria-hidden="true" />
            <span>Budgets</span>
          </NavLink>

          <button
            type="button"
            onClick={() => setMoreOpen(true)}
            aria-expanded={moreOpen}
            className={cn(
              'flex flex-col items-center justify-center gap-1 py-1 text-[11px] font-medium transition-colors',
              moreOpen || isMoreRouteActive ? 'text-primary-text' : 'text-muted-foreground',
            )}
          >
            <MoreHorizontal className="h-5 w-5" aria-hidden="true" />
            <span>More</span>
          </button>
        </div>
      </nav>
    </>
  );
}
