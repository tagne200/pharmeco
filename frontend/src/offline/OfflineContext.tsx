import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { useQueryClient } from '@tanstack/react-query';
import { apiWithReplay } from '../api/client';
import type { CreateMovementInput, Movement } from '../api/types';
import { useAuth } from '../auth/AuthContext';
import { enqueue, localQueueStorage, syncQueue, type QueuedMovement, type SyncReport } from './queue';

interface OfflineState {
  online: boolean;
  queue: QueuedMovement[];
  syncing: boolean;
  lastReport: SyncReport | null;
  add: (input: CreateMovementInput, display: QueuedMovement['display']) => void;
  sync: () => Promise<void>;
  confirmDuplicate: (clientRequestId: string) => Promise<void>;
  discard: (clientRequestId: string) => void;
}

const OfflineContext = createContext<OfflineState | null>(null);

function useOnline(): boolean {
  const [online, setOnline] = useState(() => (typeof navigator === 'undefined' ? true : navigator.onLine));
  useEffect(() => {
    const up = () => setOnline(true);
    const down = () => setOnline(false);
    window.addEventListener('online', up);
    window.addEventListener('offline', down);
    return () => {
      window.removeEventListener('online', up);
      window.removeEventListener('offline', down);
    };
  }, []);
  return online;
}

const send = (input: CreateMovementInput) =>
  apiWithReplay<Movement>('/api/movements', input).then((r) => r.data);

export function OfflineProvider({ children }: { children: ReactNode }) {
  const { user } = useAuth();
  const online = useOnline();
  const queryClient = useQueryClient();
  const storage = useMemo(() => (user ? localQueueStorage(user.id) : null), [user]);
  const [queue, setQueue] = useState<QueuedMovement[]>([]);
  const [syncing, setSyncing] = useState(false);
  const [lastReport, setLastReport] = useState<SyncReport | null>(null);
  const syncingRef = useRef(false);

  useEffect(() => {
    setQueue(storage ? storage.load() : []);
  }, [storage]);

  const persist = useCallback((items: QueuedMovement[]) => {
    setQueue(items);
    storage?.save(items);
  }, [storage]);

  const add = useCallback((input: CreateMovementInput, display: QueuedMovement['display']) => {
    persist(enqueue(storage?.load() ?? [], input, display));
  }, [persist, storage]);

  const sync = useCallback(async () => {
    if (!storage || syncingRef.current) return;
    const current = storage.load();
    if (!current.some((i) => i.status === 'PENDING')) return;
    syncingRef.current = true;
    setSyncing(true);
    try {
      const { items, report } = await syncQueue(current, send);
      persist(items);
      setLastReport(report);
      if (report.synced > 0) await queryClient.invalidateQueries();
    } finally {
      syncingRef.current = false;
      setSyncing(false);
    }
  }, [storage, persist, queryClient]);

  const confirmDuplicate = useCallback(async (clientRequestId: string) => {
    if (!storage) return;
    const items = storage.load().map((i) => i.input.clientRequestId === clientRequestId
      ? { ...i, status: 'PENDING' as const, input: { ...i.input, confirmDuplicate: true } } : i);
    persist(items);
    await sync();
  }, [storage, persist, sync]);

  const discard = useCallback((clientRequestId: string) => {
    if (!storage) return;
    persist(storage.load().filter((i) => i.input.clientRequestId !== clientRequestId));
  }, [storage, persist]);

  // Synchronisation automatique au retour du réseau et à la connexion.
  useEffect(() => {
    if (online && user) void sync();
  }, [online, user, sync]);

  const value = useMemo(() => ({ online, queue, syncing, lastReport, add, sync, confirmDuplicate, discard }),
    [online, queue, syncing, lastReport, add, sync, confirmDuplicate, discard]);
  return <OfflineContext.Provider value={value}>{children}</OfflineContext.Provider>;
}

export function useOffline(): OfflineState {
  const ctx = useContext(OfflineContext);
  if (!ctx) throw new Error('useOffline must be used inside OfflineProvider');
  return ctx;
}
