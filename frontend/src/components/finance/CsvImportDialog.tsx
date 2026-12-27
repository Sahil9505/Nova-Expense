import { useMemo, useState } from 'react';
import { useMutation, useQueryClient } from '@tanstack/react-query';
import { Upload } from 'lucide-react';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import { Dialog } from '@/components/ui/dialog';
import { Select } from '@/components/ui/select';
import { useToast } from '@/components/ui/toast';
import { useAccounts } from '@/hooks/useAccounts';
import { useCategories } from '@/hooks/useCategories';
import { transactionsApi } from '@/lib/api';
import { formatCurrency } from '@/lib/utils';
import type { Transaction } from '@/types';

interface CsvImportDialogProps {
  open: boolean;
  onClose: () => void;
  existingTransactions: Transaction[];
}

function parseCsv(text: string): string[][] {
  const rows: string[][] = [];
  let row: string[] = [];
  let cell = '';
  let inQuotes = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === '"' && text[i + 1] === '"') {
        cell += '"';
        i++;
      } else if (ch === '"') {
        inQuotes = false;
      } else {
        cell += ch;
      }
    } else if (ch === '"') {
      inQuotes = true;
    } else if (ch === ',') {
      row.push(cell.trim());
      cell = '';
    } else if (ch === '\n' || ch === '\r') {
      if (ch === '\r' && text[i + 1] === '\n') i++;
      row.push(cell.trim());
      if (row.some((c) => c.length > 0)) rows.push(row);
      row = [];
      cell = '';
    } else {
      cell += ch;
    }
  }
  row.push(cell.trim());
  if (row.some((c) => c.length > 0)) rows.push(row);
  return rows;
}

export function CsvImportDialog({ open, onClose, existingTransactions }: CsvImportDialogProps) {
  const { toast } = useToast();
  const queryClient = useQueryClient();
  const accounts = useAccounts();
  const categories = useCategories();

  const [headers, setHeaders] = useState<string[]>([]);
  const [rows, setRows] = useState<string[][]>([]);
  const [dateCol, setDateCol] = useState('0');
  const [amountCol, setAmountCol] = useState('1');
  const [merchantCol, setMerchantCol] = useState('2');
  const [accountId, setAccountId] = useState('');
  const [expenseCategoryId, setExpenseCategoryId] = useState('');
  const [incomeCategoryId, setIncomeCategoryId] = useState('');
  const [excluded, setExcluded] = useState<Set<number>>(new Set());

  const importMutation = useMutation({
    mutationFn: transactionsApi.importBatch,
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['transactions'] });
      queryClient.invalidateQueries({ queryKey: ['accounts'] });
      queryClient.invalidateQueries({ queryKey: ['dashboard'] });
      queryClient.invalidateQueries({ queryKey: ['budgets'] });
    },
  });

  const activeAccounts = (accounts.data ?? []).filter((a) => a.active);
  const expenseCategories = (categories.data ?? []).filter((c) => c.type === 'EXPENSE');
  const incomeCategories = (categories.data ?? []).filter((c) => c.type === 'INCOME');

  const handleFile = async (file: File | undefined) => {
    if (!file) return;
    const text = await file.text();
    const parsed = parseCsv(text);
    if (parsed.length < 2) {
      toast({ title: 'CSV must have a header row and at least one data row', tone: 'warning' });
      return;
    }
    const hdr = parsed[0];
    setHeaders(hdr);
    setRows(parsed.slice(1));
    setExcluded(new Set());

    // Best-effort auto-mapping
    const findIdx = (patterns: string[]) => {
      const i = hdr.findIndex((h) => patterns.some((p) => h.toLowerCase().includes(p)));
      return i >= 0 ? String(i) : '0';
    };
    setDateCol(findIdx(['date', 'time']));
    setAmountCol(findIdx(['amount', 'value', 'total']));
    setMerchantCol(findIdx(['merchant', 'desc', 'narration', 'payee', 'note']));

    if (!accountId && activeAccounts.length > 0) setAccountId(activeAccounts[0].id);
    if (!expenseCategoryId && expenseCategories.length > 0) setExpenseCategoryId(expenseCategories[0].id);
    if (!incomeCategoryId && incomeCategories.length > 0) setIncomeCategoryId(incomeCategories[0].id);
  };

  const previewRows = useMemo(() => {
    const dIdx = Number(dateCol);
    const aIdx = Number(amountCol);
    const mIdx = Number(merchantCol);

    return rows.map((r, index) => {
      const rawDate = r[dIdx] ?? '';
      const rawAmount = Number((r[aIdx] ?? '').replace(/[^0-9.-]/g, ''));
      const merchant = r[mIdx] ?? '';
      const isIncome = rawAmount > 0 && (r[aIdx] ?? '').trim().startsWith('+');
      const absAmount = Math.abs(rawAmount);
      const parsedDate = rawDate ? new Date(rawDate) : null;
      const validDate = parsedDate && !Number.isNaN(parsedDate.getTime()) ? parsedDate : null;

      const dateDay = validDate ? validDate.toISOString().slice(0, 10) : '';
      const isDuplicate = existingTransactions.some((tx) => {
        const txDay = tx.occurredAt.slice(0, 10);
        const sameAmount = Math.abs(tx.amount - absAmount) < 0.01;
        const sameDate = dateDay && txDay === dateDay;
        const sameMerchant =
          !merchant ||
          (tx.merchant ?? '').toLowerCase() === merchant.toLowerCase();
        return sameAmount && sameDate && sameMerchant;
      });

      return {
        index,
        rawDate,
        validDate,
        type: (isIncome ? 'INCOME' : 'EXPENSE') as 'INCOME' | 'EXPENSE',
        amount: absAmount,
        merchant,
        isDuplicate,
        valid: Number.isFinite(absAmount) && absAmount > 0,
      };
    });
  }, [rows, dateCol, amountCol, merchantCol, existingTransactions]);

  const handleImport = async () => {
    if (!accountId || !expenseCategoryId) {
      toast({ title: 'Select an account and default category', tone: 'warning' });
      return;
    }
    const items = previewRows
      .filter((r) => r.valid && !excluded.has(r.index))
      .map((r) => ({
        type: r.type,
        amount: r.amount,
        categoryId: r.type === 'INCOME' && incomeCategoryId ? incomeCategoryId : expenseCategoryId,
        merchant: r.merchant || undefined,
        occurredAt: r.validDate ? r.validDate.toISOString() : undefined,
      }));

    if (items.length === 0) {
      toast({ title: 'No valid rows selected to import', tone: 'warning' });
      return;
    }

    try {
      const res = await importMutation.mutateAsync({ accountId, items });
      toast({ title: `${res.importedCount} transactions imported`, tone: 'success' });
      setHeaders([]);
      setRows([]);
      onClose();
    } catch {
      toast({ title: 'CSV import failed', tone: 'danger' });
    }
  };

  const columnOptions = headers.map((h, i) => ({ value: String(i), label: h || `Column ${i + 1}` }));

  return (
    <Dialog
      open={open}
      onClose={onClose}
      title="Import transactions from CSV"
      description="Upload a CSV, map columns, review likely duplicates, then import."
      className="sm:max-w-2xl"
    >
      <div className="space-y-4">
        <label className="flex cursor-pointer items-center justify-center gap-2 rounded-xl border border-dashed border-border bg-background px-4 py-6 text-sm font-medium text-foreground hover:bg-surface-2">
          <Upload className="h-4 w-4 text-primary-text" aria-hidden="true" />
          <span>{headers.length > 0 ? 'Choose another CSV file' : 'Select a CSV file'}</span>
          <input
            type="file"
            accept=".csv,text/csv"
            className="sr-only"
            onChange={(e) => void handleFile(e.target.files?.[0])}
          />
        </label>

        {headers.length > 0 && (
          <>
            <div className="grid grid-cols-1 gap-3 sm:grid-cols-3">
              <Select
                label="Date column"
                value={dateCol}
                onChange={(e) => setDateCol(e.target.value)}
                options={columnOptions}
              />
              <Select
                label="Amount column"
                value={amountCol}
                onChange={(e) => setAmountCol(e.target.value)}
                options={columnOptions}
              />
              <Select
                label="Merchant column"
                value={merchantCol}
                onChange={(e) => setMerchantCol(e.target.value)}
                options={columnOptions}
              />
            </div>

            <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
              <Select
                label="Target account"
                value={accountId}
                onChange={(e) => setAccountId(e.target.value)}
                options={activeAccounts.map((a) => ({ value: a.id, label: a.name }))}
              />
              <Select
                label="Default expense category"
                value={expenseCategoryId}
                onChange={(e) => setExpenseCategoryId(e.target.value)}
                options={expenseCategories.map((c) => ({ value: c.id, label: c.name }))}
              />
            </div>

            <div className="max-h-56 overflow-y-auto rounded-lg border border-border">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-border bg-surface-2 text-muted-foreground">
                  <tr>
                    <th className="p-2">Include</th>
                    <th className="p-2">Date</th>
                    <th className="p-2">Merchant</th>
                    <th className="p-2 text-right">Amount</th>
                    <th className="p-2">Status</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-border">
                  {previewRows.slice(0, 50).map((row) => (
                    <tr key={row.index} className="rounded-none">
                      <td className="p-2">
                        <input
                          type="checkbox"
                          checked={!excluded.has(row.index) && row.valid}
                          disabled={!row.valid}
                          onChange={(e) => {
                            const next = new Set(excluded);
                            if (e.target.checked) next.delete(row.index);
                            else next.add(row.index);
                            setExcluded(next);
                          }}
                        />
                      </td>
                      <td className="p-2 text-muted-foreground">{row.rawDate || '—'}</td>
                      <td className="p-2 font-medium">{row.merchant || '—'}</td>
                      <td className="p-2 text-right tabular-nums">
                        {row.valid ? formatCurrency(row.amount) : 'Invalid'}
                      </td>
                      <td className="p-2">
                        {row.isDuplicate ? (
                          <Badge variant="warning">Likely duplicate</Badge>
                        ) : row.valid ? (
                          <Badge variant="primary">Ready</Badge>
                        ) : (
                          <Badge variant="danger">Invalid</Badge>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="flex justify-end gap-2">
              <Button type="button" variant="outline" onClick={onClose}>
                Cancel
              </Button>
              <Button
                type="button"
                onClick={handleImport}
                disabled={importMutation.isPending}
              >
                {importMutation.isPending ? 'Importing…' : 'Import selected'}
              </Button>
            </div>
          </>
        )}
      </div>
    </Dialog>
  );
}
