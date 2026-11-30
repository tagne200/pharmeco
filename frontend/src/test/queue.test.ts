import { ApiError } from '../api/client';
import type { CreateMovementInput, Movement } from '../api/types';
import { enqueue, syncQueue, type QueuedMovement } from '../offline/queue';

const display = { productName: 'Produit', lotNumber: 'L1', unit: 'u', centerName: 'Centre' };

function input(id: string, quantity = 5): CreateMovementInput {
  return { clientRequestId: id, centerId: 'c', productId: 'p', lotId: 'l', type: 'OUT', quantity };
}

describe('file hors connexion', () => {
  it('marque les saisies comme hors connexion et ignore un même identifiant', () => {
    let q: QueuedMovement[] = [];
    q = enqueue(q, input('a'), display, new Date('2026-11-30T10:00:00Z'));
    q = enqueue(q, input('a'), display);
    expect(q).toHaveLength(1);
    expect(q[0].input.recordedOffline).toBe(true);
    expect(q[0].input.occurredAt).toBe('2026-11-30T10:00:00.000Z');
    expect(q[0].status).toBe('PENDING');
  });

  it('retire les saisies acceptées, isole doublons et conflits sans les appliquer', async () => {
    const q = ['ok', 'dup', 'stock'].reduce<QueuedMovement[]>((acc, id) => enqueue(acc, input(id), display), []);
    const send = vi.fn(async (i: CreateMovementInput): Promise<Movement> => {
      if (i.clientRequestId === 'dup') throw new ApiError(409, 'POSSIBLE_DUPLICATE', 'dup', { existingMovementId: 'm1' });
      if (i.clientRequestId === 'stock') throw new ApiError(422, 'INSUFFICIENT_STOCK', 'no', { available: 2 });
      return {} as Movement;
    });
    const { items, report } = await syncQueue(q, send);
    expect(report).toEqual({ synced: 1, duplicates: 1, conflicts: 1, remaining: 2 });
    expect(items.map((i) => [i.input.clientRequestId, i.status])).toEqual([['dup', 'DUPLICATE'], ['stock', 'CONFLICT']]);
    expect(items[0].existingMovementId).toBe('m1');
  });

  it('s’arrête dès que le réseau tombe et conserve l’ordre des saisies', async () => {
    const q = ['a', 'b', 'c'].reduce<QueuedMovement[]>((acc, id) => enqueue(acc, input(id), display), []);
    const send = vi.fn(async (i: CreateMovementInput): Promise<Movement> => {
      if (i.clientRequestId === 'b') throw new ApiError(0, 'NETWORK_ERROR', 'down');
      return {} as Movement;
    });
    const { items, report } = await syncQueue(q, send);
    expect(send).toHaveBeenCalledTimes(2);
    expect(report.synced).toBe(1);
    expect(items.map((i) => i.input.clientRequestId)).toEqual(['b', 'c']);
    expect(items.every((i) => i.status === 'PENDING')).toBe(true);
  });

  it('ne renvoie pas une saisie en doublon tant que l’utilisateur n’a pas décidé', async () => {
    const q: QueuedMovement[] = [{ ...enqueue([], input('d'), display)[0], status: 'DUPLICATE' }];
    const send = vi.fn();
    const { items } = await syncQueue(q, send);
    expect(send).not.toHaveBeenCalled();
    expect(items[0].status).toBe('DUPLICATE');
  });
});
