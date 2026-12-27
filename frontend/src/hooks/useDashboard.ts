import { useQuery } from '@tanstack/react-query';
import { dashboardApi } from '@/lib/api';
import type { DashboardSummary, SafeToSpend } from '@/types';

/** Loads the backend-computed dashboard summary for the authenticated user. */
export function useDashboardSummary() {
  return useQuery<DashboardSummary>({
    queryKey: ['dashboard', 'summary'],
    queryFn: () => dashboardApi.summary(),
  });
}

export function useSafeToSpend() {
  return useQuery<SafeToSpend>({
    queryKey: ['dashboard', 'safe-to-spend'],
    queryFn: () => dashboardApi.safeToSpend(),
  });
}
