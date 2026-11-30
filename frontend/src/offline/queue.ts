// File locale des mouvements saisis hors connexion (RM-21 à RM-23).
// Chaque saisie garde son clientRequestId : un renvoi ne peut pas créer de doublon côté serveur.

import { ApiError } from '../api/client';
import type { CreateMovementInput, Movement } from '../api/types';

export type QueueStatus = 'PENDING' | 'SYNCING' | 'DUPLICATE' | 'CONFLICT';

export interface QueuedMovement {
  input: CreateMovementInput;
  /** Libellés pour l'affichage hors connexion (le serveur n'est pas joignable). */
  display: { productName: string; lotNumber: string; unit: string; centerName: string };
  queuedAt: string;
  status: QueueStatus;
  errorCode?: string;
  errorDetail?: string;
  existingMovementId?: string;
}

export interface SyncReport {
  synced: number;
  duplicates: number;
  conflicts: number;
  remaining: number;
}

export interface QueueStorage {
  load(): QueuedMovement[];
  save(items: QueuedMovement[]): void;
}

export function localQueueStorage(userId: string): QueueStorage {
  const key = `mediflux.offlineQueue.${userId}`;
  return {
    load() {
      try {
        const raw = localStorage.getItem(key);
        return raw ? (JSON.parse(raw) as QueuedMovement[]) : [];
      } catch {
        return [];
      }
    },
    save(items) {
      try {
        localStorage.setItem(key, JSON.stringify(items));
      } catch {
        // Quota dépassé ou stockage bloqué : la file reste en mémoire pour la session.
      }
    },
  };
}

export function enqueue(items: QueuedMovement[], input: CreateMovementInput, display: QueuedMovement['display'],
  now = new Date()): QueuedMovement[] {
  if (items.some((i) => i.input.clientRequestId === input.clientRequestId)) return items;
  return [...items, {
    input: { ...input, recordedOffline: true, occurredAt: input.occurredAt ?? now.toISOString() },
    display,
    queuedAt: now.toISOString(),
    status: 'PENDING',
  }];
}

/**
 * Envoie les saisies en attente, une par une et dans l'ordre de saisie.
 * - succès (ou renvoi idempotent) : retirée de la file ;
 * - doublon probable : marquée DUPLICATE, l'utilisateur confirme ou abandonne ;
 * - règle métier refusée (stock insuffisant, lot expiré…) : marquée CONFLICT, jamais appliquée ;
 * - réseau indisponible : on s'arrête, la saisie reste PENDING.
 */
export async function syncQueue(items: QueuedMovement[],
  send: (input: CreateMovementInput) => Promise<Movement>): Promise<{ items: QueuedMovement[]; report: SyncReport }> {
  const result: QueuedMovement[] = [];
  const report: SyncReport = { synced: 0, duplicates: 0, conflicts: 0, remaining: 0 };
  let networkDown = false;

  for (const item of items) {
    if (networkDown || item.status === 'DUPLICATE' || item.status === 'CONFLICT') {
      result.push(item);
      continue;
    }
    try {
      await send(item.input);
      report.synced += 1;
    } catch (e) {
      if (e instanceof ApiError && e.isNetwork) {
        networkDown = true;
        result.push({ ...item, status: 'PENDING' });
      } else if (e instanceof ApiError && e.code === 'POSSIBLE_DUPLICATE') {
        report.duplicates += 1;
        result.push({ ...item, status: 'DUPLICATE', errorCode: e.code, errorDetail: e.message,
          existingMovementId: typeof e.body.existingMovementId === 'string' ? e.body.existingMovementId : undefined });
      } else if (e instanceof ApiError && e.status === 401) {
        // Session expirée : on garde la saisie pour la prochaine connexion.
        networkDown = true;
        result.push({ ...item, status: 'PENDING' });
      } else {
        report.conflicts += 1;
        const err = e instanceof ApiError ? e : new ApiError(500, 'INTERNAL_ERROR', String(e));
        result.push({ ...item, status: 'CONFLICT', errorCode: err.code, errorDetail: err.message });
      }
    }
  }
  report.remaining = result.length;
  return { items: result, report };
}
