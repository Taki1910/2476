<script setup lang="ts">
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { RouterLink } from 'vue-router'
import { ApiError, api, type InventoryReport, type NetSalesReport, type ProductSalesReport, type ReconciliationEntry, type ReconciliationReport, type ReportScope } from '../api'
import { errorCopy, formatDateTime, formatVnd } from '../format'
import { messageLabel, statusLabel, t } from '../i18n'
import { session } from '../session'
import { submitManualReconciliation, type ManualReconciliationState } from '../payment-reconciliation'

const scope = ref<ReportScope>()
const net = ref<NetSalesReport>()
const products = ref<ProductSalesReport>()
const inventory = ref<InventoryReport>()
const reconciliation = ref<ReconciliationReport>()
const exceptionLedger = ref<ReconciliationReport>()
const filters = reactive({ locationId: '', fromDate: '', toDate: '', sku: '' })
const state = reactive({ loadingScope: true, refreshing: false, error: '' })
const pageSize = 50
type PagedReport = 'inventory' | 'reconciliation' | 'exceptions'
const pageLoading = reactive({ inventory: false, reconciliation: false, exceptions: false })
const pageError = reactive({ inventory: '', reconciliation: '', exceptions: '' })
const refreshAnnouncement = ref('')
const reconciliationNotice = ref('')
const reconciliationNoticeError = ref(false)
const reconcilingAttempt = ref('')
const reconciliationCommands = new Map<string, ManualReconciliationState>()
let generation = 0
let active = true
function clearReports() {
  net.value = undefined
  products.value = undefined
  inventory.value = undefined
  reconciliation.value = undefined
  exceptionLedger.value = undefined
  pageLoading.inventory = pageLoading.reconciliation = pageLoading.exceptions = false
  pageError.inventory = pageError.reconciliation = pageError.exceptions = ''
  refreshAnnouncement.value = ''
}
watch(() => [filters.locationId, filters.fromDate, filters.toDate, filters.sku], () => {
  generation++
  clearReports()
  state.refreshing = false
}, { flush: 'sync' })
onBeforeUnmount(() => { active = false; generation++ })

const location = computed(() => net.value?.context.scope)
const exceptions = computed(() => exceptionLedger.value?.entries.filter(entry => entry.exception) ?? [])
const financialEntries = computed(() => reconciliation.value?.entries.filter(entry => !entry.exception) ?? [])
const hasReports = computed(() => Boolean(net.value && products.value && inventory.value && reconciliation.value && exceptionLedger.value))
const lowStock = computed(() => inventory.value?.lowStockCount ?? inventory.value?.rows.filter(row => row.available <= 2).length ?? 0)
function shiftIsoDate(isoDate: string, days: number): string {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(isoDate)) return ''
  const date = new Date(`${isoDate}T00:00:00Z`)
  if (Number.isNaN(date.getTime())) return ''
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}
const inclusiveEndDate = computed(() => filters.toDate)
const exclusiveToDate = computed(() => shiftIsoDate(filters.toDate, 1))
const orderCode = (id: string) => /^[0-9a-f]{8}-/i.test(id) ? `SC-${id.slice(0, 8).toUpperCase()}` : id
function csvCell(value: unknown) {
  const text = String(value ?? '')
  return /[",\r\n]/.test(text) ? `"${text.replace(/"/g, '""')}"` : text
}
function exportCsv() {
  if (!hasReports.value || !net.value || !products.value || !reconciliation.value) return
  const lines: string[] = [
    ['Section', 'SKU / Order', 'Size / Status', 'Gross / Amount', 'Discount / Category', 'Reversals', 'Net / Impact', 'Occurred'].map(csvCell).join(','),
    ...products.value.rows.map(row => ['PRODUCT_SALES', row.sku, row.size, row.grossSales, `${row.itemDiscount}/${row.orderDiscount}/${row.voucherDiscount}`, row.successfulVoids, row.netSales, ''].map(csvCell).join(',')),
    ...financialEntries.value.map(entry => ['RECONCILIATION', entry.orderId, entry.status, entry.amount, entry.category, '', entry.netEffect, entry.occurredAt].map(csvCell).join(',')),
  ]
  const blob = new Blob([`\uFEFF${lines.join('\r\n')}`], { type: 'text/csv;charset=utf-8;' })
  const url = URL.createObjectURL(blob)
  const link = document.createElement('a')
  link.href = url
  link.download = `shoe-commerce-report-${location.value?.locationCode ?? 'location'}-${filters.fromDate}-${filters.toDate}.csv`
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  URL.revokeObjectURL(url)
}
const breakdown = computed(() => net.value ? [
  ['Merchandise before discounts', net.value.merchandiseGross],
  ['Item discounts', net.value.itemDiscount], ['Order discounts', net.value.orderDiscount],
  ['Voucher discounts', net.value.voucherDiscount], ['Paid merchandise before reversals', net.value.merchandiseNetBeforeReversal],
  ['Shipping before discounts', net.value.shippingGross], ['Shipping discounts', net.value.shippingDiscount],
  ['Paid shipping before reversals', net.value.shippingNetBeforeReversal], ['Merchandise reversals', net.value.merchandiseVoids],
  ['Shipping reversals', net.value.shippingVoids], ['Unallocated legacy reversals', net.value.unallocatedLegacyVoids],
] as [string, string][] : [])

async function refresh(pages: Partial<Record<PagedReport, number>> = {}) {
  const request = ++generation
  clearReports()
  if (!filters.locationId || !filters.fromDate || !filters.toDate) return
  if (filters.fromDate > filters.toDate) {
    state.error = t('Start date must be on or before end date.')
    return
  }
  const apiToDate = exclusiveToDate.value
  if (!apiToDate) {
    state.error = t('Start date must be on or before end date.')
    return
  }
  state.refreshing = true
  state.error = ''
  try {
    const [nextNet, nextProducts, nextInventory, nextReconciliation, nextExceptions] = await Promise.all([
      operationsApi.netSales(filters.fromDate, apiToDate, filters.locationId),
      operationsApi.productSales(filters.fromDate, apiToDate, filters.locationId),
      operationsApi.inventoryReport(filters.locationId, filters.sku.trim(), { page: pages.inventory ?? 0, size: pageSize }),
      fetchReconciliationPage(pages.reconciliation ?? 0, false),
      fetchReconciliationPage(pages.exceptions ?? 0, true),
    ])
    if (request !== generation) return
    net.value = nextNet
    products.value = nextProducts
    inventory.value = nextInventory
    reconciliation.value = nextReconciliation
    exceptionLedger.value = nextExceptions
    refreshAnnouncement.value = t('Reports refreshed. Data is current as of {time}.', { time: formatDateTime(nextNet.context.asOf) })
  } catch (error) {
    if (request === generation) state.error = errorCopy(error)
  } finally {
    if (request === generation) state.refreshing = false
  }
}

function fetchReconciliationPage(page: number, exceptionsOnly: boolean) {
  return operationsApi.reconciliation(filters.fromDate, exclusiveToDate.value, filters.locationId,
    exceptionsOnly ? { page, size: pageSize, exceptionsOnly } : { page, size: pageSize })
}

async function changePage(report: PagedReport, page: number) {
  if (page < 0 || !hasReports.value || pageLoading[report] || reconcilingAttempt.value) return
  const request = generation
  const paging = { page, size: pageSize }
  pageLoading[report] = true
  pageError[report] = ''
  try {
    if (report === 'inventory') {
      const result = await operationsApi.inventoryReport(filters.locationId, filters.sku.trim(), paging)
      if (request === generation) inventory.value = result
    } else {
      const result = await fetchReconciliationPage(page, report === 'exceptions')
      if (request === generation) {
        if (report === 'exceptions') exceptionLedger.value = result
        else reconciliation.value = result
      }
    }
  } catch (error) {
    if (request !== generation) return
    if (error instanceof ApiError && (error.status === 401 || error.status === 403)) {
      generation++
      clearReports()
      state.error = errorCopy(error)
    } else {
      pageError[report] = errorCopy(error)
    }
  } finally {
    if (request === generation) pageLoading[report] = false
  }
}

async function loadScope() {
  state.loadingScope = true
  state.error = ''
  try {
    scope.value = await operationsApi.reportScope()
    if (!active) return
    filters.fromDate = scope.value.defaultFromDate
    const priorDay = shiftIsoDate(scope.value.defaultToDate, -1)
    filters.toDate = priorDay && priorDay >= scope.value.defaultFromDate ? priorDay : scope.value.defaultToDate
    filters.locationId = scope.value.locations[0]?.locationId ?? ''
    if (filters.locationId) await refresh()
  } catch (error) {
    state.error = errorCopy(error)
  } finally {
    state.loadingScope = false
  }
}

onMounted(loadScope)

const canReconcile = (entry: ReconciliationEntry) => entry.category === 'PAYMENT_REVIEW'
  && entry.status === 'REVIEW_REQUIRED'
  && !!session.account?.permissions.includes('PAYMENT_RECONCILE')

function reviewReason(entry: ReconciliationEntry): string {
  switch (entry.category) {
    case 'PAYMENT_REVIEW':
      return 'The provider reported payment, but the order was not confirmed. This amount is not recognized as a completed sale.'
    case 'REVERSAL_EVIDENCE_CONFLICT':
      return 'VNPAY evidence conflicts with the recorded reversal. Review the provider evidence before adjusting the transaction.'
    case 'REFUND_RECONCILIATION':
      return 'The refund outcome is unresolved or its allocation was released.'
    default:
      return 'The reversal outcome is unresolved or its allocation was released. It is not a successful void.'
  }
}

async function reconcileEntry(entry: ReconciliationEntry) {
  if (!canReconcile(entry) || reconcilingAttempt.value || pageLoading.exceptions) return
  const request = generation
  const command = reconciliationCommands.get(entry.referenceId) ?? {}
  reconciliationCommands.set(entry.referenceId, command)
  reconcilingAttempt.value = entry.referenceId
  reconciliationNotice.value = ''
  reconciliationNoticeError.value = false
  try {
    const result = await submitManualReconciliation(command, entry.referenceId,
      key => operationsApi.reconcilePaymentAttempt(entry.referenceId, key))
    reconciliationCommands.delete(entry.referenceId)
    if (request !== generation) return
    const refreshGeneration = generation + 1
    await refresh({
      inventory: inventory.value?.pagination?.page,
      reconciliation: reconciliation.value?.pagination?.page,
      exceptions: exceptionLedger.value?.pagination?.page,
    })
    if (refreshGeneration !== generation || !hasReports.value) return
    reconciliationNotice.value = t(result.outcome === 'RESOLVED_PAID' || result.outcome === 'RESOLVED_FAILED'
      ? 'Resolved' : result.outcome === 'STILL_REVIEW_REQUIRED' ? 'Still requires review' : 'Still unresolved')
  } catch (error) {
    if (request !== generation) return
    reconciliationNoticeError.value = true
    reconciliationNotice.value = t(error instanceof ApiError && error.code === 'PAYMENT_PROVIDER_UNAVAILABLE'
      ? 'Provider unavailable'
      : error instanceof ApiError && error.code === 'PAYMENT_RECONCILIATION_RESULT_MISMATCH'
        ? 'Result mismatch'
        : error instanceof ApiError && error.code === 'CONCURRENCY_RETRY_REQUIRED'
          ? 'Concurrent update. Retry the same action.'
          : error instanceof ApiError && error.code === 'PAYMENT_RECONCILIATION_IN_PROGRESS'
            ? 'Reconciliation is still in progress.' : 'Reconciliation failed safely.')
  } finally {
    reconcilingAttempt.value = ''
  }
}
</script>

<template>
  <article class="reports-page">
    <header class="reports-heading">
      <div>
        <p class="eyebrow">{{ t('Operations / branch-scoped reporting') }}</p>
        <h1>{{ t('Revenue & inventory reports') }}</h1>
      </div>
      <p>{{ t('Review revenue, product sales, current inventory, and payment reconciliation for the selected location.') }}</p>
    </header>

    <div v-if="state.loadingScope" class="report-loading" role="status" aria-live="polite">
      <span class="loader-mark" aria-hidden="true"></span>
      {{ t('Loading reporting scope…') }}
    </div>

    <section v-else-if="state.error && !scope" class="inline-state" role="alert">
      <h2>{{ t('Session service unavailable') }}</h2><p>{{ messageLabel(state.error) }}</p>
      <button class="text-button" type="button" @click="loadScope">{{ t('Retry') }}</button>
    </section>
    <section v-else-if="!scope?.locations.length" class="report-empty">
      <p class="eyebrow">{{ t('No assigned scope') }}</p>
      <h2>{{ t('No reporting location is available.') }}</h2>
      <p>{{ t('Ask an administrator to add an active branch and location assignment, then retry.') }}</p>
      <button class="primary-button" type="button" @click="loadScope">{{ t('Retry scope') }}</button>
    </section>

    <template v-else>
      <form class="report-filters" :aria-label="t('Report filters')" @submit.prevent="refresh()">
        <div class="report-field report-location-field">
          <label for="report-location">{{ t('Location') }}</label>
          <select id="report-location" v-model="filters.locationId" required>
            <option v-for="item in scope.locations" :key="item.locationId" :value="item.locationId">
              {{ item.branchCode }} / {{ item.locationCode }} — {{ t(item.locationName) }}
            </option>
          </select>
        </div>
        <div class="report-field">
          <label for="report-from">{{ t('Start date') }} <span>{{ t('(included)') }}</span></label>
          <input id="report-from" v-model="filters.fromDate" type="date" required>
        </div>
        <div class="report-field">
          <label for="report-to">{{ t('End date') }} <span>{{ t('(included)') }}</span></label>
          <input id="report-to" v-model="filters.toDate" type="date" required>
        </div>
        <div class="report-field">
          <label for="report-sku">{{ t('Inventory SKU') }} <span>{{ t('(optional)') }}</span></label>
          <input id="report-sku" v-model="filters.sku" maxlength="64" autocomplete="off" :placeholder="t('All SKUs')">
        </div>
        <button type="submit" :disabled="state.refreshing">
          {{ t(state.refreshing ? 'Refreshing…' : 'Refresh reports') }}
        </button>
      </form>

      <p v-if="state.error" class="report-error" role="alert">
        {{ messageLabel(state.error) }}
        <button type="button" @click="refresh()">{{ t('Retry') }}</button>
      </p>
      <p class="sr-only" role="status" aria-live="polite">{{ refreshAnnouncement }}</p>

      <div v-if="hasReports" :aria-busy="state.refreshing">
        <aside class="report-scope" :aria-label="t('Report scope and freshness')">
          <p><strong>{{ t(location?.branchName ?? '') }}</strong> / {{ t(location?.locationName ?? '') }}</p>
          <p><span>{{ t('Business time') }}</span> {{ net?.context.businessTimezone }} · {{ filters.fromDate === inclusiveEndDate ? filters.fromDate : `${filters.fromDate} – ${inclusiveEndDate}` }}</p>
          <p><span>{{ t('As of') }}</span> {{ formatDateTime(net!.context.asOf) }}</p>
          <button class="secondary-button report-export-button" type="button" @click="exportCsv">{{ t('Export CSV') }}</button>
        </aside>

        <dl class="report-overview" :aria-label="t('Reporting summary')">
          <div><dt>{{ t('Net sales') }}</dt><dd>{{ formatVnd(net!.netSales) }}</dd></div>
          <div><dt>{{ t('Online / POS') }}</dt><dd><span class="money">{{ formatVnd(net!.onlineGross) }}</span> / <span class="money">{{ formatVnd(net!.posGross) }}</span></dd></div>
          <div><dt>{{ t('SKUs with sales') }}</dt><dd>{{ products!.rows.length }} SKU</dd></div>
          <div><dt>{{ t('Low / zero stock') }}</dt><dd>{{ lowStock }}</dd></div>
          <div :data-alert="net!.exceptionCount > 0"><dt>{{ t('Reconciliation') }}</dt><dd>{{ net!.exceptionCount }}</dd></div>
        </dl>

        <div v-if="net!.exceptionCount > 0" class="report-exception-banner" role="alert">
          <p>
            <strong>{{ t('{count} transactions require reconciliation review', { count: net!.exceptionCount }) }}</strong>
            <span>{{ t('{amount} excluded from net sales until settled.', { amount: formatVnd(net!.exceptionAmount) }) }}</span>
          </p>
          <a class="secondary-button" href="#exceptions">{{ t('Review exceptions') }} →</a>
        </div>

        <nav class="report-index" :aria-label="t('Report sections')">
          <a href="#net-sales">01 {{ t('Revenue overview') }}</a><a href="#product-sales">02 {{ t('Revenue by product') }}</a><a href="#inventory">03 {{ t('Current inventory') }}</a><a href="#reconciliation">04 {{ t('Payment reconciliation') }}</a><a href="#exceptions">05 {{ t('Transactions requiring review') }}</a>
        </nav>

        <section id="net-sales" class="report-section">
          <header class="report-section-heading">
            <p>01</p>
            <div>
              <p class="eyebrow">{{ t('Net sales') }} / VND</p>
              <h2>{{ t('Revenue overview') }}</h2>
            </div>
          </header>
          <div class="sales-equation" :aria-label="t('Online sales plus point of sale cash minus successful reversals equals net sales')">
            <div><span>{{ t('Online successful') }}</span><strong>{{ formatVnd(net!.onlineGross) }}</strong></div>
            <b aria-hidden="true">+</b>
            <div><span>{{ t('POS cash') }}</span><strong>{{ formatVnd(net!.posGross) }}</strong></div>
            <b aria-hidden="true">−</b>
            <div><span>{{ t('Successful reversals') }}</span><strong>{{ formatVnd(net!.successfulVoids) }}</strong></div>
            <b aria-hidden="true">=</b>
            <div class="equation-net"><span>{{ t('Net sales') }}</span><strong>{{ formatVnd(net!.netSales) }}</strong></div>
          </div>
          <p class="report-note">{{ t('Settled receipts {gross}. Financial exceptions: {count}, worth {amount}, excluded from the equation.', { gross: formatVnd(net!.grossSales), count: net!.exceptionCount, amount: formatVnd(net!.exceptionAmount) }) }}</p>
          <div class="report-table-wrap" tabindex="0" :aria-label="t('Merchandise and shipping breakdown')">
            <table class="report-breakdown-table">
              <thead><tr><th>{{ t('Merchandise and shipping breakdown') }}</th><th class="number">VND</th></tr></thead>
              <tbody><tr v-for="[label, amount] in breakdown" :key="label"><th scope="row" :data-label="t('Merchandise and shipping breakdown')">{{ t(label) }}</th><td class="number" data-label="VND">{{ formatVnd(amount) }}</td></tr></tbody>
            </table>
          </div>
          <p v-if="net!.unallocatedLegacyVoids !== '0'" class="report-note" role="status">{{ t('Legacy reversals are not assigned to products. Review the legacy amount when reconciling product totals.') }}</p>
          <p class="report-note">{{ t('Sales channels are not cash counts. Online payments do not add to register cash.') }}</p>
          <details class="cash-explanation"><summary>{{ t('How net revenue is calculated') }}</summary><p>{{ t('Online sales plus point of sale cash minus successful reversals equals net sales') }}</p></details>
          <details class="cash-explanation"><summary>{{ t('Cash reconciliation') }}</summary><p>{{ t('Expected cash is accepted cash within a cashier shift. Actual counted cash and the difference are not recorded by this workflow.') }}</p></details>
        </section>

        <section id="product-sales" class="report-section">
          <header class="report-section-heading">
            <p>02</p>
            <div>
              <p class="eyebrow">{{ t('Confirmed order prices') }}</p>
              <h2>{{ t('Revenue by product') }}</h2>
            </div>
          </header>
          <div v-if="products!.rows.length" class="report-table-wrap" tabindex="0" :aria-label="t('Product sales table')">
            <table class="responsive-report-table">
              <thead><tr><th>SKU</th><th>{{ t('Size') }}</th><th class="number">{{ t('Gross') }}</th><th class="number">{{ t('Item discounts') }}</th><th class="number">{{ t('Order discounts') }}</th><th class="number">{{ t('Voucher discounts') }}</th><th class="number">{{ t('Paid merchandise before reversals') }}</th><th class="number">{{ t('Reversals') }}</th><th class="number">{{ t('Net') }}</th></tr></thead>
              <tbody>
                <tr v-for="row in products!.rows" :key="row.variantId">
                  <th scope="row" data-label="SKU">{{ row.sku }}</th><td :data-label="t('Size')">{{ row.size }}</td><td class="number" :data-label="t('Gross')">{{ formatVnd(row.grossSales) }}</td><td class="number" :data-label="t('Item discounts')">{{ formatVnd(row.itemDiscount) }}</td><td class="number" :data-label="t('Order discounts')">{{ formatVnd(row.orderDiscount) }}</td><td class="number" :data-label="t('Voucher discounts')">{{ formatVnd(row.voucherDiscount) }}</td><td class="number" :data-label="t('Paid merchandise before reversals')">{{ formatVnd(row.merchandiseNetBeforeReversal) }}</td><td class="number" :data-label="t('Reversals')">{{ formatVnd(row.successfulVoids) }}</td><td class="number report-total" :data-label="t('Net')">{{ formatVnd(row.netSales) }}</td>
                </tr>
              </tbody>
              <tfoot><tr><th colspan="2" scope="row">{{ t('All reported products') }}</th><td class="number" :data-label="t('Gross')">{{ formatVnd(products!.grossSales) }}</td><td class="number" :data-label="t('Item discounts')">{{ formatVnd(products!.itemDiscount) }}</td><td class="number" :data-label="t('Order discounts')">{{ formatVnd(products!.orderDiscount) }}</td><td class="number" :data-label="t('Voucher discounts')">{{ formatVnd(products!.voucherDiscount) }}</td><td class="number" :data-label="t('Paid merchandise before reversals')">{{ formatVnd(products!.merchandiseNetBeforeReversal) }}</td><td class="number" :data-label="t('Reversals')">{{ formatVnd(products!.successfulVoids) }}</td><td class="number" :data-label="t('Net')">{{ formatVnd(products!.netSales) }}</td></tr></tfoot>
            </table>
          </div>
          <p v-else class="inline-empty">{{ t('No successful sales or voids fall inside this interval.') }}</p>
        </section>

        <section id="inventory" class="report-section">
          <header class="report-section-heading">
            <p>03</p>
            <div>
              <p class="eyebrow">{{ t('Current at report time') }}</p>
              <h2>{{ t('Current inventory') }}</h2>
            </div>
          </header>
          <div v-if="inventory!.rows.length" class="report-table-wrap" tabindex="0" :aria-label="t('Inventory balance table')">
            <table class="responsive-report-table">
              <thead><tr><th>{{ t('Product') }}</th><th>SKU</th><th>{{ t('Size') }}</th><th class="number">{{ t('On hand') }}</th><th class="number">{{ t('Reserved') }}</th><th class="number">{{ t('Available') }}</th><th>{{ t('Updated') }}</th></tr></thead>
              <tbody><tr v-for="row in inventory!.rows" :key="row.variantId"><th scope="row" :data-label="t('Product')">{{ row.productName }}</th><td data-label="SKU">{{ row.sku }}</td><td :data-label="t('Size')">{{ row.size }}</td><td class="number" :data-label="t('On hand')">{{ row.onHand }}</td><td class="number" :data-label="t('Reserved')">{{ row.reserved }}</td><td class="number report-total" :data-label="t('Available')">{{ row.available }}</td><td :data-label="t('Updated')">{{ formatDateTime(row.updatedAt) }}</td></tr></tbody>
            </table>
          </div>
          <p v-else class="inline-empty">{{ t(inventory!.pagination?.page ? 'No inventory balances on this page.' : 'No inventory balance matches this location and SKU filter.') }}</p>
          <div class="evidence-grid">
            <section>
              <h3>{{ t('Recent stock movements') }} <span>{{ inventory!.movements.length }}</span></h3>
              <ol v-if="inventory!.movements.length" class="evidence-list">
                <li v-for="movement in inventory!.movements.slice(0, 12)" :key="movement.id">
                  <div><strong>{{ statusLabel(movement.type) }}</strong><span>{{ movement.sku }}</span></div>
                  <p>{{ t('On hand') }} {{ movement.onHandDelta > 0 ? '+' : '' }}{{ movement.onHandDelta }} · {{ t('Reserved') }} {{ movement.reservedDelta > 0 ? '+' : '' }}{{ movement.reservedDelta }}</p>
                  <time :datetime="movement.occurredAt">{{ formatDateTime(movement.occurredAt) }}</time>
                </li>
              </ol>
              <p v-else class="inline-empty">{{ t('No stock movement evidence for this selection.') }}</p>
            </section>
            <section>
              <h3>{{ t('Contributing reservations') }} <span>{{ inventory!.reservations.length }}</span></h3>
              <ol v-if="inventory!.reservations.length" class="evidence-list">
                <li v-for="reservation in inventory!.reservations" :key="reservation.id">
                  <div><strong>{{ statusLabel(reservation.status) }}</strong><span>{{ reservation.sku }}</span></div>
                  <p>{{ t('Quantity') }} {{ reservation.quantity }}</p>
                  <time :datetime="reservation.createdAt">{{ formatDateTime(reservation.createdAt) }}</time>
                </li>
              </ol>
              <p v-else class="inline-empty">{{ t('No active, adopted, or committed reservation contributes evidence.') }}</p>
            </section>
          </div>
          <nav v-if="inventory!.pagination && (inventory!.pagination.page > 0 || inventory!.pagination.hasNext)"
            class="report-controls" :aria-label="t('Inventory pages')" :aria-busy="pageLoading.inventory">
            <button type="button" :disabled="pageLoading.inventory || !!reconcilingAttempt || inventory!.pagination.page === 0"
              @click="changePage('inventory', inventory!.pagination.page - 1)">{{ t('Previous') }}</button>
            <span aria-live="polite">{{ t('Page {page}', { page: inventory!.pagination.page + 1 }) }}</span>
            <button type="button" :disabled="pageLoading.inventory || !!reconcilingAttempt || !inventory!.pagination.hasNext"
              @click="changePage('inventory', inventory!.pagination.page + 1)">{{ t('Next') }}</button>
          </nav>
          <p v-if="pageError.inventory" class="report-error" role="alert">{{ messageLabel(pageError.inventory) }}</p>
        </section>

        <section id="reconciliation" class="report-section">
          <header class="report-section-heading">
            <p>04</p>
            <div>
              <p class="eyebrow">{{ t('Recorded payment sources') }}</p><h2>{{ t('Payment reconciliation') }}</h2>
            </div>
          </header>
          <section id="exceptions" class="exception-ledger" :data-empty="exceptions.length === 0">
            <h3>{{ t('Transactions requiring review') }} <span>{{ exceptionLedger!.pagination ? exceptionLedger!.exceptionCount : exceptions.length }}</span></h3>
            <p v-if="reconciliationNotice" :class="reconciliationNoticeError ? 'report-error' : 'report-note'"
              :role="reconciliationNoticeError ? 'alert' : 'status'">{{ reconciliationNotice }}</p>
            <p v-if="!exceptions.length">{{ t(exceptionLedger!.exceptionCount > 0 ? 'No exceptions on this page.' : 'No payment reconciliation issue requires review in this interval.') }}</p>
            <p v-else>{{ t('Exceptions have no effect on net sales until settlement is recorded.') }}</p>
            <ol v-if="exceptions.length" class="reconciliation-list">
              <li v-for="entry in exceptions" :key="entry.referenceId">
                <div><strong>{{ statusLabel(entry.status) }}</strong><span>{{ statusLabel(entry.category) }}</span></div>
                <p>{{ formatVnd(entry.amount) }} · {{ t('Excluded from net') }}</p>
                <code :title="entry.orderId">{{ orderCode(entry.orderId) }}</code>
                <details class="exception-details">
                  <summary>{{ t('Details and next action') }}</summary>
                  <dl>
                    <div><dt>{{ t('Transaction reference') }}</dt><dd>{{ entry.referenceId }}</dd></div>
                    <div><dt>{{ t('Order reference') }}</dt><dd :title="entry.orderId">{{ orderCode(entry.orderId) }}</dd></div>
                    <div><dt>{{ t('Occurred') }}</dt><dd><time :datetime="entry.occurredAt">{{ formatDateTime(entry.occurredAt) }}</time> · Asia/Ho_Chi_Minh</dd></div>
                    <div><dt>{{ t('Revenue impact') }}</dt><dd class="money">{{ formatVnd(entry.netEffect) }}</dd></div>
                  </dl>
                  <p><strong>{{ t('Reason for review') }}:</strong> {{ t(reviewReason(entry)) }}</p>
                  <p>{{ t(canReconcile(entry) ? 'Use the stored transaction reference to query VNPAY. The server verifies the signed result before any legal state change.' : 'Keep both references for the authorized financial review.') }}</p>
                  <button v-if="canReconcile(entry)" type="button" class="text-button"
                    :disabled="Boolean(reconcilingAttempt) || pageLoading.exceptions" @click="reconcileEntry(entry)">
                    {{ t(reconcilingAttempt === entry.referenceId ? 'Reconciling…' : 'Reconcile with VNPAY') }}
                  </button>
                  <RouterLink v-if="session.account?.permissions.includes('PAYMENT_RECONCILE') && ['REFUND_RECONCILIATION', 'REVERSAL_EVIDENCE_CONFLICT'].includes(entry.category)"
                    class="text-button" :to="{ name: 'refund-operations', query: { order: entry.orderId } }">{{ t('Open refund review') }}</RouterLink>
                </details>
              </li>
            </ol>
            <nav v-if="exceptionLedger!.pagination && (exceptionLedger!.pagination.page > 0 || exceptionLedger!.pagination.hasNext)"
              class="report-controls" :aria-label="t('Exception pages')" :aria-busy="pageLoading.exceptions">
              <button type="button" :disabled="pageLoading.exceptions || !!reconcilingAttempt || exceptionLedger!.pagination.page === 0"
                @click="changePage('exceptions', exceptionLedger!.pagination.page - 1)">{{ t('Previous') }}</button>
              <span aria-live="polite">{{ t('Page {page}', { page: exceptionLedger!.pagination.page + 1 }) }}</span>
              <button type="button" :disabled="pageLoading.exceptions || !!reconcilingAttempt || !exceptionLedger!.pagination.hasNext"
                @click="changePage('exceptions', exceptionLedger!.pagination.page + 1)">{{ t('Next') }}</button>
            </nav>
            <p v-if="pageError.exceptions" class="report-error" role="alert">{{ messageLabel(pageError.exceptions) }}</p>
          </section>
          <div v-if="financialEntries.length" class="report-table-wrap" tabindex="0" :aria-label="t('Financial reconciliation table')">
            <table class="responsive-report-table">
              <thead><tr><th>{{ t('Payment source') }}</th><th>{{ t('Status') }}</th><th>{{ t('Order') }}</th><th>{{ t('Occurred') }}</th><th class="number">{{ t('Amount') }}</th><th class="number">{{ t('Revenue impact') }}</th></tr></thead>
              <tbody><tr v-for="entry in financialEntries" :key="entry.referenceId"><th scope="row" :data-label="t('Source')">{{ statusLabel(entry.category) }}</th><td :data-label="t('Status')">{{ statusLabel(entry.status) }}</td><td :data-label="t('Order')"><code :title="entry.orderId">{{ orderCode(entry.orderId) }}</code></td><td :data-label="t('Occurred')">{{ formatDateTime(entry.occurredAt) }}</td><td class="number" :data-label="t('Amount')">{{ formatVnd(entry.amount) }}</td><td class="number report-total" :data-label="t('Net effect')">{{ formatVnd(entry.netEffect) }}</td></tr></tbody>
            </table>
          </div>
          <p v-else class="inline-empty">{{ t(reconciliation!.pagination && (reconciliation!.pagination.page > 0 || reconciliation!.pagination.hasNext) ? 'No successful financial entries on this page.' : 'No successful payment, cash tender, or void facts fall inside this interval.') }}</p>
          <nav v-if="reconciliation!.pagination && (reconciliation!.pagination.page > 0 || reconciliation!.pagination.hasNext)"
            class="report-controls" :aria-label="t('Reconciliation pages')" :aria-busy="pageLoading.reconciliation">
            <button type="button" :disabled="pageLoading.reconciliation || !!reconcilingAttempt || reconciliation!.pagination.page === 0"
              @click="changePage('reconciliation', reconciliation!.pagination.page - 1)">{{ t('Previous') }}</button>
            <span aria-live="polite">{{ t('Page {page}', { page: reconciliation!.pagination.page + 1 }) }}</span>
            <button type="button" :disabled="pageLoading.reconciliation || !!reconcilingAttempt || !reconciliation!.pagination.hasNext"
              @click="changePage('reconciliation', reconciliation!.pagination.page + 1)">{{ t('Next') }}</button>
          </nav>
          <p v-if="pageError.reconciliation" class="report-error" role="alert">{{ messageLabel(pageError.reconciliation) }}</p>
        </section>
      </div>
    </template>
  </article>
</template>
