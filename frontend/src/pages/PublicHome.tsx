import { useEffect, useRef, useState } from 'react';
import { motion } from 'framer-motion';
import { Link } from 'react-router-dom';
import {
  Area,
  AreaChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { Check, Receipt, Target, Wallet } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { ChartTooltip } from '@/components/ui/chart-tooltip';
import { Progress } from '@/components/ui/progress';
import { NovaLogo } from '@/components/layout/NovaLogo';
import { ThemeToggle } from '@/components/layout/ThemeToggle';
import { useTheme } from '@/context/ThemeProvider';
import { cn } from '@/lib/utils';

type RangeKey = '1M' | '6M' | '1Y';

const SAMPLE_SERIES: Record<RangeKey, Array<{ label: string; balance: number }>> = {
  '1M': [
    { label: 'W1', balance: 412000 },
    { label: 'W2', balance: 428500 },
    { label: 'W3', balance: 419800 },
    { label: 'W4', balance: 446200 },
  ],
  '6M': [
    { label: 'Jul', balance: 318000 },
    { label: 'Aug', balance: 342500 },
    { label: 'Sep', balance: 365000 },
    { label: 'Oct', balance: 389200 },
    { label: 'Nov', balance: 418400 },
    { label: 'Dec', balance: 446200 },
  ],
  '1Y': [
    { label: 'Jan', balance: 215000 },
    { label: 'Mar', balance: 254000 },
    { label: 'May', balance: 291000 },
    { label: 'Jul', balance: 318000 },
    { label: 'Sep', balance: 365000 },
    { label: 'Dec', balance: 446200 },
  ],
};

const SCROLL_STEPS = [
  {
    id: 'receipt',
    title: 'Scan a receipt',
    description:
      'Upload a photo or PDF of a bill. Nova reads the merchant, date, and total so you can review and save it in seconds.',
    icon: Receipt,
  },
  {
    id: 'budget',
    title: 'Set a budget',
    description:
      'Give each category a monthly limit. See what is on track and what needs attention before the month ends.',
    icon: Wallet,
  },
  {
    id: 'goal',
    title: 'Track a goal',
    description:
      'Set a target amount and date for an emergency fund, trip, or big purchase, and log contributions as you go.',
    icon: Target,
  },
] as const;

const FEATURES = [
  {
    title: 'Accounts in one place',
    description: 'Track checking, savings, credit cards, and cash with live balances.',
  },
  {
    title: 'Clear spending breakdown',
    description: 'Filter transactions by category, account, type, or date range.',
  },
  {
    title: 'Budgets with early warnings',
    description: 'Spot categories approaching their limit before you overspend.',
  },
  {
    title: 'Private by design',
    description: 'Your data stays in your own account with no ads or third-party tracking.',
  },
];

function formatSampleInr(value: number) {
  return new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR',
    maximumFractionDigits: 0,
  }).format(value);
}

export function PublicHome() {
  const { theme } = useTheme();
  const [range, setRange] = useState<RangeKey>('6M');
  const [activeStep, setActiveStep] = useState(0);
  const stepRefs = useRef<Array<HTMLDivElement | null>>([]);

  useEffect(() => {
    const elements = stepRefs.current.filter((el): el is HTMLDivElement => Boolean(el));
    if (elements.length === 0) return;

    const observer = new IntersectionObserver(
      (entries) => {
        for (const entry of entries) {
          if (entry.isIntersecting) {
            const idx = Number(entry.target.getAttribute('data-step-index'));
            if (Number.isFinite(idx)) setActiveStep(idx);
          }
        }
      },
      { rootMargin: '-35% 0px -45% 0px', threshold: 0.1 },
    );

    elements.forEach((el) => observer.observe(el));
    return () => observer.disconnect();
  }, []);

  const axisColor = theme === 'dark' ? '#9B9B9B' : '#666666';
  const gridColor = theme === 'dark' ? '#222222' : '#E8E8E8';
  const chartData = SAMPLE_SERIES[range];

  return (
    <div className="min-h-screen bg-background text-foreground">
      {/* Top bar */}
      <header className="sticky top-0 z-30 border-b border-border bg-background/95 backdrop-blur-sm">
        <div className="mx-auto flex h-14 max-w-6xl items-center justify-between px-4 sm:px-6 lg:px-8">
          <NovaLogo to="/" />
          <div className="flex items-center gap-2 sm:gap-3">
            <ThemeToggle />
            <Link to="/login">
              <Button variant="ghost" size="sm">
                Log in
              </Button>
            </Link>
            <Link to="/register">
              <Button variant="primary" size="sm">
                Get started
              </Button>
            </Link>
          </div>
        </div>
      </header>

      <main>
        {/* Hero */}
        <section className="mx-auto max-w-6xl px-4 py-14 sm:px-6 sm:py-20 lg:px-8">
          <div className="grid items-center gap-10 lg:grid-cols-12 lg:gap-12">
            <div className="lg:col-span-5">
              <h1 className="text-4xl font-bold tracking-tight sm:text-5xl">
                See where your money goes.
              </h1>
              <p className="mt-4 text-base leading-relaxed text-muted-foreground sm:text-lg">
                Track accounts, transactions, budgets, and savings goals in one quiet workspace.
              </p>
              <div className="mt-8 flex flex-wrap items-center gap-3">
                <Link to="/register">
                  <Button variant="primary" size="lg">
                    Get started
                  </Button>
                </Link>
                <Link to="/login">
                  <Button variant="outline" size="lg">
                    Log in
                  </Button>
                </Link>
              </div>
            </div>

            {/* Interactive sample dashboard preview (no API calls) */}
            <div className="lg:col-span-7">
              <div className="rounded-xl border border-border bg-surface p-5 sm:p-6">
                <div className="flex flex-wrap items-start justify-between gap-4">
                  <div>
                    <div className="flex items-center gap-2">
                      <span className="text-xs font-medium text-muted-foreground">
                        Total balance
                      </span>
                      <span className="rounded-full border border-border bg-background px-2 py-0.5 text-[11px] font-medium text-muted-foreground">
                        Sample data
                      </span>
                    </div>
                    <p className="mt-1 text-3xl font-bold tracking-tight tabular-nums">
                      ₹4,46,200
                    </p>
                    <p className="mt-0.5 text-xs font-medium text-primary-text tabular-nums">
                      +6.6% vs last month
                    </p>
                  </div>

                  <div
                    role="group"
                    aria-label="Sample chart range"
                    className="inline-flex rounded-lg border border-border bg-background p-0.5"
                  >
                    {(['1M', '6M', '1Y'] as const).map((key) => (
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
                            layoutId="public-range-pill"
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

                <div className="mt-5 h-52 w-full">
                  <ResponsiveContainer width="100%" height="100%">
                    <AreaChart data={chartData} margin={{ top: 8, right: 8, left: -12, bottom: 0 }}>
                      <defs>
                        <linearGradient id="publicSampleFill" x1="0" y1="0" x2="0" y2="1">
                          <stop offset="0%" stopColor="#00B386" stopOpacity={0.25} />
                          <stop offset="100%" stopColor="#00B386" stopOpacity={0} />
                        </linearGradient>
                      </defs>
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
                        width={54}
                        tickFormatter={(v) => `₹${Math.round(Number(v) / 1000)}k`}
                      />
                      <Tooltip
                        content={(props) => (
                          <ChartTooltip
                            {...props}
                            valueFormatter={(v) => formatSampleInr(v)}
                          />
                        )}
                      />
                      <Area
                        type="monotone"
                        dataKey="balance"
                        name="Balance"
                        stroke="#00B386"
                        strokeWidth={2}
                        fill="url(#publicSampleFill)"
                        activeDot={{ r: 4, fill: '#00B386', stroke: '#fff', strokeWidth: 1.5 }}
                      />
                    </AreaChart>
                  </ResponsiveContainer>
                </div>

                <div className="mt-5 grid grid-cols-3 divide-x divide-border border-t border-border pt-4">
                  <div>
                    <p className="text-xs text-muted-foreground">Income</p>
                    <p className="mt-0.5 text-sm font-semibold tabular-nums">₹1,25,000</p>
                  </div>
                  <div className="pl-4">
                    <p className="text-xs text-muted-foreground">Spent</p>
                    <p className="mt-0.5 text-sm font-semibold tabular-nums">₹68,400</p>
                  </div>
                  <div className="pl-4">
                    <p className="text-xs text-muted-foreground">Saved</p>
                    <p className="mt-0.5 text-sm font-semibold text-primary-text tabular-nums">
                      ₹56,600
                    </p>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Pinned scroll walkthrough */}
        <section className="border-t border-border">
          <div className="mx-auto max-w-6xl px-4 py-16 sm:px-6 lg:px-8">
            <div className="grid gap-10 lg:grid-cols-12 lg:gap-12">
              <div className="space-y-16 lg:col-span-5 lg:py-8">
                {SCROLL_STEPS.map((step, idx) => {
                  const Icon = step.icon;
                  const isActive = activeStep === idx;
                  return (
                    <div
                      key={step.id}
                      ref={(el) => {
                        stepRefs.current[idx] = el;
                      }}
                      data-step-index={idx}
                      onClick={() => setActiveStep(idx)}
                      className={cn(
                        'cursor-pointer border-l-2 pl-5 transition-colors',
                        isActive ? 'border-primary' : 'border-border opacity-60 hover:opacity-90',
                      )}
                    >
                      <div className="flex items-center gap-2 text-sm font-semibold">
                        <Icon
                          className={cn(
                            'h-4 w-4',
                            isActive ? 'text-primary-text' : 'text-muted-foreground',
                          )}
                          aria-hidden="true"
                        />
                        <span>{step.title}</span>
                      </div>
                      <p className="mt-2 text-sm leading-relaxed text-muted-foreground">
                        {step.description}
                      </p>
                    </div>
                  );
                })}
              </div>

              <div className="lg:col-span-7">
                <div className="lg:sticky lg:top-24">
                  <div className="rounded-xl border border-border bg-surface p-6">
                    <div className="mb-4 flex items-center justify-between border-b border-border pb-3">
                      <span className="text-sm font-semibold">
                        {SCROLL_STEPS[activeStep].title}
                      </span>
                      <span className="text-xs text-muted-foreground">Sample preview</span>
                    </div>

                    {activeStep === 0 && (
                      <div className="space-y-4">
                        <div className="flex items-center justify-between rounded-lg border border-border bg-background p-4">
                          <div>
                            <p className="text-sm font-semibold">Fresh Basket Market</p>
                            <p className="text-xs text-muted-foreground">24 Dec · Groceries</p>
                          </div>
                          <p className="text-base font-bold tabular-nums">₹2,480</p>
                        </div>
                        <div className="space-y-2 text-sm">
                          <div className="flex justify-between text-muted-foreground">
                            <span>Detected merchant</span>
                            <span className="font-medium text-foreground">Fresh Basket Market</span>
                          </div>
                          <div className="flex justify-between text-muted-foreground">
                            <span>Category</span>
                            <span className="font-medium text-foreground">Groceries</span>
                          </div>
                          <div className="flex justify-between text-muted-foreground">
                            <span>Status</span>
                            <span className="inline-flex items-center gap-1 font-medium text-primary-text">
                              <Check className="h-3.5 w-3.5" aria-hidden="true" />
                              Ready to save
                            </span>
                          </div>
                        </div>
                      </div>
                    )}

                    {activeStep === 1 && (
                      <div className="space-y-4">
                        <div className="space-y-2">
                          <div className="flex justify-between text-sm">
                            <span className="font-medium">Groceries</span>
                            <span className="tabular-nums text-muted-foreground">
                              ₹9,200 / ₹14,000
                            </span>
                          </div>
                          <Progress value={66} tone="primary" label="Groceries budget" />
                        </div>
                        <div className="space-y-2">
                          <div className="flex justify-between text-sm">
                            <span className="font-medium">Dining out</span>
                            <span className="tabular-nums text-warning">
                              ₹7,400 / ₹8,000
                            </span>
                          </div>
                          <Progress value={92} tone="warning" label="Dining budget" />
                        </div>
                        <div className="space-y-2">
                          <div className="flex justify-between text-sm">
                            <span className="font-medium">Subscriptions</span>
                            <span className="tabular-nums text-danger">
                              ₹3,600 / ₹3,000
                            </span>
                          </div>
                          <Progress value={100} tone="danger" label="Subscriptions budget" />
                        </div>
                      </div>
                    )}

                    {activeStep === 2 && (
                      <div className="space-y-4">
                        <div className="flex items-baseline justify-between">
                          <div>
                            <p className="text-base font-semibold">Emergency fund</p>
                            <p className="text-xs text-muted-foreground">Target: Oct 2027</p>
                          </div>
                          <p className="text-sm font-semibold text-primary-text tabular-nums">
                            74%
                          </p>
                        </div>
                        <Progress value={74} tone="primary" label="Emergency fund progress" />
                        <div className="flex justify-between text-sm tabular-nums">
                          <span className="text-muted-foreground">Saved: ₹2,22,000</span>
                          <span className="font-medium">Goal: ₹3,00,000</span>
                        </div>
                      </div>
                    )}
                  </div>
                </div>
              </div>
            </div>
          </div>
        </section>

        {/* Compact feature list */}
        <section className="border-t border-border">
          <div className="mx-auto max-w-6xl px-4 py-14 sm:px-6 lg:px-8">
            <h2 className="text-xl font-semibold tracking-tight">Built for everyday clarity</h2>
            <div className="mt-6 grid gap-6 divide-y divide-border sm:grid-cols-2 sm:divide-y-0 lg:grid-cols-4">
              {FEATURES.map((item) => (
                <div key={item.title} className="pt-4 sm:pt-0">
                  <h3 className="text-sm font-semibold text-foreground">{item.title}</h3>
                  <p className="mt-1.5 text-sm leading-relaxed text-muted-foreground">
                    {item.description}
                  </p>
                </div>
              ))}
            </div>
          </div>
        </section>
      </main>

      {/* Footer */}
      <footer className="border-t border-border">
        <div className="mx-auto flex max-w-6xl flex-col items-start justify-between gap-4 px-4 py-8 text-sm text-muted-foreground sm:flex-row sm:items-center sm:px-6 lg:px-8">
          <NovaLogo to="/" />
          <div className="flex items-center gap-6">
            <Link to="/login" className="hover:text-foreground">
              Log in
            </Link>
            <Link to="/register" className="hover:text-foreground">
              Get started
            </Link>
          </div>
        </div>
      </footer>
    </div>
  );
}
