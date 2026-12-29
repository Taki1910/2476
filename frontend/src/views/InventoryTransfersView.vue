<script setup lang="ts">
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { onBeforeRouteLeave } from 'vue-router'
import { type CreateInventoryTransfer, type InventoryTransfer, type InventoryTransferOptions } from '../api'
import { errorCopy, formatDateTime } from '../format'
import { t } from '../i18n'
import { submitRetryableCommand, type RetryableCommand } from '../retryable-command'
import { consumeSignOutBypass, registerUnsavedGuard } from '../unsaved-guard'

const options = ref<InventoryTransferOptions>({ locations: [], stock: [] })
const transfers = ref<InventoryTransfer[]>([])
const sourceLocationId = ref('')
const destinationLocationId = ref('')
const quantities = ref<Record<string, string>>({})
const loading = ref(true)
const loaded = ref(false)
const stockQuery = ref('')
const busy = ref('')
const confirmDialog = ref<HTMLDialogElement>()
const pendingTransfer = ref<{ transfer?: InventoryTransfer; action: 'dispatch' | 'receive' | 'leave' | 'switch-source'; nextSourceId?: string }>()
let resolveLeave: ((allow: boolean) => void) | undefined
let unregisterGuard: (() => void) | undefined
const error = ref('')
const success = ref('')
const createCommand = ref<RetryableCommand>()
const dispatchCommands = new Map<string, { value: RetryableCommand | undefined }>()
const receiveCommands = new Map<string, { value: RetryableCommand | undefined }>()
const statusFilter = ref<'ALL' | InventoryTransfer['status']>('ALL')
let loadVersion = 0
let disposed = false

const sourceStock = computed(() => options.value.stock.filter(row => row.locationId === sourceLocationId.value))
const hasEnteredQuantities = computed(() => Object.values(quantities.value).some(value => Number(value) > 0))
const filteredSourceStock = computed(() => {
  const needle = stockQuery.value.trim().toLocaleLowerCase()
  return needle
    ? sourceStock.value.filter(row => row.productName.toLocaleLowerCase().includes(needle) || row.sku.toLocaleLowerCase().includes(needle))
    : sourceStock.value
})
function transferCode(transferId: string) {
  return /^[0-9a-f]{8}-/i.test(transferId) ? `TR-${transferId.slice(0, 8).toUpperCase()}` : transferId
}
function transferUnits(transfer: InventoryTransfer) {
  return transfer.items.reduce((sum, line) => sum + line.requestedQuantity, 0)
}
watch(sourceLocationId, source => {
  quantities.value = {}
  if (destinationLocationId.value === source) destinationLocationId.value = ''
})
const destinations = computed(() => options.value.locations.filter(row => row.locationId !== sourceLocationId.value))
const statusCounts = computed(() => ({
  ALL: transfers.value.length,
  DRAFT: transfers.value.filter(transfer => transfer.status === 'DRAFT').length,
  DISPATCHED: transfers.value.filter(transfer => transfer.status === 'DISPATCHED').length,
  RECEIVED: transfers.value.filter(transfer => transfer.status === 'RECEIVED').length,
}))
const visibleTransfers = computed(() => statusFilter.value === 'ALL'
  ? transfers.value
  : transfers.value.filter(transfer => transfer.status === statusFilter.value))

function commandState(store: Map<string, { value: RetryableCommand | undefined }>, transferId: string) {
  const existing = store.get(transferId)
  if (existing) return existing
  const created = { value: undefined }
  store.set(transferId, created)
  return created
}

function statusCopy(status: InventoryTransfer['status']) {
  return status === 'DRAFT' ? 'Draft' : status === 'DISPATCHED' ? 'Dispatched / In transit' : 'Received at destination'
}

function filterStatus(event: Event) {
  statusFilter.value = (event.target as HTMLSelectElement).value as 'ALL' | InventoryTransfer['status']
}

async function load() {
  const version = ++loadVersion
  loading.value = true; error.value = ''
  try {
    const [nextOptions, nextTransfers] = await Promise.all([operationsApi.inventoryTransferOptions(), operationsApi.inventoryTransfers()])
    if (disposed || version !== loadVersion) return
    options.value = nextOptions; transfers.value = nextTransfers
    if (!sourceLocationId.value) sourceLocationId.value = nextOptions.locations[0]?.locationId ?? ''
    if (!destinationLocationId.value || destinationLocationId.value === sourceLocationId.value) destinationLocationId.value = nextOptions.locations.find(location => location.locationId !== sourceLocationId.value)?.locationId ?? ''
  } catch (reason) {
    if (!disposed && version === loadVersion) {
      options.value = { locations: [], stock: [] }; transfers.value = []; error.value = errorCopy(reason)
    }
  }
  finally { if (!disposed && version === loadVersion) { loading.value = false; loaded.value = true } }
}

function createPayload(): CreateInventoryTransfer {
  return {
    sourceLocationId: sourceLocationId.value,
    destinationLocationId: destinationLocationId.value,
    items: sourceStock.value.flatMap(row => {
      const quantity = Number(quantities.value[row.variantId] ?? 0)
      return Number.isSafeInteger(quantity) && quantity > 0 ? [{ variantId: row.variantId, quantity }] : []
    }),
  }
}

async function create() {
  const payload = createPayload()
  if (!payload.sourceLocationId || !payload.destinationLocationId || !payload.items.length) { error.value = t('Choose two locations and enter at least one positive whole quantity.'); return }
  const fingerprint = JSON.stringify(payload)
  busy.value = 'create'; error.value = ''; success.value = ''
  try {
    await submitRetryableCommand(createCommand, fingerprint, key => operationsApi.createInventoryTransfer(payload, key))
    quantities.value = {}; await load(); success.value = t('Transfer draft created.')
  } catch (reason) { error.value = errorCopy(reason) }
  finally { busy.value = '' }
}

async function requestTransferAction(transfer: InventoryTransfer, action: 'dispatch' | 'receive') {
  pendingTransfer.value = { transfer, action }
  await nextTick()
  confirmDialog.value?.showModal()
}
async function changeSourceLocation(event: Event) {
  const select = event.target as HTMLSelectElement
  const nextSource = select.value
  if (nextSource === sourceLocationId.value) return
  if (hasEnteredQuantities.value) {
    select.value = sourceLocationId.value
    pendingTransfer.value = { action: 'switch-source', nextSourceId: nextSource }
    await nextTick()
    confirmDialog.value?.showModal()
    return
  }
  sourceLocationId.value = nextSource
  destinationLocationId.value = destinations.value[0]?.locationId ?? ''
}

function closeTransferDialog() {
  const wasLeave = pendingTransfer.value?.action === 'leave'
  confirmDialog.value?.close()
  pendingTransfer.value = undefined
  if (wasLeave && resolveLeave) {
    resolveLeave(false)
    resolveLeave = undefined
  }
}

async function confirmTransferAction() {
  const pending = pendingTransfer.value
  pendingTransfer.value = undefined
  confirmDialog.value?.close()
  if (!pending) return
  if (pending.action === 'leave') {
    if (resolveLeave) { resolveLeave(true); resolveLeave = undefined }
    return
  }
  if (pending.action === 'switch-source' && pending.nextSourceId) {
    sourceLocationId.value = pending.nextSourceId
    quantities.value = {}
    destinationLocationId.value = destinations.value[0]?.locationId ?? ''
    return
  }
  if (pending.action === 'dispatch' && pending.transfer) await dispatch(pending.transfer.transferId)
  else if (pending.action === 'receive' && pending.transfer) await receive(pending.transfer.transferId)
}

async function confirmLeave() {
  if (!hasEnteredQuantities.value) return true
  return await new Promise<boolean>(async resolve => {
    resolveLeave = resolve
    pendingTransfer.value = { action: 'leave' }
    await nextTick()
    confirmDialog.value?.showModal()
  })
}

onBeforeRouteLeave(async () => {
  if (consumeSignOutBypass()) return true
  return await confirmLeave()
})

function beforeUnload(event: BeforeUnloadEvent) {
  if (!hasEnteredQuantities.value) return
  event.preventDefault()
  event.returnValue = ''
}

async function dispatch(transferId: string) {
  const dispatchCommand = commandState(dispatchCommands, transferId)
  busy.value = `dispatch:${transferId}`; error.value = ''; success.value = ''
  try {
    await submitRetryableCommand(dispatchCommand, JSON.stringify(['DISPATCH', transferId]), key => operationsApi.dispatchInventoryTransfer(transferId, key))
    await load(); success.value = t('Transfer dispatched.')
  } catch (reason) { error.value = errorCopy(reason) }
  finally { busy.value = '' }
}

async function receive(transferId: string) {
  const receiveCommand = commandState(receiveCommands, transferId)
  busy.value = `receive:${transferId}`; error.value = ''; success.value = ''
  try {
    await submitRetryableCommand(receiveCommand, JSON.stringify(['RECEIVE', transferId]), key => operationsApi.receiveInventoryTransfer(transferId, key))
    await load(); success.value = t('Transfer received.')
  } catch (reason) { error.value = errorCopy(reason) }
  finally { busy.value = '' }
}

onMounted(() => {
  unregisterGuard = registerUnsavedGuard(confirmLeave)
  if (typeof window !== 'undefined' && typeof window.addEventListener === 'function') window.addEventListener('beforeunload', beforeUnload)
  void load()
})
onUnmounted(() => {
  disposed = true
  loadVersion++
  unregisterGuard?.()
  if (typeof window !== 'undefined' && typeof window.removeEventListener === 'function') window.removeEventListener('beforeunload', beforeUnload)
})
</script>

<template>
  <section class="operations-page inventory-transfer-page">
    <header class="page-heading"><p class="eyebrow">{{ t('Inventory operations') }}</p><h1>{{ t('Inventory transfers') }}</h1><p>{{ t('Create a draft, dispatch exact stock from the source, then receive it at the destination.') }}</p></header>
    <p v-if="loading" class="inline-state" role="status">{{ t('Loading…') }}</p>
    <p v-if="success" class="success-message" role="status">{{ success }}</p>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>

    <form v-if="loaded" class="catalog-create-form" @submit.prevent="create">
      <h2>{{ t('Create transfer draft') }}</h2>
      <div class="catalog-form-grid">
        <label>{{ t('Source location') }}<select :value="sourceLocationId" :disabled="loading || !!busy" @change="changeSourceLocation"><option v-for="location in options.locations" :key="location.locationId" :value="location.locationId">{{ location.branchCode }} · {{ location.locationCode }} — {{ location.locationName }}</option></select></label>
        <label>{{ t('Destination location') }}<select v-model="destinationLocationId" :disabled="loading || !!busy"><option v-for="location in destinations" :key="location.locationId" :value="location.locationId">{{ location.branchCode }} · {{ location.locationCode }} — {{ location.locationName }}</option></select></label>
        <label>{{ t('Filter SKU or product') }}<input v-model.trim="stockQuery" type="search" maxlength="80" autocomplete="off" :placeholder="t('Search SKU or product')"></label>
      </div>
      <div class="catalog-table-wrap" role="region" tabindex="0" :aria-label="t('Transfer stock table')">
        <table class="catalog-inventory-table"><thead><tr><th>{{ t('Product') }}</th><th>{{ t('SKU') }}</th><th class="number">{{ t('Available') }}</th><th>{{ t('Transfer quantity') }}</th></tr></thead><tbody>
          <tr v-for="row in filteredSourceStock" :key="row.variantId"><th scope="row">{{ row.productName }}</th><td>{{ row.sku }}</td><td class="number">{{ row.available }}</td><td><input v-model="quantities[row.variantId]" inputmode="numeric" type="number" min="0" step="1" :max="row.available" :disabled="loading || !!busy" :aria-label="`${t('Transfer quantity')} ${row.sku}`"></td></tr>
          <tr v-if="!filteredSourceStock.length"><td colspan="4">{{ t(sourceStock.length ? 'No stock rows match this filter.' : 'No stock rows are available at this source.') }}</td></tr>
        </tbody></table>
      </div>
      <button type="submit" :disabled="loading || !!busy || options.locations.length < 2">{{ t(busy === 'create' ? 'Creating…' : 'Create draft') }}</button>
    </form>

    <section class="catalog-work-section" aria-labelledby="transfer-history-title"><div class="catalog-section-heading"><div><h2 id="transfer-history-title">{{ t('Transfer history') }}</h2><p>{{ t('Only the next valid lifecycle action is available.') }}</p></div><button class="text-button" type="button" :disabled="!!busy || loading" @click="load">{{ t('Refresh') }}</button></div>
      <div class="transfer-list-controls"><label>{{ t('Filter by status') }}<select :value="statusFilter" @change="filterStatus"><option value="ALL">{{ t('All') }} ({{ statusCounts.ALL }})</option><option value="DRAFT">{{ t('Draft') }} ({{ statusCounts.DRAFT }})</option><option value="DISPATCHED">{{ t('Dispatched / In transit') }} ({{ statusCounts.DISPATCHED }})</option><option value="RECEIVED">{{ t('Received at destination') }} ({{ statusCounts.RECEIVED }})</option></select></label></div>
      <div class="catalog-table-wrap" role="region" tabindex="0" :aria-label="t('Transfer history table')"><table class="catalog-inventory-table"><thead><tr><th>{{ t('Route') }}</th><th>{{ t('Items and quantities') }}</th><th>{{ t('Status') }}</th><th>{{ t('Timeline') }}</th><th>{{ t('Action') }}</th></tr></thead><tbody>
        <tr v-for="transfer in visibleTransfers" :key="transfer.transferId"><th scope="row">{{ transfer.sourceLocationCode }} → {{ transfer.destinationLocationCode }}<small :title="transfer.transferId">{{ transferCode(transfer.transferId) }}</small></th><td><ul class="transfer-line-list"><li v-for="line in transfer.items" :key="line.variantId"><strong>{{ line.sku }}</strong><span>{{ t('Requested') }}: {{ line.requestedQuantity }} · {{ t('Dispatched') }}: {{ line.dispatchedQuantity }} · {{ t('Received') }}: {{ line.receivedQuantity }}</span></li></ul></td><td>{{ t(statusCopy(transfer.status)) }}</td><td><small>{{ t('Created at') }}: {{ formatDateTime(transfer.createdAt) }}<template v-if="transfer.dispatchedAt"><br>{{ t('Dispatched at') }}: {{ formatDateTime(transfer.dispatchedAt) }}</template><template v-if="transfer.receivedAt"><br>{{ t('Received at') }}: {{ formatDateTime(transfer.receivedAt) }}</template></small></td><td><button v-if="transfer.status === 'DRAFT'" type="button" :disabled="!!busy" :aria-label="t('Dispatch transfer {code}', { code: transferCode(transfer.transferId) })" @click="requestTransferAction(transfer, 'dispatch')">{{ t(busy === `dispatch:${transfer.transferId}` ? 'Dispatching…' : 'Dispatch') }}</button><button v-else-if="transfer.status === 'DISPATCHED'" type="button" :disabled="!!busy" :aria-label="t('Receive transfer {code}', { code: transferCode(transfer.transferId) })" @click="requestTransferAction(transfer, 'receive')">{{ t(busy === `receive:${transfer.transferId}` ? 'Receiving…' : 'Receive') }}</button><span v-else>{{ t('Complete') }}</span></td></tr>
        <tr v-if="!visibleTransfers.length"><td colspan="5">{{ t(transfers.length ? 'No transfers match this status.' : 'No transfers yet.') }}</td></tr>
      </tbody></table></div>
    </section>

    <dialog v-if="pendingTransfer" ref="confirmDialog" class="terminal-dialog" aria-labelledby="transfer-dialog-title" aria-describedby="transfer-dialog-description" @cancel="closeTransferDialog">
      <form method="dialog" @submit.prevent>
        <h2 id="transfer-dialog-title">{{ t(pendingTransfer.action === 'dispatch' ? 'Confirm dispatch' : pendingTransfer.action === 'receive' ? 'Confirm receipt' : 'Discard transfer quantities?') }}</h2>
        <p v-if="pendingTransfer.transfer" id="transfer-dialog-description">{{ pendingTransfer.transfer.sourceLocationCode }} → {{ pendingTransfer.transfer.destinationLocationCode }} · {{ transferCode(pendingTransfer.transfer.transferId) }} · {{ t('{variants} variants · {quantity} units', { variants: pendingTransfer.transfer.items.length, quantity: transferUnits(pendingTransfer.transfer) }) }}</p>
        <p v-else id="transfer-dialog-description">{{ t(pendingTransfer.action === 'switch-source' ? 'Switching source location discards entered transfer quantities.' : 'You have unsaved transfer quantities. Leaving now discards them.') }}</p>
        <div>
          <button class="text-button" type="button" @click="closeTransferDialog">{{ t(pendingTransfer.transfer ? 'Cancel' : 'Keep editing') }}</button>
          <button class="primary-button" type="button" :disabled="!!busy" @click="confirmTransferAction">{{ t(pendingTransfer.action === 'dispatch' ? 'Dispatch' : pendingTransfer.action === 'receive' ? 'Receive' : pendingTransfer.action === 'switch-source' ? 'Discard and switch' : 'Leave without saving') }}</button>
        </div>
      </form>
    </dialog>
  </section>
</template>
