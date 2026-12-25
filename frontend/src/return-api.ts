import { csrf, request, type VoidStatus } from './api'
import { session } from './session'

export type ReturnKind = 'REFUND_RETURN' | 'SIZE_EXCHANGE'
export type ReturnStatus = 'REQUESTED' | 'APPROVED' | 'RECEIVED' | 'INSPECTED' | 'CLOSED' | 'REJECTED' | 'CANCELLED' | 'EXPIRED'
export type ReturnItemLabel = { sku: string | null; size: string | null; color: string | null }
export type ReturnItem = ReturnItemLabel & {
  returnItemId: string; orderItemId: string; quantity: number; targetVariantId: string | null
  targetSize: string | null; targetColor: string | null; restock: number | null
  damagedCustomer: number | null; damagedMerchant: number | null
}
export type EligibleReturnItem = ReturnItemLabel & {
  orderItemId: string; remainingQuantity: number; replacements: { variantId: string; size: string; color: string }[]
}
export type ReturnView = {
  returnId: string; kind: ReturnKind; status: ReturnStatus; reason: string; closureReason: string | null
  createdAt: string; exchangeHeldUntil: string | null; refundStatus: VoidStatus | null
  approvedRefundAmount: string | null; items: ReturnItem[]
}
export type ReturnPage = { returns: ReturnView[]; items: EligibleReturnItem[]; requestUntil: string | null; hasMore: boolean }
export type ReturnWorkItem = Pick<ReturnView, 'returnId' | 'kind' | 'status' | 'refundStatus' | 'createdAt'>
  & { orderId: string; locationName: string }
export type ReturnWorkPage = { items: ReturnWorkItem[]; hasMore: boolean }
export type RefundWork = Pick<ReturnView, 'returnId' | 'status' | 'refundStatus'> & { approvedRefundAmount: string }
export type CreateReturn = { kind: ReturnKind; reason: string; items: { orderItemId: string; quantity: number; targetVariantId?: string }[] }
export type ReturnInspection = { returnItemId: string; restock: number; damagedCustomer: number; damagedMerchant: number }
export type ReturnAction = 'approve' | 'approve-exchange' | 'reject' | 'cancel' | 'receive' | 'receive-exchange'
  | 'inspect' | 'inspect-exchange' | 'issue-exchange' | 'refund' | 'retry-refund'
export type ReversalEvidence = { attemptId: string | null; outcome: string; providerReference: string | null; evidenceHash: string }
export type ReversalAttempt = {
  attemptId: string; operationId: string; returnId: string | null; kind: 'REFUND' | 'VOID'; generation: number
  status: string; effectiveStatus: string; amount: string; dispatchClaimed: boolean; canCancelUndispatched: boolean
}
export type ReversalReview = { attempts: ReversalAttempt[]; evidence: ReversalEvidence[]; openConflicts: ReversalEvidence[] }

const operationsOrder = (id: string) => `/operations/fulfillments/${encodeURIComponent(id)}`
const returnsPath = (id: string, staff: boolean) => `${staff ? operationsOrder(id) : `/orders/${encodeURIComponent(id)}`}/returns`
const reviewPath = (id: string) => `${operationsOrder(id)}/reversal-review`

async function post<T>(path: string, key?: string, payload?: object) {
  const generation = session.generation
  const token = await csrf()
  if (generation !== session.generation) throw new Error('Return command session changed')
  const headers: Record<string, string> = { [token.headerName]: token.token }
  if (key) headers['Idempotency-Key'] = key
  if (payload) headers['Content-Type'] = 'application/json'
  return request<T>(path, { method: 'POST', headers, body: payload ? JSON.stringify(payload) : undefined })
}

export const returnApi = {
  queue: (page: number) => request<ReturnWorkPage>(`/operations/returns?page=${page}`),
  refunds: (orderId: string) => request<RefundWork[]>(`${returnsPath(orderId, true)}/refunds`),
  list: (orderId: string, staff: boolean, page = 0, focus?: string) =>
    request<ReturnPage>(`${returnsPath(orderId, staff)}?page=${page}${focus ? `&focus=${encodeURIComponent(focus)}` : ''}`),
  create: (orderId: string, staff: boolean, key: string, payload: CreateReturn) =>
    post<{ returnId: string }>(returnsPath(orderId, staff), key, payload),
  action: (orderId: string, staff: boolean, returnId: string, action: ReturnAction, key: string, payload?: object) =>
    post<{ status: ReturnStatus | VoidStatus }>(`${returnsPath(orderId, staff)}/${encodeURIComponent(returnId)}/${action}`, key, payload),
  review: (orderId: string) => request<ReversalReview>(reviewPath(orderId)),
  observe: (orderId: string, signedResponse: string) =>
    post<{ disposition: 'UNCORRELATED' | 'MATCHED' | 'REVIEW_REQUIRED' }>(`${reviewPath(orderId)}/evidence`, undefined, { signedResponse }),
  resolve: (orderId: string, key: string, evidenceByAttempt: Record<string, string>) =>
    post<{ resolutionId: string }>(`${reviewPath(orderId)}/resolve`, key, { evidenceByAttempt }),
  cancelUndispatched: (orderId: string, key: string, attempt: Pick<ReversalAttempt, 'attemptId' | 'operationId' | 'returnId'>) =>
    post(`${reviewPath(orderId)}/cancel-undispatched`, key,
      { attemptId: attempt.attemptId, operationId: attempt.operationId, returnId: attempt.returnId }),
}
