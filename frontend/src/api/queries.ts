import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from './client';
import type {
  AdminUser, Alert, Anomaly, AuditEntry, Center, CenterSummary, Dashboard, District, Movement, MovementType, Page,
  Product, ProductDetail, ProductStock, RequestDetail, RequestStatus, RequestSummary, Settings,
} from './types';

function qs(params: Record<string, string | number | undefined | null>): string {
  const s = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== '') s.set(k, String(v));
  });
  const str = s.toString();
  return str ? `?${str}` : '';
}

export const useDashboard = (centerId?: string) =>
  useQuery({ queryKey: ['dashboard', centerId ?? null], queryFn: () => api<Dashboard>(`/api/dashboard${qs({ centerId })}`) });

export const useCenters = () =>
  useQuery({ queryKey: ['centers'], queryFn: () => api<CenterSummary[]>('/api/centers') });

export const useCenter = (id: string) =>
  useQuery({ queryKey: ['center', id], queryFn: () => api<Center>(`/api/centers/${id}`) });

export const useCenterStock = (id: string) =>
  useQuery({ queryKey: ['stock', id], queryFn: () => api<ProductStock[]>(`/api/centers/${id}/stock`) });

export const useProductDetail = (centerId: string, productId: string, enabled = true) =>
  useQuery({
    queryKey: ['product', centerId, productId],
    queryFn: () => api<ProductDetail>(`/api/centers/${centerId}/products/${productId}`),
    enabled,
  });

export const useProducts = () =>
  useQuery({ queryKey: ['products'], queryFn: () => api<Product[]>('/api/products'), staleTime: 5 * 60_000 });

export const useDistricts = () =>
  useQuery({ queryKey: ['districts'], queryFn: () => api<District[]>('/api/districts'), staleTime: 5 * 60_000 });

export interface MovementFilters {
  centerId?: string;
  productId?: string;
  type?: MovementType | '';
  from?: string;
  to?: string;
  page?: number;
  size?: number;
}

export const useMovements = (f: MovementFilters) =>
  useQuery({
    queryKey: ['movements', f],
    queryFn: () => api<Page<Movement>>(`/api/movements${qs({ ...f })}`),
    placeholderData: (prev) => prev,
  });

export const useAlerts = (centerId?: string) =>
  useQuery({ queryKey: ['alerts', centerId ?? null], queryFn: () => api<Alert[]>(`/api/alerts${qs({ centerId })}`) });

export interface RequestFilters {
  status?: RequestStatus | '';
  centerId?: string;
  from?: string;
  to?: string;
}

export const useRequests = (f: RequestFilters) =>
  useQuery({ queryKey: ['requests', f], queryFn: () => api<RequestSummary[]>(`/api/replenishments${qs({ ...f })}`) });

export const useRequest = (id: string) =>
  useQuery({ queryKey: ['request', id], queryFn: () => api<RequestDetail>(`/api/replenishments/${id}`) });

export const useAnomalies = (centerId?: string, status?: 'OPEN' | 'RESOLVED') =>
  useQuery({
    queryKey: ['anomalies', centerId ?? null, status ?? null],
    queryFn: () => api<Anomaly[]>(`/api/anomalies${qs({ centerId, status })}`),
  });

export const useSettings = () =>
  useQuery({ queryKey: ['settings'], queryFn: () => api<Settings>('/api/settings') });

export const useAdminUsers = () =>
  useQuery({ queryKey: ['admin', 'users'], queryFn: () => api<AdminUser[]>('/api/admin/users') });

export const useAdminCenters = () =>
  useQuery({ queryKey: ['admin', 'centers'], queryFn: () => api<Center[]>('/api/admin/centers') });

export const useAdminDistricts = () =>
  useQuery({ queryKey: ['admin', 'districts'], queryFn: () => api<District[]>('/api/admin/districts') });

export const useAudit = (page: number) =>
  useQuery({
    queryKey: ['admin', 'audit', page],
    queryFn: () => api<Page<AuditEntry>>(`/api/admin/audit${qs({ page, size: 25 })}`),
    placeholderData: (prev) => prev,
  });

/** Mutation générique qui rafraîchit toutes les données affichées après succès. */
export function useApiMutation<TBody, TResult>(fn: (body: TBody) => Promise<TResult>) {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: fn,
    onSuccess: () => queryClient.invalidateQueries(),
  });
}
