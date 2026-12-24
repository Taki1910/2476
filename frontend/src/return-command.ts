import type { VoidStatus } from './api'

export const returnCommandStorageKey = (accountId: string) => `shoe-commerce:return-commands:${accountId}`

type SavedCommand = { key: string; orderId: string; action: string; returnId?: string }
type Commands = Record<string, SavedCommand>

export class ReturnCommandStorageError extends Error {}

function read(accountId: string): Commands {
  try { return JSON.parse(sessionStorage.getItem(returnCommandStorageKey(accountId)) ?? '{}') as Commands }
  catch { throw new ReturnCommandStorageError() }
}

function write(accountId: string, commands: Commands) {
  try { sessionStorage.setItem(returnCommandStorageKey(accountId), JSON.stringify(commands)) }
  catch { throw new ReturnCommandStorageError() }
}

export function pendingRefunds(accountId: string, orderId: string): SavedCommand[] {
  try {
    return Object.values(read(accountId)).filter(command => command.orderId === orderId
      && (command.action === 'refund' || command.action === 'retry-refund'))
  } catch { return [] }
}

export function refundActions(returnId: string, status: VoidStatus | null, pending: SavedCommand[]) {
  if (status === null) return ['refund'] as const
  if (status === 'FAILED_RETRYABLE') return ['retry-refund'] as const
  if (status === 'PROCESSING') return (['refund', 'retry-refund'] as const).filter(action =>
    pending.some(entry => entry.action === action && entry.returnId === returnId))
  return []
}

export async function submitReturnCommand<T>(accountId: string, orderId: string, action: string, returnId: string | undefined,
  payload: unknown, submit: (key: string) => Promise<T>, pending?: (result: T) => boolean,
  isCurrent?: () => boolean): Promise<T> {
  let fingerprint: string
  try {
    const message = new TextEncoder().encode(JSON.stringify([orderId, action, returnId, payload]))
    const digest = await crypto.subtle.digest('SHA-256', message)
    fingerprint = Array.from(new Uint8Array(digest), byte => byte.toString(16).padStart(2, '0')).join('')
  } catch { throw new ReturnCommandStorageError() }

  if (isCurrent && !isCurrent()) throw new Error('Return command session changed')

  const commands = read(accountId)
  const command = commands[fingerprint] ?? { key: crypto.randomUUID(), orderId, action, returnId }
  write(accountId, { ...commands, [fingerprint]: command })
  const result = await submit(command.key)
  if (!pending?.(result)) {
    // Acknowledged effects must still be shown if storage becomes unavailable afterwards.
    try {
      const observed = read(accountId)
      if (observed[fingerprint]?.key === command.key) {
        delete observed[fingerprint]
        write(accountId, observed)
      }
    } catch { /* A retained key can safely replay the acknowledged command. */ }
  }
  return result
}
