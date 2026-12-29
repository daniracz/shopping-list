import Dexie, { type EntityTable } from 'dexie'

// Local-first store: the UI reads/writes here; the sync engine reconciles with the server.

export interface ShoppingList {
  id: string // client-generated UUID
  householdId: string
  name: string
  deleted: boolean
  version: number // server change version; 0 = not yet synced
}

export interface Item {
  id: string // client-generated UUID
  listId: string
  name: string
  quantity?: string
  note?: string
  done: boolean
  addedBy: string
  doneBy?: string
  deleted: boolean
  version: number
  createdAt: string
}

/** A pending change made locally, pushed to the server when online. */
export interface OutboxOp {
  seq?: number
  opId: string // idempotency key, so retries are safe
  entity: 'list' | 'item'
  entityId: string
  type: 'upsert' | 'delete'
  payload: Record<string, unknown>
  createdAt: string
}

export interface Meta {
  key: string
  value: unknown
}

export const db = new Dexie('shopping-list') as Dexie & {
  lists: EntityTable<ShoppingList, 'id'>
  items: EntityTable<Item, 'id'>
  outbox: EntityTable<OutboxOp, 'seq'>
  meta: EntityTable<Meta, 'key'>
}

db.version(1).stores({
  lists: 'id, householdId',
  items: 'id, listId, [listId+done]',
  outbox: '++seq, opId',
  meta: 'key', // e.g. lastSyncedVersion per household
})
