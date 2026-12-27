import { useState } from 'react';
import { ChevronDown } from 'lucide-react';
import { Skeleton } from '@/components/ui/loading-state';
import { useSafeToSpend } from '@/hooks/useDashboard';
import { cn, formatCurrency } from '@/lib/utils';

export function SafeToSpendCard() {
  const query = useSafeToSpend();
  const [showBreakdown, setShowBreakdown] = useState(false);

  if (query.isLoading) {
    return <Skeleton className="h-24 w-full rounded-xl" />;
  }

  if (query.isError || !query.data) {
    return null;
  }

  const data = query.data;

  return (
    <section
      aria-label="Safe to spend"
      className="rounded-xl border border-border bg-surface p-5"
    >
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <p className="text-sm text-muted-foreground">
            Safe to spend per day ({data.daysRemainingInMonth} day
            {data.daysRemainingInMonth === 1 ? '' : 's'} left this month)
          </p>
          <div className="mt-1 flex flex-wrap items-baseline gap-3">
            <p className="text-2xl font-bold tracking-tight text-primary-text tabular-nums">
              {formatCurrency(data.dailySafeToSpend, data.currency)}
              <span className="text-sm font-normal text-muted-foreground"> / day</span>
            </p>
            <span className="text-xs text-muted-foreground tabular-nums">
              {formatCurrency(data.safeToSpendTotal, data.currency)} total available
            </span>
          </div>
        </div>

        <button
          type="button"
          onClick={() => setShowBreakdown((prev) => !prev)}
          aria-expanded={showBreakdown}
          className="inline-flex items-center gap-1 rounded-lg border border-border px-3 py-1.5 text-xs font-medium text-foreground transition-colors hover:bg-surface-2"
        >
          How it's calculated
          <ChevronDown
            className={cn('h-3.5 w-3.5 transition-transform duration-150', showBreakdown && 'rotate-180')}
            aria-hidden="true"
          />
        </button>
      </div>

      {showBreakdown && (
        <div className="mt-4 grid grid-cols-1 gap-3 border-t border-border pt-4 text-sm sm:grid-cols-3">
          <div>
            <p className="text-xs text-muted-foreground">Spendable account balance</p>
            <p className="mt-0.5 font-semibold tabular-nums">
              {formatCurrency(data.spendableBalance, data.currency)}
            </p>
          </div>
          <div>
            <p className="text-xs text-muted-foreground">Minus upcoming bills</p>
            <p className="mt-0.5 font-semibold text-danger tabular-nums">
              -{formatCurrency(data.upcomingBills, data.currency)}
            </p>
          </div>
          <div>
            <p className="text-xs text-muted-foreground">Minus planned goal contributions</p>
            <p className="mt-0.5 font-semibold tabular-nums">
              -{formatCurrency(data.plannedGoalContributions, data.currency)}
            </p>
          </div>
        </div>
      )}
    </section>
  );
}
