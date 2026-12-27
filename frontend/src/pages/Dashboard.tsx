import { useMemo, useState } from 'react';
import { motion } from 'framer-motion';
import {
  ArrowDownLeft,
  ArrowDownRight,
  ArrowLeftRight,
  ArrowUpRight,
  Receipt,
} from 'lucide-react';
import { Link } from 'react-router-dom';
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { ChartTooltip } from '@/components/ui/chart-tooltip';
import { EmptyState } from '@/components/ui/empty-state';
import { Skeleton } from '@/components/ui/loading-state';
import { RollingNumber } from '@/components/ui/rolling-number';
import { BudgetIntelligenceWidget } from '@/components/finance/BudgetIntelligenceWidget';
import { GoalDashboardWidget } from '@/components/finance/GoalDashboardWidget';
import { SafeToSpendCard } from '@/components/finance/SafeToSpendCard';
import { useDashboardSummary } from '@/hooks/useDashboard';
import { useCurrentUser } from '@/hooks/useCurrentUser';
import { useTheme } from '@/context/ThemeProvider';
import { colorOf } from '@/lib/finance';
import { cn, formatCompact, formatCurrency, formatPercent } from '@/lib/utils';
import type { Transaction } from '@/types';

type TrendRange = '2M' | '3M' | '6M';

function computeDelta(current: number, previous: number | null | undefined): number | null {
  if (previous == null || previous === 0) return null;
  return ((current - previous) / Math.abs(previous)) * 100;
}

const typeIcon = (tx: Transaction) => {
  if (tx.type === 'INCOME') return ArrowDownLeft;
  if (tx.type === 'TRANSFER') return ArrowLeftRight;
  return ArrowUpRight;
};

const iconTone = (tx: Transaction) => {
  if (tx.type === 'INCOME') return 'bg-primary/10 text-primary-text';
  if (tx.type === 'TRANSFER') return 'bg-surface-2 text-foreground';
  return 'bg-surface-2 text-muted-foreground';
};

const amountTone = (tx: Transaction) =>
  tx.type === 'INCOME' ? 'text-primary-text' : 'text-foreground';

const amountPrefix = (tx: Transaction) =>
  tx.type === 'INCOME' ? '+' : tx.type === 'EXPENSE' ? '-' : '';

const titleFor = (tx: Transaction) =>
  tx.merchant || tx.note || (tx.type === 'TRANSFER' ? 'Transfer' : 'Transaction');

const subtitleFor = (tx: Transaction) =>
  tx.type === 'TRANSFER'
    ? `${tx.account?.name ?? 'Account'} → ${tx.destinationAccount?.name ?? 'Account'}`
    : (tx.category?.name ?? '');

function TrendBadge({
  delta,
  invertGood = false,
}: {
  delta: number | null;
  invertGood?: boolean;
}) {
  if (delta == null) return null;
  const isPositive = delta > 0;
  const isGood = invertGood ? !isPositive : isPositive;
  const Icon = isPositive ? ArrowUpRight : ArrowDownRight;

  return (
    <span
      className={cn(
        'inline-flex items-center gap-0.5 text-xs font-medium tabular-nums',
        delta === 0
          ? 'text-muted-foreground'
          : isGood
            ? 'text-primary-text'
            : 'text-danger',
      )}
    >
      <Icon className="h-3.5 w-3.5" aria-hidden="true" />
      {formatPercent(delta)} vs last month
    </span>
  );
}

export function Dashboard() {
  const { theme } = useTheme();
  const { data: user } = useCurrentUser();
  const query = useDashboardSummary();
  const [range, setRange] = useState<TrendRange>('6M');

  const axisColor = theme === 'dark' ? '#9B9B9B' : '#666666';
  const gridColor = theme === 'dark' ? '#222222' : '#E8E8E8';

  const summary = query.data;
  const currency = summary?.currency || user?.preferredCurrency || 'USD';

  const chartSeries = useMemo(() => {
    if (!summary) return [];
    const points = summary.monthlyTrend;
    const count = range === '2M' ? 2 : range === '3M' ? 3 : 6;
    return points.slice(-count).map((pt) => ({
      ...pt,
      net: pt.income - pt.expenses,
    }));
  }, [summary, range]);

  if (query.isLoading) {
    return (
      <div className="flex flex-col gap-8">
        <div className="space-y-3">
          <Skeleton className="h-5 w-28" />
          <Skeleton className="h-10 w-56" />
          <Skeleton className="h-64 w-full rounded-xl" />
        </div>
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-3">
          <Skeleton className="h-24 w-full rounded-xl" />
          <Skeleton className="h-24 w-full rounded-xl" />
          <Skeleton className="h-24 w-full rounded-xl" />
        </div>
        <Skeleton className="h-64 w-full rounded-xl" />
      </div>
    );
  }

  if (query.isError || !summary) {
    return (
      <div className="flex flex-col gap-4">
        <h1 className="text-2xl font-bold tracking-tight">Home</h1>
        <div className="rounded-xl border border-border bg-surface p-6 text-sm">
          <p className="font-medium">We couldn't load your dashboard.</p>
          <Button variant="outline" size="sm" className="mt-3" onClick={() => query.refetch()}>
            Try again
          </Button>
        </div>
      </div>
    );
  }

  const balanceDelta = computeDelta(summary.totalBalance, summary.previousTotalBalance);
  const incomeDelta = computeDelta(summary.monthlyIncome, summary.previousMonthlyIncome);
  const expenseDelta = computeDelta(summary.monthlyExpenses, summary.previousMonthlyExpenses);
  const savingsRate =
    summary.monthlyIncome > 0
      ? Math.round((summary.netCashFlow / summary.monthlyIncome) * 100)
      : null;

  return (
    <div className="flex flex-col gap-10">
      {/* 1. Total balance + 6-month line chart */}
      <section aria-label="Total balance" className="rounded-xl border border-border bg-surface p-5 sm:p-6">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <p className="text-sm text-muted-foreground">
              Total balance across {summary.accountsCount} account
              {summary.accountsCount === 1 ? '' : 's'}
            </p>
            <div className="mt-1 flex flex-wrap items-baseline gap-3">
              <h1 className="text-3xl font-bold tracking-tight tabular-nums sm:text-4xl">
                <RollingNumber value={summary.totalBalance} currency={currency} />
              </h1>
              <TrendBadge delta={balanceDelta} />
            </div>
          </div>

          <div
            role="group"
            aria-label="Chart range"
            className="inline-flex rounded-lg border border-border bg-background p-0.5"
          >
            {(['2M', '3M', '6M'] as const).map((key) => (
              <button
                key={key}
                type="button"
                onClick={() => setRange(key)}
                aria-pressed={range === key}
                className={cn(
                  'relative rounded-md px-2.5 py-1 text-xs font-semibold transition-colors',
                  range === key
                    ? 'text-primary-foreground'
                    : 'text-muted-foreground hover:text-foreground',
                )}
              >
                {range === key && (
                  <motion.span
                    layoutId="dashboard-range-pill"
                    className="absolute inset-0 rounded-md bg-primary"
                    transition={{ duration: 0.18, ease: 'easeOut' }}
                    aria-hidden="true"
                  />
                )}
                <span className="relative z-10">{key}</span>
              </button>
            ))}
          </div>
        </div>

        <div className="mt-6 h-56 w-full">
          {chartSeries.length === 0 ? (
            <div className="flex h-full items-center justify-center text-sm text-muted-foreground">
              No monthly activity yet.
            </div>
          ) : (
            <ResponsiveContainer width="100%" height="100%">
              <LineChart data={chartSeries} margin={{ top: 8, right: 12, left: -12, bottom: 0 }}>
                <CartesianGrid strokeDasharray="3 3" stroke={gridColor} vertical={false} />
                <XAxis
                  dataKey="label"
                  stroke={axisColor}
                  tickLine={false}
                  axisLine={false}
                  fontSize={12}
                />
                <YAxis
                  stroke={axisColor}
                  tickLine={false}
                  axisLine={false}
                  fontSize={12}
                  width={56}
                  tickFormatter={(v) => formatCompact(Number(v), currency)}
                />
                <Tooltip
                  content={(props) => (
                    <ChartTooltip
                      {...props}
                      valueFormatter={(value) => formatCurrency(value, currency)}
                    />
                  )}
                />
                <Line
                  type="monotone"
                  dataKey="income"
                  name="Income"
                  stroke="#00B386"
                  strokeWidth={2}
                  dot={false}
                  activeDot={{ r: 4, fill: '#00B386', stroke: '#fff', strokeWidth: 1.5 }}
                />
                <Line
                  type="monotone"
                  dataKey="expenses"
                  name="Spent"
                  stroke="#EB5B3C"
                  strokeWidth={2}
                  dot={false}
                  activeDot={{ r: 4, fill: '#EB5B3C', stroke: '#fff', strokeWidth: 1.5 }}
                />
              </LineChart>
            </ResponsiveContainer>
          )}
        </div>
      </section>

      {/* 2. This month: income, spent, saved */}
      <section aria-label="This month">
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-base font-semibold">This month</h2>
          <span className="text-xs text-muted-foreground">
            {new Date().toLocaleDateString('en-US', { month: 'long', year: 'numeric' })}
          </span>
        </div>

        <div className="grid grid-cols-1 divide-y divide-border rounded-xl border border-border bg-surface sm:grid-cols-3 sm:divide-x sm:divide-y-0">
          <div className="p-5">
            <p className="text-sm text-muted-foreground">Income</p>
            <p className="mt-1.5 text-2xl font-bold tracking-tight tabular-nums">
              {formatCurrency(summary.monthlyIncome, currency)}
            </p>
            <div className="mt-1">
              <TrendBadge delta={incomeDelta} />
            </div>
          </div>

          <div className="p-5">
            <p className="text-sm text-muted-foreground">Spent</p>
            <p className="mt-1.5 text-2xl font-bold tracking-tight tabular-nums">
              {formatCurrency(summary.monthlyExpenses, currency)}
            </p>
            <div className="mt-1">
              <TrendBadge delta={expenseDelta} invertGood />
            </div>
          </div>

          <div className="p-5">
            <p className="text-sm text-muted-foreground">Saved</p>
            <p
              className={cn(
                'mt-1.5 text-2xl font-bold tracking-tight tabular-nums',
                summary.netCashFlow >= 0 ? 'text-primary-text' : 'text-danger',
              )}
            >
              {formatCurrency(summary.netCashFlow, currency)}
            </p>
            {savingsRate != null && (
              <p className="mt-1 text-xs text-muted-foreground tabular-nums">
                {savingsRate}% of income
              </p>
            )}
          </div>
        </div>
      </section>

      {/* Safe to spend */}
      <SafeToSpendCard />

      {/* 3. Budgets needing attention */}
      <section aria-label="Budgets needing attention">
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-base font-semibold">Budgets needing attention</h2>
          <Link to="/budgets" className="text-xs font-medium text-primary-text hover:underline">
            View all
          </Link>
        </div>
        <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
          <BudgetIntelligenceWidget
            title="Near limit"
            statusFilter="WARNING"
            sortByUsage
            limit={4}
            emptyTitle="No budgets near their limit"
            emptyDescription="Budgets at 80–99% of their limit show up here."
          />
          <BudgetIntelligenceWidget
            title="Over budget"
            statusFilter="EXCEEDED"
            sortByUsage
            limit={4}
            emptyTitle="No exceeded budgets"
            emptyDescription="Budgets over their limit appear here."
          />
        </div>
      </section>

      {/* 4. Goals */}
      <section aria-label="Goals">
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-base font-semibold">Goals</h2>
          <Link to="/goals" className="text-xs font-medium text-primary-text hover:underline">
            View all
          </Link>
        </div>
        <GoalDashboardWidget
          selection="progress"
          title="Active goals"
          limit={4}
          emptyTitle="No active goals yet"
          emptyDescription="Create a goal to start tracking your progress here."
        />
      </section>

      {/* 5. Recent transactions */}
      <section aria-label="Recent transactions">
        <div className="mb-3 flex items-center justify-between">
          <h2 className="text-base font-semibold">Recent transactions</h2>
          <Link to="/transactions" className="text-xs font-medium text-primary-text hover:underline">
            View all
          </Link>
        </div>

        {summary.recentTransactions.length === 0 ? (
          <EmptyState
            icon={Receipt}
            title="No transactions yet"
            description="Add an account and a transaction to see your recent activity here."
          />
        ) : (
          <div className="border-t border-border">
            <ul className="divide-y divide-border">
              {summary.recentTransactions.map((tx) => {
                const Icon = typeIcon(tx);
                return (
                  <li key={tx.id} className="flex items-center gap-3 py-3">
                    <span
                      className={cn(
                        'flex h-9 w-9 shrink-0 items-center justify-center rounded-full',
                        iconTone(tx),
                      )}
                    >
                      <Icon className="h-4 w-4" aria-hidden="true" />
                    </span>
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-sm font-medium">{titleFor(tx)}</p>
                      <p className="truncate text-xs text-muted-foreground">{subtitleFor(tx)}</p>
                    </div>
                    {tx.type === 'TRANSFER' ? (
                      <Badge variant="outline">Transfer</Badge>
                    ) : tx.category?.color ? (
                      <span className="hidden items-center gap-1.5 text-xs text-muted-foreground sm:flex">
                        <span
                          className="h-2.5 w-2.5 rounded-full"
                          style={{ backgroundColor: colorOf(tx.category.color) }}
                        />
                        {tx.category.name}
                      </span>
                    ) : null}
                    <span className={cn('shrink-0 text-sm font-semibold tabular-nums', amountTone(tx))}>
                      {amountPrefix(tx)}
                      {formatCurrency(Math.abs(tx.amount), tx.currency || currency)}
                    </span>
                  </li>
                );
              })}
            </ul>
          </div>
        )}
      </section>
    </div>
  );
}
