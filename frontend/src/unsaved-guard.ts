const guards = new Set<() => Promise<boolean>>()
let bypassSignOutLeaveOnce = false

export function registerUnsavedGuard(confirmLeave: () => Promise<boolean>): () => void {
  guards.add(confirmLeave)
  return () => { guards.delete(confirmLeave) }
}

export async function confirmBeforeSignOut(): Promise<boolean> {
  for (const guard of [...guards]) {
    if (!(await guard())) return false
  }
  bypassSignOutLeaveOnce = true
  return true
}

export function consumeSignOutBypass(): boolean {
  if (!bypassSignOutLeaveOnce) return false
  bypassSignOutLeaveOnce = false
  return true
}
