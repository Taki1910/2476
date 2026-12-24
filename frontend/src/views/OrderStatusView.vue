<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import { api, type Order } from '../api'
import { isCash, canOpenVnPay, errorCopy, formatDateTime, formatExpiry, pendingCashLabel } from '../format'
import { commerceCount, messageLabel, t } from '../i18n'
import CommerceItems from '../components/CommerceItems.vue'
import DemoPickupDetails from '../components/DemoPickupDetails.vue'
import OrderPriceBreakdown from '../components/OrderPriceBreakdown.vue'
import ReturnRequestsPanel from '../components/ReturnRequestsPanel.vue'
import { paymentDestination, recoverablePayment } from '../checkout'
import { submitRetryableCommand, type RetryableCommand } from '../retryable-command'

const route = useRoute()
const order = ref<Order>()
const loading = ref(true)
const busy = ref(false)
const error = ref('')
const statusRegion = ref<HTMLElement>()
const cancelDialog = ref<HTMLDialogElement>()
const orderId = computed(() => String(route.params.id))
const terminalCommand = ref<RetryableCommand>()
const cancelMode = ref<'UNPAID' | 'PAID'>('PAID')
const savedRefundAction = computed(() => {
  if (order.value?.financialVoidStatus !== 'PROCESSING') return undefined
  return (['CANCEL', 'RETRY_VOID'] as const).find(action =>
    terminalCommand.value?.fingerprint === JSON.stringify([action, order.value?.id]))
})
let disposed = false
let loadGeneration = 0

const fulfillmentLabel = { PENDING: 'Awaiting acceptance', PICKING: 'Picking', PREPARED: 'Prepared', OUT_FOR_DELIVERY: 'Out for delivery', DELIVERED: 'Delivered', HANDED_OVER: 'Picked up', CANCELLED: 'Cancelled' }
const refundLabel = { PROCESSING: 'Refund processing', SUCCEEDED: 'Payment refunded', FAILED_RETRYABLE: 'Refund retry needed', UNKNOWN: 'Refund confirmation pending', REVIEW_REQUIRED: 'Refund under review' }
const paymentLabel = { PENDING_PAYMENT: 'Payment needed', PAID: 'Paid', CANCELLED: 'Order cancelled' }

const journey = computed(() => {
  const current = order.value
  if (!current) return []
  const events = [
    { label: 'Created at', at: current.createdAt },
    { label: 'Paid', at: current.paidAt },
    { label: 'Accepted', at: current.acceptedAt },
    { label: 'Ready', at: current.readyAt },
    { label: 'Dispatched', at: current.dispatchedAt },
    { label: 'Delivered', at: current.deliveredAt },
    { label: 'Handed over', at: current.handedOverAt },
    { label: 'Cancelled', at: current.fulfillmentCancelledAt ?? current.cancelledAt },
  ]
  return events.filter((event): event is { label: string; at: string } => !!event.at)
    .sort((a, b) => Date.parse(a.at) - Date.parse(b.at))
})

const copy = computed(() => ({
  PENDING_PAYMENT: order.value?.paymentMethod === 'COD'
    ? ['Cash on delivery', 'Pay the delivery person when you receive your order.']
    : order.value?.paymentMethod === 'PAY_AT_PICKUP'
      ? ['Pay at pickup', 'Wait for the store to confirm your order is ready. Pay at the counter when collecting it.']
      : ['Payment needed', 'Your items are held only until the payment deadline.'],
  CANCELLED: ['Order cancelled', 'The unpaid stock hold has ended. No refund was needed.'],
  PAID_WAITING_PREPARATION: ['Paid — waiting for preparation', order.value?.fulfillmentType === 'DELIVERY'
    ? 'The store has your paid items reserved and will prepare them for delivery.'
    : 'The store has your paid items reserved and will prepare them for pickup.'],
  READY_FOR_PICKUP: ['Ready for pickup', t('Collect it at {location} and bring your order reference.', { location: `${t(order.value?.locationName ?? '')} (${order.value?.locationCode})` })],
  READY_FOR_DISPATCH: ['Ready for dispatch', 'Your complete order is prepared and waiting to leave the store.'],
  OUT_FOR_DELIVERY: ['Out for delivery', 'Your complete order has left the store. Direct cancellation is no longer available.'],
  DELIVERED: ['Delivered', 'The delivery was recorded as received.'],
  PICKED_UP: ['Picked up', 'The store recorded physical handover. Cancellation is no longer available.'],
  CANCELLATION_PROCESSING: ['Cancellation accepted', 'The order will not be handed over. We are confirming your full VNPAY refund.'],
  CANCELLED_PAYMENT_REVERSED: ['Cancelled — payment refunded', 'VNPAY confirmed the full refund.'],
  CANCELLED_REVERSAL_FAILED: ['Cancelled — refund needs retry', 'The order remains cancelled, but the last VNPAY refund attempt failed. You can retry below.'],
  CANCELLED_REVERSAL_REVIEW: ['Cancelled — refund under review', 'The order remains cancelled while the store confirms the VNPAY refund result.'],
})[order.value?.pickupStatus ?? 'PENDING_PAYMENT']?.map(value => t(value)))

async function load() {
  loading.value = true; error.value = ''; order.value = undefined
  const requestedId = orderId.value
  const generation = ++loadGeneration
  const current = () => generation === loadGeneration && requestedId === orderId.value && !disposed
  try { const result = await api.order(requestedId); if (current()) order.value = result }
  catch (reason) { if (current()) error.value = errorCopy(reason) }
  finally { if (current()) loading.value = false }
}
async function pay() {
  if (!order.value || !canOpenVnPay(order.value) || busy.value) return
  busy.value = true; error.value = ''
  const requestedId = order.value.id
  try { const result = await recoverablePayment(requestedId); if (!disposed && requestedId === orderId.value) window.location.assign(paymentDestination(result)) }
  catch (reason) { error.value = errorCopy(reason) }
  finally { busy.value = false }
}
function askCancel(mode: 'UNPAID' | 'PAID' = 'PAID') { cancelMode.value = mode; cancelDialog.value?.showModal?.() }
function closeDialog() { cancelDialog.value?.close?.() }
async function cancel() {
  if (!order.value || busy.value) return
  busy.value = true; error.value = ''; closeDialog()
  const requestedId = order.value.id
  try {
    if (cancelMode.value === 'UNPAID') await api.cancelOrder(requestedId)
    else await submitRetryableCommand(terminalCommand, JSON.stringify(['CANCEL', requestedId]),
      key => api.cancelConfirmed(requestedId, key), result => result.financialVoid.status === 'PROCESSING')
    await load(); await nextTick(); statusRegion.value?.focus()
  }
  catch (reason) {
    const actionError = errorCopy(reason)
    await load()
    error.value = error.value ? t('{actionError} Current status could not be refreshed: {error}', { actionError, error: error.value }) : actionError
  }
  finally { busy.value = false }
}
async function retryVoid() {
  if (!order.value || busy.value) return
  busy.value = true; error.value = ''
  const requestedId = order.value.id
  try {
    await submitRetryableCommand(terminalCommand, JSON.stringify(['RETRY_VOID', requestedId]),
      key => api.retryVoid(requestedId, key), result => result.status === 'PROCESSING')
    await load(); await nextTick(); statusRegion.value?.focus()
  }
  catch (reason) { error.value = errorCopy(reason) }
  finally { busy.value = false }
}
function retrySavedRefund() {
  if (savedRefundAction.value === 'RETRY_VOID') return retryVoid()
  if (savedRefundAction.value === 'CANCEL') {
    cancelMode.value = 'PAID'
    return cancel()
  }
}
watch(orderId, () => { order.value = undefined; terminalCommand.value = undefined; load() })
onMounted(load)
onBeforeUnmount(() => { disposed = true; loadGeneration += 1 })
</script>

<template>
  <div class="order-status-page">
    <RouterLink class="back-link" to="/orders"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M19 12H5m6 6-6-6 6-6" /></svg>{{ t('My Orders') }}</RouterLink>
    <div v-if="loading" class="queue-loading" role="status"><span class="loader-mark"></span>{{ t('Loading authoritative order status…') }}</div>
    <section v-else-if="error && !order" class="inline-state" role="alert"><h1>{{ t('Order unavailable') }}</h1><p>{{ messageLabel(error) }}</p><button class="text-button" @click="load">{{ t('Try again') }}</button></section>
    <section v-else-if="order" ref="statusRegion" class="order-status-sheet" tabindex="-1" aria-labelledby="order-status-title">
      <h1 id="order-status-title">{{ copy?.[0] }}</h1>
      <section class="order-next-step" aria-labelledby="order-next-step-title"><h2 id="order-next-step-title">{{ t('Details and next action') }}</h2><p class="status-lede">{{ copy?.[1] }}</p><p v-if="order.status === 'PENDING_PAYMENT' && order.paymentMethod !== 'COD' && order.reservationExpiresAt" class="status-lede">{{ t('Your items are held until {time}.', { time: order.paymentMethod === 'PAY_AT_PICKUP' ? formatDateTime(order.reservationExpiresAt) : formatExpiry(order.reservationExpiresAt) }) }}</p></section>
      <section aria-labelledby="order-journey-title">
        <h2 id="order-journey-title">{{ t('Timeline') }}</h2>
        <ol class="order-journey"><li v-for="event in journey" :key="event.label"><strong>{{ t(event.label) }}</strong><time :datetime="event.at">{{ formatDateTime(event.at) }}</time></li></ol>
      </section>
      <dl>
        <div><dt>{{ t('Total units') }}</dt><dd>{{ commerceCount(order.itemCount, order.quantity) }}</dd></div>
        <div><dt>{{ t('Order reference') }}</dt><dd>{{ order.orderReference }}</dd></div>
        <div><dt>{{ t(order.fulfillmentType === 'DELIVERY' ? 'Dispatch location' : 'Pickup location') }}</dt><dd>{{ t(order.locationName) }} · {{ order.locationCode }}</dd></div>
        <div><dt>{{ t('Fulfillment type') }}</dt><dd>{{ t(order.fulfillmentType === 'DELIVERY' ? 'Delivery' : 'Pickup') }}</dd></div>
        <div v-if="order.receiverName"><dt>{{ t('Receiver') }}</dt><dd>{{ order.receiverName }} · {{ order.receiverPhone }}</dd></div>
        <div v-if="order.deliveryAddress"><dt>{{ t('Delivery address') }}</dt><dd>{{ order.deliveryAddress }}</dd></div>
        <div v-if="order.deliveryNote"><dt>{{ t('Delivery note') }}</dt><dd>{{ order.deliveryNote }}</dd></div>
        <div><dt>{{ t('Payment status') }}</dt><dd>{{ t(pendingCashLabel(order) || paymentLabel[order.status]) }}</dd></div>
        <div v-if="order.fulfillmentStatus"><dt>{{ t('Fulfillment progress') }}</dt><dd>{{ t(fulfillmentLabel[order.fulfillmentStatus]) }}</dd></div>
        <div v-if="order.financialVoidStatus"><dt>{{ t('Payment refund') }}</dt><dd>{{ t(refundLabel[order.financialVoidStatus]) }}</dd></div>
      </dl>
      <DemoPickupDetails v-if="order.fulfillmentType === 'PICKUP'" :location-id="order.locationId" />
      <CommerceItems :items="order.items" />
      <OrderPriceBreakdown :order="order" />
      <ReturnRequestsPanel v-if="!isCash(order) && ['DELIVERED', 'PICKED_UP'].includes(order.pickupStatus)" :key="order.id"
        :order-id="order.id" :location-name="order.locationName" :order-items="order.items" />
      <p v-if="error" class="form-error" role="alert">{{ messageLabel(error) }}</p>
      <div class="order-status-actions">
        <button v-if="canOpenVnPay(order)" class="primary-button" type="button" :disabled="busy" @click="pay">{{ t(busy ? 'Opening VNPAY…' : 'Pay with VNPAY') }}</button>
        <button v-if="!isCash(order) && order.cancellationEligible" class="cancel-confirmed-button" type="button" :disabled="busy" @click="askCancel('PAID')">{{ t(order.fulfillmentType === 'DELIVERY' ? 'Cancel before dispatch' : 'Cancel before pickup') }}</button>
        <button v-else-if="order.status === 'PENDING_PAYMENT' && !order.dispatchedAt && order.fulfillmentStatus !== 'OUT_FOR_DELIVERY' && order.pickupStatus !== 'OUT_FOR_DELIVERY'" class="cancel-confirmed-button" type="button" :disabled="busy" @click="askCancel('UNPAID')">{{ t('Cancel unpaid order') }}</button>
        <button v-if="order.financialVoidStatus === 'FAILED_RETRYABLE'" class="primary-button" type="button" :disabled="busy" @click="retryVoid">{{ t(busy ? 'Retrying refund…' : 'Retry VNPAY refund') }}</button>
        <button v-else-if="savedRefundAction" class="primary-button" type="button" :disabled="busy" @click="retrySavedRefund">{{ t('Resume refund confirmation') }}</button>
        <button class="text-button" type="button" :disabled="busy" @click="load">{{ t('Refresh status') }}</button>
        <RouterLink class="text-button" to="/">{{ t('Continue shopping') }}</RouterLink>
      </div>
    </section>
    <dialog v-if="order" ref="cancelDialog" class="terminal-dialog" aria-labelledby="cancel-dialog-title" aria-describedby="cancel-dialog-description" @cancel="closeDialog">
      <form method="dialog" @submit.prevent>
        <h2 id="cancel-dialog-title">{{ t(cancelMode === 'UNPAID' ? 'Cancel unpaid order {reference}?' : 'Cancel order {reference}?', { reference: order.orderReference }) }}</h2>
        <p id="cancel-dialog-description">{{ t(cancelMode === 'UNPAID' ? 'This cancels your unpaid order and releases the reserved stock immediately. No payment was charged.' : order.fulfillmentType === 'DELIVERY' ? 'This cancels every item before dispatch and requests a full VNPAY refund. Refund confirmation may take time or require review.' : 'This cancels every item before handover and requests a full VNPAY refund. Refund confirmation may take time or require review.') }}</p>
        <div><button class="text-button" type="button" @click="closeDialog">{{ t('Keep order') }}</button><button class="cancel-confirmed-button" type="button" @click="cancel">{{ t('Yes, cancel order') }}</button></div>
      </form>
    </dialog>
  </div>
</template>

<style scoped>
.order-next-step { border-top: 2px solid var(--accent-surface); padding: 1rem 0 0; margin: 1.5rem 0; }
.order-next-step h2 { margin: 0; font-size: 1rem; }
.order-next-step .status-lede { margin-bottom: 0; }
.order-journey { list-style: none; padding: 0 0 0 .5rem; margin: 1rem 0 2rem; }
.order-journey li { position: relative; display: grid; gap: .35rem; border-left: 1px solid var(--line); padding: 0 0 1.25rem 1.5rem; }
.order-journey li::before { content: ''; position: absolute; left: -.3rem; top: .25rem; width: .55rem; height: .55rem; border-radius: 50%; background: var(--ink); }
.order-journey li:last-child { padding-bottom: 0; }
.order-journey time { color: var(--muted-readable); font-size: .875rem; }
</style>
