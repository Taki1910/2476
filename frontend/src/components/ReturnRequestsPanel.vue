<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { errorCopy, formatDateTime, formatVnd } from '../format'
import { messageLabel, t } from '../i18n'
import { returnApi, type CreateReturn, type ReturnAction, type ReturnInspection, type ReturnItemLabel, type ReturnKind, type ReturnPage, type ReturnView } from '../return-api'
import { hasPermission, session } from '../session'
import { pendingRefunds, refundActions, submitReturnCommand } from '../return-command'
import { returnKindLabels as kindLabels, returnRefundLabels as refundLabels, returnStatusLabels as statusLabels } from '../return-labels'

const props = defineProps<{ orderId: string; staff?: boolean; focusReturnId?: string; refreshToken?: number; locationName?: string; orderItems?: { id: string; productName?: string | null }[] }>()
const snapshot = ref<ReturnPage>()
const page = ref(0)
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const dialogError = ref('')
const notice = ref('')
const kind = ref<ReturnKind>('REFUND_RETURN')
const reason = ref('')
const quantities = ref<Record<string, number>>({})
const exchangeItemId = ref('')
const targetId = ref('')
const exchangeQuantity = ref(1)
const pending = ref<ReturnType<typeof pendingRefunds>>([])
const dialog = ref<HTMLDialogElement>()
const chosen = ref<{ row: ReturnView; action: ReturnAction }>()
const rejection = ref('')
const inspection = ref<ReturnInspection[]>([])
let generation = 0

const eligible = computed(() => snapshot.value?.items ?? [])
const exchangeItems = computed(() => eligible.value.filter(item => item.replacements.length > 0))
const exchangeItem = computed(() => exchangeItems.value.find(item => item.orderItemId === exchangeItemId.value))
const actionLabels: Record<ReturnAction, string> = {
  approve: 'Approve return', 'approve-exchange': 'Approve and hold replacement', reject: 'Reject request', cancel: 'Cancel request',
  receive: 'Record returned items', 'receive-exchange': 'Record returned items', inspect: 'Record inspection',
  'inspect-exchange': 'Record inspection', 'issue-exchange': 'Issue replacement', refund: 'Send VNPAY refund', 'retry-refund': 'Retry VNPAY refund',
}
const closureLabels: Record<string, string> = { REFUND_COMPLETED: 'Payment refunded', EXCHANGE_ISSUED: 'Replacement issued', CLOSED_ZERO_REFUND: 'Closed with no refund', REJECTED_DAMAGED: 'Rejected after inspection' }

function itemLabel(item: ReturnItemLabel & { orderItemId: string }) {
  const name = props.orderItems?.find(line => line.id === item.orderItemId)?.productName || item.sku || t('Order item')
  return [name, item.size ? `${t('Size')} ${item.size}` : '', item.color ? t(item.color) : ''].filter(Boolean).join(' · ')
}

async function load(nextPage = page.value, focusAfterLoad = false) {
  const current = ++generation
  loading.value = true
  error.value = ''
  try {
    const data = props.focusReturnId
      ? await returnApi.list(props.orderId, !!props.staff, nextPage, props.focusReturnId)
      : await returnApi.list(props.orderId, !!props.staff, nextPage)
    if (current !== generation) return
    snapshot.value = data
    page.value = nextPage
    if (focusAfterLoad && props.focusReturnId) {
      await nextTick()
      if (current === generation) document.getElementById(`return-${props.focusReturnId}`)?.focus()
    }
  } catch (cause) {
    if (current === generation) error.value = errorCopy(cause)
  } finally {
    if (current === generation) {
      updatePending()
      loading.value = false
    }
  }
}

function updatePending() {
  pending.value = session.account ? pendingRefunds(session.account.accountId, props.orderId) : []
}

function actions(row: ReturnView): ReturnAction[] {
  if (!props.staff) return row.status === 'REQUESTED' ? ['cancel'] : []
  const exchange = row.kind === 'SIZE_EXCHANGE'
  if (row.status === 'REQUESTED') return [exchange ? 'approve-exchange' : 'approve', 'reject', 'cancel']
  if (row.status === 'APPROVED') return [exchange ? 'receive-exchange' : 'receive', 'cancel']
  if (row.status === 'RECEIVED') return [exchange ? 'inspect-exchange' : 'inspect']
  if (row.status !== 'INSPECTED') return []
  if (exchange) return ['issue-exchange']
  if (!hasPermission('ORDER_CANCEL')) return []
  return [...refundActions(row.returnId, row.refundStatus, pending.value)]
}

function ask(row: ReturnView, action: ReturnAction) {
  chosen.value = { row, action }
  dialogError.value = ''
  rejection.value = ''
  inspection.value = row.items.map(item => ({ returnItemId: item.returnItemId, restock: 0, damagedCustomer: 0, damagedMerchant: 0 }))
  dialog.value?.showModal()
}

function closeDialog() {
  dialog.value?.close()
  chosen.value = undefined
  dialogError.value = ''
}

const returnActionSummary = computed(() => {
  if (!chosen.value) return ''
  const row = chosen.value.row
  const code = /^[0-9a-f]{8}-/i.test(row.returnId) ? `RT-${row.returnId.slice(0, 8).toUpperCase()}` : row.returnId
  const items = row.items.map(item => `${itemLabel(item)} × ${item.quantity}`).join(', ')
  return items ? `${code} · ${items}` : code
})

const isInspection = computed(() => chosen.value?.action === 'inspect' || chosen.value?.action === 'inspect-exchange')
function inspectionLabel(index: number) {
  const item = chosen.value?.row.items[index]
  return item ? `${itemLabel(item)} × ${item.quantity}` : ''
}
const validInspection = computed(() => inspection.value.every((line, index) => {
  const counts = [line.restock, line.damagedCustomer, line.damagedMerchant]
  if (!counts.every(count => Number.isInteger(count) && count >= 0)
      || counts.reduce((total, count) => total + count, 0) !== chosen.value?.row.items[index]?.quantity) return false
  return chosen.value?.action !== 'inspect-exchange' || line.damagedCustomer === 0 || line.restock + line.damagedMerchant === 0
}))

async function act() {
  if (!chosen.value || busy.value || (isInspection.value && !validInspection.value)) return
  const { row, action } = chosen.value
  const payload = isInspection.value ? { items: inspection.value.map(line => ({ ...line })) }
    : action === 'reject' ? { reason: rejection.value.trim() } : undefined
  await submit(action, row.returnId, payload, key => returnApi.action(props.orderId, !!props.staff, row.returnId, action, key, payload),
    result => ['refund', 'retry-refund'].includes(action) && result.status === 'PROCESSING', () => closeDialog(), true)
}

const lines = computed<CreateReturn['items']>(() => {
  if (kind.value === 'SIZE_EXCHANGE') {
    if (!exchangeItem.value?.replacements.some(option => option.variantId === targetId.value)
      || !Number.isInteger(exchangeQuantity.value) || exchangeQuantity.value < 1
      || exchangeQuantity.value > (exchangeItem.value?.remainingQuantity ?? 0)) return []
    return [{ orderItemId: exchangeItemId.value, quantity: exchangeQuantity.value, targetVariantId: targetId.value }]
  }
  return eligible.value.flatMap(item => {
    const quantity = quantities.value[item.orderItemId]
    return quantity !== undefined && Number.isInteger(quantity) && quantity > 0 && quantity <= item.remainingQuantity
      ? [{ orderItemId: item.orderItemId, quantity }] : []
  })
})

async function create() {
  if (busy.value || !lines.value.length || !reason.value.trim()) return
  const payload = { kind: kind.value, reason: reason.value.trim(), items: lines.value }
  await submit('create', undefined, payload, key => returnApi.create(props.orderId, !!props.staff, key, payload), undefined, () => {
    reason.value = ''
    quantities.value = {}
    exchangeItemId.value = ''
    targetId.value = ''
    exchangeQuantity.value = 1
    page.value = 0
  })
}

async function submit<T>(action: string, returnId: string | undefined, payload: unknown,
  work: (key: string) => Promise<T>, isPending?: (result: T) => boolean, after?: () => void, inDialog = false) {
  if (!session.account) return
  const id = props.orderId
  const accountGeneration = session.generation
  busy.value = true
  notice.value = ''
  if (inDialog) dialogError.value = ''
  else error.value = ''
  try {
    await submitReturnCommand(session.account.accountId, id, action, returnId, payload, work, isPending,
      () => accountGeneration === session.generation && id === props.orderId)
    if (id !== props.orderId) return
    after?.()
    notice.value = t('Return request updated.')
    await load()
  } catch (cause) {
    if (id === props.orderId) {
      if (inDialog) dialogError.value = errorCopy(cause)
      else error.value = errorCopy(cause)
    }
  } finally {
    updatePending()
    busy.value = false
  }
}

watch(exchangeItemId, () => { targetId.value = ''; exchangeQuantity.value = 1 })
watch(() => [props.orderId, props.focusReturnId], () => { snapshot.value = undefined; void load(0, true) }, { immediate: true })
watch(() => props.refreshToken, () => { void load() })
onBeforeUnmount(() => { generation++ })
</script>

<template>
  <section class="return-panel" aria-labelledby="return-panel-title">
    <h2 id="return-panel-title">{{ t('Returns and size exchanges') }}</h2>
    <p v-if="notice" role="status">{{ messageLabel(notice) }}</p>
    <p v-if="loading" role="status">{{ t('Loading return requests…') }}</p>
    <p v-if="error" class="form-error" role="alert">{{ messageLabel(error) }}</p>
    <button v-if="error && !snapshot" type="button" class="text-button" @click="load()">{{ t('Try again') }}</button>

    <details v-if="eligible.length">
      <summary>{{ t('Start a return or size exchange') }}</summary>
      <p v-if="snapshot?.requestUntil">{{ t('Request by {date}', { date: formatDateTime(snapshot.requestUntil) }) }}</p>
      <p v-if="locationName">{{ t('Return location') }}: {{ t(locationName) }}</p>
      <form class="return-form" @submit.prevent="create">
        <label>{{ t('Request type') }}<select v-model="kind">
          <option value="REFUND_RETURN">{{ t(kindLabels.REFUND_RETURN) }}</option>
          <option value="SIZE_EXCHANGE" :disabled="!exchangeItems.length">{{ t(kindLabels.SIZE_EXCHANGE) }}</option>
        </select></label>
        <template v-if="kind === 'REFUND_RETURN'">
          <label v-for="item in eligible" :key="item.orderItemId">{{ itemLabel(item) }}
            <span>{{ t('Eligible quantity: {quantity}', { quantity: item.remainingQuantity }) }}</span>
            <input v-model.number="quantities[item.orderItemId]" type="number" min="0" :max="item.remainingQuantity" :placeholder="'0'">
          </label>
        </template>
        <template v-else>
          <label>{{ t('Order item') }}<select v-model="exchangeItemId" required>
            <option value="" disabled>{{ t('Select an item') }}</option>
            <option v-for="item in exchangeItems" :key="item.orderItemId" :value="item.orderItemId">{{ itemLabel(item) }}</option>
          </select></label>
          <label v-if="exchangeItem">{{ t('Replacement size and color') }}<select v-model="targetId" required>
            <option value="" disabled>{{ t('Select a replacement') }}</option>
            <option v-for="option in exchangeItem.replacements" :key="option.variantId" :value="option.variantId">{{ option.size }} · {{ t(option.color) }}</option>
          </select></label>
          <label v-if="exchangeItem">{{ t('Quantity') }}<input v-model.number="exchangeQuantity" type="number" min="1" :max="exchangeItem.remainingQuantity" required></label>
        </template>
        <label>{{ t('Reason for request') }}<textarea v-model="reason" maxlength="500" rows="3" required /></label>
        <button class="primary-button" :disabled="busy || loading || !lines.length">{{ t('Submit request') }}</button>
      </form>
    </details>

    <p v-if="snapshot && !snapshot.returns.length && !loading">{{ t('No return requests for this order yet.') }}</p>
    <ul v-if="snapshot?.returns.length" class="return-list">
      <li v-for="row in snapshot.returns" :id="`return-${row.returnId}`" :key="row.returnId" class="return-entry" tabindex="-1">
        <h3>{{ t(kindLabels[row.kind]) }} · {{ t(closureLabels[row.closureReason ?? ''] ?? statusLabels[row.status]) }}</h3>
        <p>{{ formatDateTime(row.createdAt) }} · {{ row.reason }}</p>
        <ul>
          <li v-for="item in row.items" :key="item.returnItemId">{{ itemLabel(item) }} × {{ item.quantity }}
            <span v-if="item.targetSize"> → {{ t('Size') }} {{ item.targetSize }}<template v-if="item.targetColor"> · {{ t(item.targetColor) }}</template></span>
          </li>
        </ul>
        <p v-if="row.exchangeHeldUntil">{{ t('Replacement held until {date}', { date: formatDateTime(row.exchangeHeldUntil) }) }}</p>
        <p v-if="row.approvedRefundAmount && row.kind === 'REFUND_RETURN'">{{ t('Approved refund') }}: {{ formatVnd(row.approvedRefundAmount) }}</p>
        <p v-if="row.refundStatus">{{ t(refundLabels[row.refundStatus]) }}</p>
        <div v-if="actions(row).length" class="return-actions">
          <button v-for="action in actions(row)" :key="action" type="button" class="secondary-button" :disabled="busy || loading" @click="ask(row, action)">{{ t(actionLabels[action]) }}</button>
        </div>
      </li>
    </ul>
    <div v-if="page > 0 || snapshot?.hasMore" class="return-actions">
      <button type="button" class="text-button" :disabled="page === 0 || loading" @click="load(page - 1)">{{ t('Previous') }}</button>
      <span>{{ t('Page {page}', { page: page + 1 }) }}</span>
      <button type="button" class="text-button" :disabled="!snapshot?.hasMore || loading" @click="load(page + 1)">{{ t('Next') }}</button>
    </div>

    <dialog ref="dialog" class="terminal-dialog" aria-labelledby="return-action-title" aria-describedby="return-action-description" @cancel="closeDialog">
      <form v-if="chosen" class="return-form" @submit.prevent="act">
        <h3 id="return-action-title">{{ t(actionLabels[chosen.action]) }}</h3>
        <p id="return-action-description">{{ returnActionSummary }}<template v-if="chosen.action === 'refund' || chosen.action === 'retry-refund'"> · <strong>{{ formatVnd(chosen.row.approvedRefundAmount ?? '0') }}</strong></template></p>
        <label v-if="chosen.action === 'reject'">{{ t('Rejection reason') }}<textarea v-model="rejection" maxlength="500" required /></label>
        <fieldset v-for="(line, index) in isInspection ? inspection : []" :key="line.returnItemId" :disabled="busy">
          <legend>{{ inspectionLabel(index) }}</legend>
          <label>{{ t('Restock') }}<input v-model.number="line.restock" type="number" min="0" required></label>
          <label>{{ t('Customer damage') }}<input v-model.number="line.damagedCustomer" type="number" min="0" required></label>
          <label>{{ t('Merchant damage') }}<input v-model.number="line.damagedMerchant" type="number" min="0" required></label>
        </fieldset>
        <p v-if="isInspection && !validInspection">{{ t('Account for every returned item. An exchange cannot mix customer damage with accepted items.') }}</p>
        <p v-if="dialogError" class="form-error" role="alert">{{ messageLabel(dialogError) }}</p>
        <div class="return-actions">
          <button type="button" class="text-button" :disabled="busy" @click="closeDialog">{{ t('Back to requests') }}</button>
          <button class="primary-button" :disabled="busy || (isInspection && !validInspection)">{{ t('Confirm') }}</button>
        </div>
      </form>
    </dialog>
  </section>
</template>

<style scoped>
.return-panel { display: grid; gap: 1rem; margin-block: 1.5rem; padding: clamp(1rem, 3vw, 1.5rem); border: 1px solid var(--ink); background: var(--white); min-width: 0; }
.return-panel h2, .return-panel h3, .return-panel p { margin: 0; overflow-wrap: anywhere; }
.return-panel summary { padding: .55rem 0; cursor: pointer; font-weight: 700; }
.return-form, .return-list, .return-entry { display: grid; gap: .85rem; }
.return-form label { display: grid; gap: .3rem; }
.return-form :is(input, select, textarea) { width: 100%; min-width: 0; min-height: 44px; border: 1px solid var(--ink); padding: .55rem; font: inherit; color: var(--ink); background: var(--white); }
.return-form fieldset { min-width: 0; display: grid; gap: .5rem; }
.return-list { list-style: none; margin: 0; padding: 0; }
.return-entry { border-top: 1px solid var(--ink); padding-top: .85rem; }
.return-actions { display: flex; flex-wrap: wrap; gap: .65rem; }
.terminal-dialog { max-height: min(85vh, 100%); overflow: auto; }
</style>
