import { useEffect, useMemo, useState } from 'react';
import { ArrowRight, Plus, Search, X } from 'lucide-react';
import { useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import { useToast } from '@/components/ui/toast';
import { useAccounts } from '@/hooks/useAccounts';
import { useCategories } from '@/hooks/useCategories';
import { useCreateTransaction, useTransactions } from '@/hooks/useTransactions';
import { formatCurrency } from '@/lib/utils';

const PAGES = [
  { label: 'Home', to: '/' },
  { label: 'Transactions', to: '/transactions' },
  { label: 'Budgets', to: '/budgets' },
  { label: 'Goals', to: '/goals' },
  { label: 'Analytics', to: '/analytics' },
  { label: 'Accounts', to: '/accounts' },
  { label: 'Categories', to: '/categories' },
  { label: 'Receipts', to: '/receipts' },
  { label: 'Profile', to: '/settings/profile' },
];

interface CommandPaletteProps {
  open: boolean;
  onClose: () => void;
}

export function CommandPalette({ open, onClose }: CommandPaletteProps) {
  const navigate = useNavigate();
  const { toast } = useToast();
  const [query, setQuery] = useState('');
  const [mode, setMode] = useState<'search' | 'add'>('search');

  // Quick-add expense state
  const [amount, setAmount] = useState('');
  const [merchant, setMerchant] = useState('');
  const [accountId, setAccountId] = useState('');
  const [categoryId, setCategoryId] = useState('');

  const accounts = useAccounts();
  const categories = useCategories();
  const createTx = useCreateTransaction();

  const trimmed = query.trim();
  const txSearch = useTransactions(
    open && mode === 'search' && trimmed.length >= 2 ? { search: trimmed } : {},
  );

  const expenseCategories = useMemo(
    () => (categories.data ?? []).filter((c) => c.type === 'EXPENSE'),
    [categories.data],
  );

  useEffect(() => {
    if (!open) {
      setQuery('');
      setMode('search');
      return;
    }
    if (!accountId && accounts.data && accounts.data.length > 0) {
      const firstActive = accounts.data.find((a) => a.active) ?? accounts.data[0];
      setAccountId(firstActive.id);
    }
    if (!categoryId && expenseCategories.length > 0) {
      setCategoryId(expenseCategories[0].id);
    }
  }, [open, accounts.data, expenseCategories, accountId, categoryId]);

  useEffect(() => {
    if (!open) return;
    const onKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onClose();
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [open, onClose]);

  if (!open) return null;

  const matchingPages = PAGES.filter((p) =>
    p.label.toLowerCase().includes(trimmed.toLowerCase()),
  );

  const handleQuickAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    const numeric = Number(amount);
    if (!Number.isFinite(numeric) || numeric <= 0 || !accountId || !categoryId) {
      toast({ title: 'Enter amount, account, and category', tone: 'warning' });
      return;
    }
    try {
      await createTx.mutateAsync({
        type: 'EXPENSE',
        amount: numeric,
        accountId,
        categoryId,
        merchant: merchant.trim() || undefined,
        occurredAt: new Date().toISOString(),
      });
      toast({ title: 'Expense added', tone: 'success' });
      setAmount('');
      setMerchant('');
      onClose();
    } catch {
      toast({ title: 'Could not save expense', tone: 'danger' });
    }
  };

  return (
    <div
      className="fixed inset-0 z-50 flex items-start justify-center bg-black/60 p-4 pt-16 sm:pt-24"
      onClick={onClose}
      role="presentation"
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label="Quick search and add"
        onClick={(e) => e.stopPropagation()}
        className="w-full max-w-lg overflow-hidden rounded-xl border border-border bg-surface shadow-xl"
      >
        <div className="flex items-center gap-2 border-b border-border px-4 py-3">
          <Search className="h-4 w-4 text-muted-foreground" aria-hidden="true" />
          <input
            autoFocus
            type="text"
            value={query}
            onChange={(e) => {
              setQuery(e.target.value);
              if (mode !== 'search') setMode('search');
            }}
            placeholder="Jump to a page or search transactions…"
            className="flex-1 bg-transparent text-sm text-foreground placeholder:text-muted-foreground focus:outline-none"
          />
          <Button
            type="button"
            variant={mode === 'add' ? 'primary' : 'outline'}
            size="sm"
            onClick={() => setMode(mode === 'add' ? 'search' : 'add')}
          >
            <Plus className="h-3.5 w-3.5" aria-hidden="true" />
            Quick add
          </Button>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            className="rounded-lg p-1 text-muted-foreground hover:bg-surface-2 hover:text-foreground"
          >
            <X className="h-4 w-4" aria-hidden="true" />
          </button>
        </div>

        {mode === 'add' ? (
          <form onSubmit={handleQuickAdd} className="space-y-3 p-4">
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <div>
                <label className="mb-1 block text-xs font-medium text-muted-foreground">
                  Amount
                </label>
                <Input
                  type="number"
                  step="0.01"
                  min="0.01"
                  placeholder="0.00"
                  value={amount}
                  onChange={(e) => setAmount(e.target.value)}
                  autoFocus
                  required
                />
              </div>
              <div>
                <label className="mb-1 block text-xs font-medium text-muted-foreground">
                  Merchant
                </label>
                <Input
                  type="text"
                  placeholder="Coffee, groceries…"
                  value={merchant}
                  onChange={(e) => setMerchant(e.target.value)}
                />
              </div>
            </div>
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <Select
                label="Account"
                value={accountId}
                onChange={(e) => setAccountId(e.target.value)}
                options={(accounts.data ?? [])
                  .filter((a) => a.active)
                  .map((a) => ({ value: a.id, label: a.name }))}
              />
              <Select
                label="Category"
                value={categoryId}
                onChange={(e) => setCategoryId(e.target.value)}
                options={expenseCategories.map((c) => ({ value: c.id, label: c.name }))}
              />
            </div>
            <div className="flex justify-end gap-2 pt-1">
              <Button type="button" variant="outline" size="sm" onClick={() => setMode('search')}>
                Back
              </Button>
              <Button type="submit" size="sm" disabled={createTx.isPending}>
                {createTx.isPending ? 'Saving…' : 'Add expense'}
              </Button>
            </div>
          </form>
        ) : (
          <div className="max-h-80 overflow-y-auto p-2">
            {matchingPages.length > 0 && (
              <div className="mb-2">
                <p className="px-2 py-1 text-xs font-medium text-muted-foreground">Pages</p>
                {matchingPages.map((page) => (
                  <button
                    key={page.to}
                    type="button"
                    onClick={() => {
                      navigate(page.to);
                      onClose();
                    }}
                    className="flex w-full items-center justify-between rounded-lg px-3 py-2 text-left text-sm text-foreground hover:bg-surface-2"
                  >
                    <span>{page.label}</span>
                    <ArrowRight className="h-3.5 w-3.5 text-muted-foreground" aria-hidden="true" />
                  </button>
                ))}
              </div>
            )}

            {trimmed.length >= 2 && (
              <div>
                <p className="px-2 py-1 text-xs font-medium text-muted-foreground">Transactions</p>
                {txSearch.isLoading ? (
                  <p className="px-3 py-2 text-xs text-muted-foreground">Searching…</p>
                ) : (txSearch.data ?? []).length === 0 ? (
                  <p className="px-3 py-2 text-xs text-muted-foreground">No matching transactions.</p>
                ) : (
                  (txSearch.data ?? []).slice(0, 6).map((tx) => (
                    <button
                      key={tx.id}
                      type="button"
                      onClick={() => {
                        navigate(`/transactions/${tx.id}/edit`);
                        onClose();
                      }}
                      className="flex w-full items-center justify-between rounded-lg px-3 py-2 text-left text-sm hover:bg-surface-2"
                    >
                      <span className="truncate font-medium">
                        {tx.merchant || tx.note || tx.category?.name || 'Transaction'}
                      </span>
                      <span className="ml-3 shrink-0 tabular-nums text-muted-foreground">
                        {formatCurrency(Math.abs(tx.amount), tx.currency)}
                      </span>
                    </button>
                  ))
                )}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
