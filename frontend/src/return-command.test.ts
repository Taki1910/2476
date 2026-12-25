import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { pendingRefunds, returnCommandStorageKey, ReturnCommandStorageError, submitReturnCommand } from './return-command'

describe('persistent return commands', () => {
  let storage: Map<string, string>
  beforeEach(() => {
    storage = new Map()
    vi.stubGlobal('sessionStorage', { getItem: (key: string) => storage.get(key) ?? null,
      setItem: (key: string, body: string) => storage.set(key, body) })
  })
  afterEach(() => vi.unstubAllGlobals())

  it('replays an ambiguous create using its own key after another command', async () => {
    const reason = 'private fixture reason'
    const create = vi.fn<(key: string) => Promise<string>>().mockRejectedValueOnce(new Error('response lost')).mockResolvedValue('return')
    const other = vi.fn(async () => 'cancelled')
    await expect(submitReturnCommand('owner', 'order', 'create', undefined, { reason }, create)).rejects.toThrow('response lost')
    expect(storage.get(returnCommandStorageKey('owner'))).not.toContain(reason)
    await submitReturnCommand('owner', 'order', 'cancel', 'other-return', undefined, other)
    expect(await submitReturnCommand('owner', 'order', 'create', undefined, { reason }, create)).toBe('return')
    expect(create.mock.calls[0]?.[0]).toBe(create.mock.calls[1]?.[0])
    expect(storage.get(returnCommandStorageKey('owner'))).toBe('{}')
  })

  it('restores only the processing refund of the current account and order', async () => {
    const refund = vi.fn<(key: string) => Promise<string>>().mockResolvedValueOnce('PROCESSING').mockResolvedValue('SUCCEEDED')
    const submit = () => submitReturnCommand('ops', 'order', 'retry-refund', 'return', undefined, refund, result => result === 'PROCESSING')
    await submit()
    expect(pendingRefunds('ops', 'order')).toEqual([{ key: refund.mock.calls[0]?.[0], orderId: 'order', action: 'retry-refund', returnId: 'return' }])
    expect(pendingRefunds('other', 'order')).toEqual([])
    expect(pendingRefunds('ops', 'other-order')).toEqual([])
    await submit()
    expect(refund.mock.calls[1]?.[0]).toBe(refund.mock.calls[0]?.[0])
    expect(pendingRefunds('ops', 'order')).toEqual([])
  })

  it('does not dispatch a new return mutation without a saved key', async () => {
    vi.stubGlobal('sessionStorage', { getItem: () => null, setItem() { throw new Error('storage denied') } })
    const submit = vi.fn()
    await expect(submitReturnCommand('owner', 'order', 'create', undefined, {}, submit)).rejects.toBeInstanceOf(ReturnCommandStorageError)
    expect(submit).not.toHaveBeenCalled()
  })
})
