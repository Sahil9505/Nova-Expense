import { clsx, type ClassValue } from 'clsx';
import { twMerge } from 'tailwind-merge';

/** Merge Tailwind classes with conflict resolution. */
export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}

const currencyFormatters = new Map<string, Intl.NumberFormat>();

function localeForCurrency(currency: string): string {
  return currency.toUpperCase() === 'INR' ? 'en-IN' : 'en-US';
}

function currencyFormatter(currency: string) {
  const code = currency.toUpperCase();
  let formatter = currencyFormatters.get(code);
  if (!formatter) {
    formatter = new Intl.NumberFormat(localeForCurrency(code), {
      style: 'currency',
      currency: code,
      maximumFractionDigits: 2,
    });
    currencyFormatters.set(code, formatter);
  }
  return formatter;
}

export function formatCurrency(amount: number, currency = 'USD') {
  return currencyFormatter(currency).format(amount);
}

export function formatPercent(value: number, fractionDigits = 1) {
  const sign = value > 0 ? '+' : '';
  return `${sign}${value.toFixed(fractionDigits)}%`;
}

export function formatCompact(value: number, currency = 'USD') {
  return new Intl.NumberFormat(localeForCurrency(currency), {
    notation: 'compact',
    maximumFractionDigits: 1,
  }).format(value);
}

/** Converts a YYYY-MM-DD local date string to an ISO-8601 UTC instant at local 00:00:00.000. */
export function localDateStartToIso(dateStr: string): string | undefined {
  const parts = dateStr.split('-').map(Number);
  if (parts.length !== 3 || parts.some((n) => !Number.isFinite(n))) return undefined;
  const [year, month, day] = parts;
  return new Date(year, month - 1, day, 0, 0, 0, 0).toISOString();
}

/** Converts a YYYY-MM-DD local date string to an ISO-8601 UTC instant at local 23:59:59.999. */
export function localDateEndToIso(dateStr: string): string | undefined {
  const parts = dateStr.split('-').map(Number);
  if (parts.length !== 3 || parts.some((n) => !Number.isFinite(n))) return undefined;
  const [year, month, day] = parts;
  return new Date(year, month - 1, day, 23, 59, 59, 999).toISOString();
}

/** Builds up-to-two-letter initials from a name, falling back to an email. */
export function getInitials(name?: string | null, fallback = ''): string {
  const source = (name ?? '').trim() || fallback;
  if (!source) return '—';
  const parts = source.split(/\s+/).filter(Boolean);
  if (parts.length >= 2) {
    return (parts[0][0] + parts[1][0]).toUpperCase();
  }
  return source.slice(0, 2).toUpperCase();
}
