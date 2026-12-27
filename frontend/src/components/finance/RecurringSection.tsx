import { useState } from 'react';
import { CalendarClock, Check, Plus, SkipForward, Trash2 } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Input } from '@/components/ui/input';
import { Select } from '@/components/ui/select';
import { useToast } from '@/components/ui/toast';
import { useAccounts } from '@/hooks/useAccounts';
import { useCategories } from '@/hooks/useCategories';
import {
  useConfirmRecurring,
  useCreateRecurring,
  useDeleteRecurring,
  useRecurring,
  useSkipRecurring,
} from '@/hooks/useRecurring';
import { cn, formatCurrency } from '@/lib/utils';
import type { RecurringFrequency } from '@/types';

export function RecurringSection() {
  const { toast } = useToast();
  const recurring = useRecurring();
  const accounts = useAccounts();
  const categories = useCategories();
  const createMutation = useCreateRecurring();
  const confirmMutation = useConfirmRecurring();
  const skipMutation = useSkipRecurring();
  const deleteMutation = useDeleteRecurring();

  const [dialogOpen, setDialogOpen] = useState(false);
  const [type, setType] = useState<'EXPENSE' | 'INCOME'>('EXPENSE');
  const [merchant, setMerchant] = useState('');
  const [amount, setAmount] = useState('');
  const [accountId, setAccountId] = useState('');
  const [categoryId, setCategoryId] = useState('');
  const [frequency, setFrequency] = useState<RecurringFrequency>('MONTHLY');
  const [nextDueDate, setNextDueDate] = useState(() => new Date().toISOString().slice(0, 10));

  const matchingCategories = (categories.data ?? []).filter((c) => c.type === type);
  const activeAccounts = (accounts.data ?? []).filter((a) => a.active);

  const openDialog = () => {
    if (!accountId && activeAccounts.length > 0) setAccountId(activeAccounts[0].id);
    if (!categoryId && matchingCategories.length > 0) setCategoryId(matchingCategories[0].id);
    setDialogOpen(true);
  };

  const handleCreate = async (e: React.FormEvent) => {
    e.preventDefault();
    const numeric = Number(amount);
    if (!Number.isFinite(numeric) || numeric <= 0 || !accountId || !categoryId) {
      toast({ title: 'Fill in amount, account, and category', tone: 'warning' });
      return;
    }
    try {
      await createMutation.mutateAsync({
        type,
        amount: numeric,
        accountId,
        categoryId,
        merchant: merchant.trim() || undefined,
        frequency,
        nextDueDate,
      });
      toast({ title: 'Recurring item added', tone: 'success' });
      setMerchant('');
      setAmount('');
      setDialogOpen(false);
    } catch {
      toast({ title: 'Could not save recurring item', tone: 'danger' });
    }
  };

  const handleConfirm = async (id: string) => {
    try {
      await confirmMutation.mutateAsync(id);
      toast({ title: 'Transaction posted', tone: 'success' });
    } catch {
      toast({ title: 'Could not post occurrence', tone: 'danger' });
    }
  };

  const handleSkip = async (id: string) => {
    try {
      await skipMutation.mutateAsync(id);
      toast({ title: 'Occurrence skipped', tone: 'default' });
    } catch {
      toast({ title: 'Could not skip occurrence', tone: 'danger' });
    }
  };

  const handleDelete = async (id: string) => {
    try {
      await deleteMutation.mutateAsync(id);
      toast({ title: 'Recurring rule removed', tone: 'default' });
    } catch {
      toast({ title: 'Could not remove rule', tone: 'danger' });
    }
  };

  const items = recurring.data ?? [];

  return (
    <section aria-label="Recurring transactions" className="rounded-xl border border-border bg-surface p-5">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div className="flex items-center gap-2">
          <CalendarClock className="h-4 w-4 text-primary-text" aria-hidden="true" />
          <h3 className="text-base font-semibold">Recurring bills & income</h3>
        </div>
        <Button variant="outline" size="sm" onClick={openDialog}>
          <Plus className="h-3.5 w-3.5" aria-hidden="true" />
          Add recurring
        </Button>
      </div>

      {items.length === 0 ? (
        <p className="mt-3 text-sm text-muted-foreground">
          Track rent, subscriptions, or salary so you can confirm or skip them each cycle.
        </p>
      ) : (
        <ul className="mt-4 divide-y divide-border border-t border-border">
          {items.map((item) => (
            <li key={item.id} className="flex flex-wrap items-center justify-between gap-3 py-3">
              <div className="min-w-0">
                <p className="truncate text-sm font-medium">
                  {item.merchant || item.categoryName}
                </p>
                <p className="text-xs text-muted-foreground">
                  {item.frequency.toLowerCase()} · Due {item.nextDueDate} · {item.accountName}
                </p>
              </div>
              <div className="flex items-center gap-2">
                <span
                  className={cn(
                    'mr-2 text-sm font-semibold tabular-nums',
                    item.type === 'INCOME' ? 'text-primary-text' : 'text-foreground',
                  )}
                >
                  {item.type === 'INCOME' ? '+' : '-'}
                  {formatCurrency(item.amount, item.currency)}
                </span>
                <Button
                  type="button"
                  size="sm"
                  variant="primary"
                  onClick={() => handleConfirm(item.id)}
                  disabled={confirmMutation.isPending}
                >
                  <Check className="h-3.5 w-3.5" aria-hidden="true" />
                  Confirm
                </Button>
                <Button
                  type="button"
                  size="sm"
                  variant="outline"
                  onClick={() => handleSkip(item.id)}
                  disabled={skipMutation.isPending}
                >
                  <SkipForward className="h-3.5 w-3.5" aria-hidden="true" />
                  Skip
                </Button>
                <Button
                  type="button"
                  size="icon"
                  variant="ghost"
                  aria-label="Remove recurring rule"
                  onClick={() => handleDelete(item.id)}
                  className="h-8 w-8 text-muted-foreground hover:text-danger"
                >
                  <Trash2 className="h-3.5 w-3.5" aria-hidden="true" />
                </Button>
              </div>
            </li>
          ))}
        </ul>
      )}

      <Dialog
        open={dialogOpen}
        onClose={() => setDialogOpen(false)}
        title="New recurring transaction"
        description="Confirm or skip each occurrence when it is due."
      >
        <form onSubmit={handleCreate} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <Select
              label="Type"
              value={type}
              onChange={(e) => {
                const next = e.target.value as 'EXPENSE' | 'INCOME';
                setType(next);
                const firstCat = (categories.data ?? []).find((c) => c.type === next);
                if (firstCat) setCategoryId(firstCat.id);
              }}
              options={[
                { value: 'EXPENSE', label: 'Expense' },
                { value: 'INCOME', label: 'Income' },
              ]}
            />
            <Select
              label="Frequency"
              value={frequency}
              onChange={(e) => setFrequency(e.target.value as RecurringFrequency)}
              options={[
                { value: 'WEEKLY', label: 'Weekly' },
                { value: 'MONTHLY', label: 'Monthly' },
                { value: 'YEARLY', label: 'Yearly' },
              ]}
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="mb-1 block text-sm font-medium">Amount</label>
              <Input
                type="number"
                step="0.01"
                min="0.01"
                value={amount}
                onChange={(e) => setAmount(e.target.value)}
                required
              />
            </div>
            <div>
              <label className="mb-1 block text-sm font-medium">Next due date</label>
              <Input
                type="date"
                value={nextDueDate}
                onChange={(e) => setNextDueDate(e.target.value)}
                required
              />
            </div>
          </div>

          <div>
            <label className="mb-1 block text-sm font-medium">Merchant / Label</label>
            <Input
              type="text"
              placeholder="Rent, Netflix, Salary…"
              value={merchant}
              onChange={(e) => setMerchant(e.target.value)}
            />
          </div>

          <div className="grid grid-cols-2 gap-3">
            <Select
              label="Account"
              value={accountId}
              onChange={(e) => setAccountId(e.target.value)}
              options={activeAccounts.map((a) => ({ value: a.id, label: a.name }))}
            />
            <Select
              label="Category"
              value={categoryId}
              onChange={(e) => setCategoryId(e.target.value)}
              options={matchingCategories.map((c) => ({ value: c.id, label: c.name }))}
            />
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <Button type="button" variant="outline" onClick={() => setDialogOpen(false)}>
              Cancel
            </Button>
            <Button type="submit" disabled={createMutation.isPending}>
              {createMutation.isPending ? 'Saving…' : 'Save'}
            </Button>
          </div>
        </form>
      </Dialog>
    </section>
  );
}
