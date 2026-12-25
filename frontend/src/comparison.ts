import { ref } from 'vue'

const COMPARISON_STORAGE_KEY = 'shoe-commerce:comparison'

function readStoredComparison(): string[] {
  if (typeof sessionStorage === 'undefined') return []
  try {
    const raw = sessionStorage.getItem(COMPARISON_STORAGE_KEY)
    if (!raw) return []
    const parsed = JSON.parse(raw)
    if (!Array.isArray(parsed)) return []
    return [...new Set(parsed.filter((id): id is string => typeof id === 'string' && id.length > 0))].slice(0, 3)
  } catch {
    return []
  }
}

function writeStoredComparison(ids: string[]) {
  if (typeof sessionStorage === 'undefined') return
  try {
    if (ids.length) sessionStorage.setItem(COMPARISON_STORAGE_KEY, JSON.stringify(ids))
    else sessionStorage.removeItem(COMPARISON_STORAGE_KEY)
  } catch { /* Comparison remains available in memory even when storage is restricted. */ }
}

export const comparisonIds = ref<string[]>(readStoredComparison())

export function toggleComparison(productId: string): 'added' | 'removed' | 'limit' {
  const index = comparisonIds.value.indexOf(productId)
  if (index >= 0) {
    comparisonIds.value.splice(index, 1)
    writeStoredComparison(comparisonIds.value)
    return 'removed'
  }
  if (comparisonIds.value.length >= 3) return 'limit'
  comparisonIds.value.push(productId)
  writeStoredComparison(comparisonIds.value)
  return 'added'
}

export function clearComparison() {
  comparisonIds.value = []
  writeStoredComparison([])
}

export function isCurrentComparisonRequest(productId: string, requestVersion: number, currentVersion: number, selectedIds = comparisonIds.value) {
  return requestVersion === currentVersion && selectedIds.includes(productId)
}

export function hasCanonicalDifference(values: (string | null | undefined)[]) {
  const known = values.filter((value): value is string => value != null)
  return known.length > 0 && (known.length !== values.length || known.some(value => value !== known[0]))
}

export function selectMobilePair(ids: string[], pair: string[], slot: number, selectedId: string) {
  const next = [...pair]
  const duplicate = next.indexOf(selectedId)
  if (duplicate >= 0 && duplicate !== slot) next[duplicate] = pair[slot]
  next[slot] = selectedId
  return next.filter(id => ids.includes(id))
}
