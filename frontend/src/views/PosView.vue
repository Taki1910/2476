<script setup lang="ts">
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { computed, nextTick, onMounted, ref } from 'vue'
import { ApiError, type PosReceipt, type PosRegister, type PosShift, type PosVariant } from '../api'
import { formatDateTime, formatVnd, posErrorCopy } from '../format'
import { messageLabel, t } from '../i18n'
import { acceptScannedCandidate, candidateStateLabel, evaluateCashTender, moveCandidateSelection, posSaleKeyAfterFailure, selectedCandidate } from '../pos-workflow'

const registers = ref<PosRegister[]>([])
const shift = ref<PosShift>()
const selectedRegister = ref('')
const selectedRegisterInfo = computed(() => registers.value.find(register => register.id === selectedRegister.value))
const lookupMode = ref<'scan' | 'search'>('scan')
const lookupText = ref('')
const variant = ref<PosVariant>()
const candidates = ref<PosVariant[]>([])
const activeCandidate = ref(-1)
const searched = ref(false)
const receipt = ref<PosReceipt>()
const loading = ref(true)
const opening = ref(false)
const lookingUp = ref(false)
const selling = ref(false)
const closing = ref(false)
const error = ref('')
const lookupError = ref('')
const saleError = ref('')
const shiftWarning = ref('')
const saleKey = ref('')
const cashReceived = ref('')
const completedTender = ref<{ received: number; change: number }>()
const lookupInput = ref<HTMLInputElement>()
const cashInput = ref<HTMLInputElement>()
const receiptPanel = ref<HTMLElement>()
const confirmDialog = ref<HTMLDialogElement>()
const orderCode = (id: string) => `SC-${id.slice(0, 8).toUpperCase()}`

const tender = computed(() => variant.value?.amount === null || variant.value?.amount === undefined
  ? { status: 'empty' as const }
  : evaluateCashTender(cashReceived.value, variant.value.amount))
const variantCanSell = computed(() => variant.value?.saleState === 'SELLABLE'
  && variant.value.amount !== null && !!variant.value.priceVersionId)
const canSell = computed(() => variantCanSell.value && tender.value.status === 'ready' && !selling.value && !lookingUp.value)
const cashStatus = computed(() => {
  if (tender.value.status === 'empty') return t('Enter the cash received.')
  if (tender.value.status === 'invalid') return t('Enter a whole, non-negative VND amount within the supported range.')
  if (tender.value.status === 'insufficient') return t('Insufficient cash. Receive {amount} more.', { amount: formatVnd(tender.value.remaining) })
  return tender.value.change === 0
    ? t('Ready. Exact cash received.')
    : t('Ready. Return {amount} in change.', { amount: formatVnd(tender.value.change) })
})
const stateHelp: Record<PosVariant['saleState'], string> = {
  SELLABLE: 'This pair can be sold from the active register location.',
  SOLD_OUT_HERE: 'This item exists, but it is sold out at this register location.',
  RETIRED: 'This size/color has been retired.',
  NOT_PUBLISHED: 'This size/color is not published for sale.',
  PRICE_UNAVAILABLE: 'This size/color has no current selling price.',
}

async function focusLookup() {
  await nextTick()
  lookupInput.value?.focus()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [current, accessible] = await Promise.all([operationsApi.currentPosShift(), operationsApi.posRegisters()])
    shift.value = current
    registers.value = accessible
    selectedRegister.value = current?.register.id ?? accessible[0]?.id ?? ''
  } catch (reason) {
    error.value = posErrorCopy(reason)
  } finally {
    loading.value = false
    if (shift.value) {
      await focusLookup()
    }
  }
}

async function openShift() {
  if (!selectedRegister.value) return
  opening.value = true
  error.value = ''
  try {
    shift.value = await operationsApi.openPosShift(selectedRegister.value)
    await focusLookup()
  } catch (reason) {
    error.value = posErrorCopy(reason)
  } finally {
    opening.value = false
  }
}

function resetLookupResult() {
  lookupError.value = ''
  saleError.value = ''
  receipt.value = undefined
  shiftWarning.value = ''
  variant.value = undefined
  candidates.value = []
  activeCandidate.value = -1
  searched.value = false
  saleKey.value = ''
  cashReceived.value = ''
  completedTender.value = undefined
}

function editLookup() {
  if (lookupMode.value === 'search') resetLookupResult()
  else lookupError.value = ''
}

async function setLookupMode(mode: 'scan' | 'search') {
  lookupMode.value = mode
  lookupText.value = ''
  resetLookupResult()
  await focusLookup()
}

async function chooseCandidate(candidate: PosVariant) {
  cashReceived.value = ''
  completedTender.value = undefined
  variant.value = candidate
  saleKey.value = crypto.randomUUID()
  if (candidate.saleState === 'SELLABLE' && candidate.amount !== null) {
    await nextTick()
    cashInput.value?.focus()
  }
}

async function resolveBarcode() {
  if (!shift.value || !lookupText.value.trim() || lookingUp.value || selling.value) return
  lookingUp.value = true
  lookupError.value = ''
  try {
    const resolved = await operationsApi.posBarcode(shift.value.id, lookupText.value.trim())
    const candidate = acceptScannedCandidate(variant.value, resolved).candidate
    resetLookupResult()
    await chooseCandidate(candidate)
    lookupText.value = ''
  } catch (reason) {
    lookupError.value = posErrorCopy(reason)
  } finally {
    lookingUp.value = false
  }
}

async function searchProducts() {
  if (!shift.value || !lookupText.value.trim() || lookingUp.value || selling.value) return
  lookingUp.value = true
  resetLookupResult()
  try {
    candidates.value = await operationsApi.searchPosVariants(shift.value.id, lookupText.value.trim())
    activeCandidate.value = candidates.value.length ? 0 : -1
    searched.value = true
  } catch (reason) {
    lookupError.value = posErrorCopy(reason)
  } finally {
    lookingUp.value = false
  }
}

function submitLookup() {
  return lookupMode.value === 'scan' ? resolveBarcode() : searchProducts()
}

function handleSearchKeydown(event: KeyboardEvent) {
  if (lookupMode.value !== 'search' || !candidates.value.length) return
  if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
    event.preventDefault()
    activeCandidate.value = moveCandidateSelection(activeCandidate.value, candidates.value.length, event.key)
  } else {
    const selected = selectedCandidate(candidates.value, activeCandidate.value, event.key)
    if (selected) {
      event.preventDefault()
      chooseCandidate(selected)
    }
  }
}

function setExactCash() {
  if (variant.value?.amount !== null && variant.value?.amount !== undefined) {
    cashReceived.value = String(variant.value.amount)
  }
}
function setCashPreset(amount: number) {
  cashReceived.value = String(amount)
}
function addCash(amount: number) {
  const current = /^\d+$/.test(cashReceived.value) ? Number(cashReceived.value) : 0
  cashReceived.value = String(current + amount)
}
function handleCashKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter') {
    event.preventDefault()
    if (canSell.value) askSale()
  }
}
function printReceipt() {
  window.print()
}

function askSale() {
  if (!canSell.value) return
  confirmDialog.value?.showModal()
}
function closeDialog() { confirmDialog.value?.close() }
async function sell() {
  const tenderSnapshot = tender.value
  if (!shift.value || !variant.value?.priceVersionId || !saleKey.value || tenderSnapshot.status !== 'ready' || !canSell.value) return
  closeDialog()
  selling.value = true
  saleError.value = ''
  try {
    receipt.value = await operationsApi.sellPos(shift.value.id, variant.value.id, variant.value.priceVersionId, saleKey.value)
    completedTender.value = { received: tenderSnapshot.received, change: tenderSnapshot.change }
    await nextTick()
    receiptPanel.value?.focus()
  } catch (reason) {
    saleError.value = posErrorCopy(reason)
    const code = reason instanceof ApiError ? reason.code : ''
    const nextSaleKey = posSaleKeyAfterFailure(saleKey.value, code)
    if (!nextSaleKey) {
      variant.value = undefined
      candidates.value = []
      activeCandidate.value = -1
      searched.value = false
      saleKey.value = ''
      cashReceived.value = ''
      await focusLookup()
    } else if (['SHIFT_CLOSED', 'REGISTER_UNAVAILABLE'].includes(code)) {
      error.value = saleError.value
      shift.value = undefined
      variant.value = undefined
      saleKey.value = ''
      cashReceived.value = ''
    } else saleKey.value = nextSaleKey
    selling.value = false
    return
  }
  selling.value = false
  try {
    shift.value = await operationsApi.currentPosShift()
  } catch {
    shiftWarning.value = t('Sale recorded. The shift total could not refresh; refresh the page before closing the shift.')
  }
}

async function closeShift() {
  if (!shift.value) return
  closing.value = true
  error.value = ''
  try {
    const closed = await operationsApi.closePosShift(shift.value.id)
    shift.value = undefined
    variant.value = undefined
    receipt.value = undefined
    lookupText.value = ''
    saleKey.value = ''
    cashReceived.value = ''
    completedTender.value = undefined
    candidates.value = []
    error.value = t('Shift closed. Expected cash: {amount}.', { amount: formatVnd(closed.expectedCash) })
  } catch (reason) {
    error.value = posErrorCopy(reason)
  } finally {
    closing.value = false
  }
}

async function nextSale() {
  lookupText.value = ''
  variant.value = undefined
  candidates.value = []
  activeCandidate.value = -1
  receipt.value = undefined
  saleKey.value = ''
  cashReceived.value = ''
  completedTender.value = undefined
  lookupError.value = ''
  saleError.value = ''
  shiftWarning.value = ''
  await focusLookup()
}

onMounted(load)
</script>

<template>
  <div class="pos-page">
    <header class="pos-heading">
      <div>
        <h1>{{ t('Sell one pair.') }}</h1>
        <p>{{ t('Server price, location stock, cash received, and change. One transaction at a time.') }}</p>
      </div>
      <dl v-if="shift" class="shift-strip">
        <div><dt>{{ t('Register lane') }}</dt><dd>{{ shift.register.code }}</dd></div>
        <div><dt>{{ t('Location name') }}</dt><dd>{{ t(shift.register.locationName) }}</dd></div>
        <div><dt>{{ t('Expected cash') }}</dt><dd>{{ formatVnd(shift.expectedCash) }}</dd></div>
      </dl>
    </header>

    <div v-if="loading" class="queue-loading" role="status" aria-live="polite"><span class="loader-mark"></span>{{ t('Loading the register…') }}</div>

    <section v-else-if="!shift" class="shift-start" aria-labelledby="shift-title">
      <div>
        <h2 id="shift-title">{{ t('Open a cashier shift') }}</h2>
        <p>{{ t('Your active location assignment determines which registers you may use.') }}</p>
      </div>
      <form @submit.prevent="openShift">
        <p v-if="selectedRegisterInfo" class="field-help"><strong>{{ t('Work location') }}:</strong> {{ selectedRegisterInfo.locationCode }} · {{ t(selectedRegisterInfo.locationName) }}</p>
        <label for="register">{{ t('Register lane') }}</label>
        <select id="register" v-model="selectedRegister" :disabled="opening || registers.length === 0" required>
          <option value="" disabled>{{ t('Select a register') }}</option>
          <option v-for="register in registers" :key="register.id" :value="register.id">{{ register.code }} · {{ t(register.locationName) }}</option>
        </select>
        <p v-if="registers.length === 0" class="field-help">{{ t('No enabled register is available in your assigned locations.') }}</p>
        <p v-else class="field-help">{{ t('Only active registers at your assigned locations are shown.') }}</p>
        <button class="primary-button" type="submit" :disabled="opening || !selectedRegister">{{ t(opening ? 'Opening shift…' : 'Open shift') }}</button>
      </form>
    </section>

    <template v-else>
      <p v-if="error" class="pos-notice" role="status">{{ messageLabel(error) }}</p>
      <div class="pos-workbench">
        <section class="sale-station" aria-labelledby="sale-title">
          <div class="station-heading"><h2 id="sale-title">{{ t('Find the pair') }}</h2><span>{{ t('Fixed: 1 pair / sale') }}</span></div>
          <template v-if="!receipt">
            <div class="lookup-modes" role="group" :aria-label="t('Lookup mode')">
              <button type="button" :aria-pressed="lookupMode === 'scan'" @click="setLookupMode('scan')">{{ t('Scan barcode') }}</button>
              <button type="button" :aria-pressed="lookupMode === 'search'" @click="setLookupMode('search')">{{ t('Search product') }}</button>
            </div>
            <form class="sku-search" @submit.prevent="submitLookup">
              <label for="pos-lookup">{{ t(lookupMode === 'scan' ? 'Barcode' : 'Product name, SKU, color, or EU size') }}</label>
              <div>
                <input id="pos-lookup" ref="lookupInput" v-model="lookupText" name="lookup" autocomplete="off" :maxlength="lookupMode === 'scan' ? 128 : 80" :disabled="lookingUp || selling" aria-describedby="lookup-help" required @input="editLookup" @keydown="handleSearchKeydown" />
                <button type="submit" :disabled="lookingUp || selling || !lookupText.trim()">{{ t(lookingUp ? 'Checking…' : lookupMode === 'scan' ? 'Resolve barcode' : 'Search') }}</button>
              </div>
              <p id="lookup-help" class="field-help">{{ t(lookupMode === 'scan' ? 'Scan a barcode and press Enter. Sale never starts automatically.' : 'Search by product name, SKU, color, EU size, or combined text.') }}</p>
            </form>
            <p v-if="lookupError" class="form-error" role="alert">{{ messageLabel(lookupError) }}</p>

            <section v-if="lookupMode === 'search' && candidates.length" class="pos-candidates" aria-labelledby="candidate-title">
              <h3 id="candidate-title">{{ t('Search results') }}</h3>
              <div class="candidate-list" role="listbox" :aria-labelledby="'candidate-title'" :aria-activedescendant="activeCandidate >= 0 && candidates[activeCandidate] ? `pos-candidate-${activeCandidate}` : undefined">
                <button v-for="(candidate, index) in candidates" :id="`pos-candidate-${index}`" :key="candidate.id" type="button"
                  role="option" :aria-selected="activeCandidate === index" :aria-pressed="variant?.id === candidate.id" :data-active="activeCandidate === index"
                  @focus="activeCandidate = index" @click="chooseCandidate(candidate)">
                  <span><strong>{{ candidate.productName }}</strong><small>{{ candidate.sku }} · {{ t('Size') }} {{ candidate.size }} · {{ t(candidate.color) }}</small></span>
                  <span><strong>{{ t(candidateStateLabel(candidate.saleState)) }}</strong><small>{{ candidate.locationCode }}</small></span>
                </button>
              </div>
            </section>
            <p v-else-if="lookupMode === 'search' && searched && !lookingUp && !lookupError" class="field-help">{{ t('No matching products.') }}</p>

            <article v-if="variant" class="sale-line" aria-live="polite">
              <div class="sale-product"><strong>{{ variant.productName }}</strong><small>{{ variant.sku }}</small><small>{{ t('Size') }} {{ variant.size }} · {{ t(variant.color) }}</small></div>
              <div><span>{{ t('Sale status') }}</span><strong>{{ t(candidateStateLabel(variant.saleState)) }}</strong><small>{{ t(stateHelp[variant.saleState]) }}</small></div>
              <div class="sale-price"><span>{{ t('Total') }}</span><strong>{{ variant.amount === null ? '—' : formatVnd(variant.amount) }}</strong><small>{{ t('Server price · VND') }}</small></div>
            </article>

            <section v-if="variant && variantCanSell" class="cash-tender" aria-labelledby="cash-tender-title">
              <div class="cash-entry">
                <label id="cash-tender-title" for="cash-received">{{ t('Cash received') }}</label>
                <div class="cash-input-row">
                  <input id="cash-received" ref="cashInput" v-model="cashReceived" type="text" inputmode="numeric" pattern="[0-9]*" maxlength="16"
                    autocomplete="off" spellcheck="false" :disabled="selling"
                    :aria-invalid="tender.status === 'invalid' || tender.status === 'insufficient' || undefined"
                    aria-describedby="cash-help cash-status" @keydown="handleCashKeydown" />
                </div>
                <div class="quick-cash-row" role="group" :aria-label="t('Quick tender')">
                  <button type="button" class="quick-cash-btn exact" :disabled="selling" @click="setExactCash">{{ t('Exact amount') }}</button>
                  <button type="button" class="quick-cash-btn" :disabled="selling" :aria-label="t('Add 50,000 VND')" @click="addCash(50000)">+50k</button>
                  <button type="button" class="quick-cash-btn" :disabled="selling" :aria-label="t('Add 100,000 VND')" @click="addCash(100000)">+100k</button>
                  <button type="button" class="quick-cash-btn" :disabled="selling" :aria-label="t('Add 200,000 VND')" @click="addCash(200000)">+200k</button>
                  <button type="button" class="quick-cash-btn" :disabled="selling" :aria-label="t('Add 500,000 VND')" @click="addCash(500000)">+500k</button>
                  <button type="button" class="quick-cash-btn preset" :disabled="selling" :aria-label="t('500,000 VND')" @click="setCashPreset(500000)">500k</button>
                  <button type="button" class="quick-cash-btn preset" :disabled="selling" :aria-label="t('1,000,000 VND')" @click="setCashPreset(1000000)">1M</button>
                  <button type="button" class="quick-cash-btn preset" :disabled="selling" :aria-label="t('2,000,000 VND')" @click="setCashPreset(2000000)">2M</button>
                </div>
                <small id="cash-help">{{ t('Enter whole VND only. No separators or decimals.') }}</small>
              </div>
              <div class="cash-change">
                <span>{{ t('Change due') }}</span>
                <strong>{{ tender.status === 'ready' ? formatVnd(tender.change) : '—' }}</strong>
              </div>
              <p id="cash-status" class="cash-status" :data-status="tender.status" role="status" aria-live="polite">{{ cashStatus }}</p>
            </section>

            <div v-if="variant" class="sale-commit">
              <p v-if="variantCanSell"><strong>{{ t(canSell ? 'Cash received. Review the change before completing.' : 'Enter enough cash to complete the sale.') }}</strong><span>{{ t('This completes a paid order and hands over one pair immediately.') }}</span></p>
              <p v-else><strong>{{ t(candidateStateLabel(variant.saleState)) }}</strong><span>{{ t(stateHelp[variant.saleState]) }} {{ t('No cash was taken and no order was created.') }}</span></p>
              <div class="sale-commit-actions">
                <button class="text-button" type="button" :disabled="selling" @click="nextSale">{{ t('Clear selection') }}</button>
                <button type="button" :disabled="!canSell" @click="askSale">{{ t(selling ? 'Completing sale…' : 'Complete cash sale') }}</button>
              </div>
            </div>
            <p v-if="saleError" class="form-error" role="alert">{{ messageLabel(saleError) }}</p>
          </template>

          <article v-if="receipt" ref="receiptPanel" class="pos-receipt" tabindex="-1" aria-labelledby="receipt-title">
            <div class="receipt-mark" aria-hidden="true"><svg viewBox="0 0 24 24"><path d="m5 12 4 4L19 6" /></svg></div>
            <div>
              <h2 id="receipt-title">{{ t('Sale complete.') }}</h2>
              <p>{{ t('{sku} · Size {size} · {color} has been handed over.', { sku: receipt.sku, size: receipt.size, color: receipt.color }) }}</p>
              <dl>
                <div><dt>{{ t('Register lane') }}</dt><dd>{{ receipt.registerCode }}</dd></div>
                <div><dt>{{ t('Location name') }}</dt><dd>{{ receipt.locationCode }} · {{ t(receipt.locationName) }}</dd></div>
                <div><dt>{{ t('SKU') }}</dt><dd>{{ receipt.sku }}</dd></div>
                <div><dt>{{ t('Color') }}</dt><dd>{{ t(receipt.color) }}</dd></div>
                <div><dt>{{ t('EU size') }}</dt><dd>{{ receipt.size }}</dd></div>
                <div><dt>{{ t('Quantity') }}</dt><dd>{{ receipt.quantity }}</dd></div>
                <div><dt>{{ t('Unit price') }}</dt><dd>{{ formatVnd(receipt.unitPrice) }}</dd></div>
                <div><dt>{{ t('Total') }}</dt><dd>{{ formatVnd(receipt.total) }}</dd></div>
                <div><dt>{{ t('Tender') }}</dt><dd>{{ t('Cash payment') }}</dd></div>
                <div v-if="completedTender"><dt>{{ t('Cash received') }}</dt><dd>{{ formatVnd(completedTender.received) }}</dd></div>
                <div v-if="completedTender"><dt>{{ t('Change due') }}</dt><dd>{{ formatVnd(completedTender.change) }}</dd></div>
                <div><dt>{{ t('Sold') }}</dt><dd>{{ formatDateTime(receipt.soldAt) }}</dd></div>
                <div><dt>{{ t('Order') }}</dt><dd :title="receipt.orderId">{{ orderCode(receipt.orderId) }}<small class="receipt-uuid">{{ receipt.orderId }}</small></dd></div>
              </dl>
              <p v-if="shiftWarning" class="receipt-warning" role="status">{{ messageLabel(shiftWarning) }}</p>
              <div class="receipt-actions">
                <button class="primary-button" type="button" @click="nextSale">{{ t('Start next sale') }}</button>
                <button class="secondary-button print-receipt-btn" type="button" @click="printReceipt">
                  <svg viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" aria-hidden="true"><path d="M6 9V2h12v7M6 18H4a2 2 0 0 1-2-2v-5a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v5a2 2 0 0 1-2 2h-2"/><path d="M6 14h12v8H6z"/></svg>
                  {{ t('Print receipt') }}
                </button>
              </div>
            </div>
          </article>
        </section>

        <aside class="shift-rail" aria-labelledby="shift-rail-title">
          <h2 id="shift-rail-title">{{ t('Current shift') }}</h2>
          <dl>
            <div><dt>{{ t('Opened') }}</dt><dd>{{ formatDateTime(shift.openedAt) }}</dd></div>
            <div><dt>{{ t('Register lane') }}</dt><dd>{{ shift.register.code }}</dd></div>
            <div><dt>{{ t('Location code') }}</dt><dd>{{ shift.register.locationCode }}</dd></div>
            <div><dt>{{ t('Expected cash') }}</dt><dd>{{ formatVnd(shift.expectedCash) }}</dd></div>
          </dl>
          <p class="field-help">{{ t('Expected cash is accepted cash within a cashier shift. Actual counted cash and the difference are not recorded by this workflow.') }}</p>
          <details class="close-shift">
            <summary>{{ t('Close cashier shift') }}</summary>
            <p>{{ t(variant && !receipt ? 'Clear or complete the current sale before closing shift.' : 'Finish the active sale first. Closing prevents any new sale on this shift.') }}</p>
            <button type="button" :disabled="closing || selling || (!!variant && !receipt)" @click="closeShift">{{ t(closing ? 'Closing shift…' : 'Confirm close shift') }}</button>
          </details>
        </aside>
      </div>
    </template>

    <section v-if="error && !shift" class="inline-state" role="status"><h3>{{ t('Register status') }}</h3><p>{{ messageLabel(error) }}</p><button class="text-button" type="button" @click="load">{{ t('Refresh') }}</button></section>

    <dialog v-if="variant" ref="confirmDialog" class="terminal-dialog" aria-labelledby="pos-dialog-title" aria-describedby="pos-dialog-description" @cancel="closeDialog">
      <form method="dialog" @submit.prevent>
        <h2 id="pos-dialog-title">{{ t('Confirm cash sale') }}</h2>
        <p id="pos-dialog-description">{{ t('Confirm {received} received and {change} change for {sku}, size {size}? This immediately hands over one pair.', { received: tender.status === 'ready' ? formatVnd(tender.received) : '—', change: tender.status === 'ready' ? formatVnd(tender.change) : '—', sku: variant.sku, size: variant.size }) }}</p>
        <div><button class="text-button" type="button" @click="closeDialog">{{ t('Cancel') }}</button><button class="primary-button" type="button" :disabled="selling || tender.status !== 'ready'" @click="sell">{{ t('Complete sale') }}</button></div>
      </form>
    </dialog>
  </div>
</template>

<style scoped>
.cash-tender {
  padding: 1.25rem 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(10rem, .45fr);
  align-items: end;
  gap: 1rem 1.5rem;
  border-bottom: 1px solid var(--line);
}

.cash-entry { min-width: 0; display: grid; gap: .45rem; }
.cash-entry label { font-weight: 750; }
.cash-entry input {
  min-width: 0;
  min-height: 3.25rem;
  padding: .8rem .9rem;
  border: 1px solid var(--ink);
  border-radius: 0;
  color: var(--ink);
  background: var(--white);
  font-size: 1.2rem;
  font-weight: 750;
  font-variant-numeric: tabular-nums;
}
.cash-entry input[aria-invalid='true'] { border-color: var(--danger); }
.cash-entry small { color: var(--muted-readable); line-height: 1.4; }

.cash-change { min-width: 0; display: grid; gap: .4rem; }
.cash-change span { color: var(--muted-readable); font-size: .8rem; font-weight: 750; }
.cash-change strong { font-size: clamp(1.5rem, 2.2vw, 2rem); font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
.cash-status { grid-column: 1 / -1; margin: 0; font-weight: 750; line-height: 1.45; }
.cash-status[data-status='invalid'], .cash-status[data-status='insufficient'] { color: var(--danger); }
.cash-status[data-status='ready'] { color: var(--available); }

.quick-cash-row {
  display: flex;
  flex-wrap: wrap;
  gap: .35rem;
  margin-top: .4rem;
}
.quick-cash-btn {
  min-height: 44px;
  padding: .25rem .65rem;
  font-size: .82rem;
  font-weight: 750;
  border: 1px solid var(--border);
  background: var(--paper);
  color: var(--ink);
  cursor: pointer;
  transition: all 120ms ease-out;
}
.quick-cash-btn:hover:not(:disabled) {
  background: var(--ink);
  color: var(--white);
  border-color: var(--ink);
}
.quick-cash-btn.exact {
  background: var(--ink);
  color: var(--white);
  border-color: var(--ink);
}
.quick-cash-btn.exact:hover:not(:disabled) {
  background: var(--accent-surface);
  border-color: var(--accent-surface);
}
.quick-cash-btn.preset {
  font-variant-numeric: tabular-nums;
  background: var(--white);
}

.receipt-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: .75rem;
  margin-top: 1.5rem;
}
.print-receipt-btn {
  display: inline-flex;
  align-items: center;
  gap: .45rem;
  min-height: 3.25rem;
  padding: .8rem 1.15rem;
  border: 1px solid rgba(255, 255, 255, .7);
  background: transparent;
  color: var(--white);
  font-weight: 750;
  cursor: pointer;
  transition: all 150ms ease;
}
.print-receipt-btn:hover {
  background: var(--white);
  color: var(--available);
  border-color: var(--white);
}

@media (max-width: 760px) {
  .cash-tender { grid-template-columns: 1fr; }
  .cash-status { grid-column: 1; }
}

@media print {
  .site-header, .pos-heading, .shift-rail, .receipt-actions, .shift-strip { display: none !important; }
  .pos-page { padding: 0 !important; }
  .pos-receipt { color: #000 !important; background: #fff !important; box-shadow: none !important; border: 1px dashed #000 !important; }
  .pos-receipt dt { color: #555 !important; }
  .pos-receipt dd { color: #000 !important; }
}
</style>
