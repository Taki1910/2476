<script setup lang="ts">
import '../operations-ui'
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import ReversalReviewPanel from '../components/ReversalReviewPanel.vue'
import { errorCopy, formatVnd } from '../format'
import { messageLabel, t } from '../i18n'
import { returnApi, type RefundWork } from '../return-api'
import { pendingRefunds, refundActions, submitReturnCommand } from '../return-command'
import { returnRefundLabels } from '../return-labels'
import { hasPermission, session } from '../session'

const route = useRoute()
const router = useRouter()
const uuid = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i
const orderId = computed(() => typeof route.query.order === 'string' && uuid.test(route.query.order) ? route.query.order.toLowerCase() : '')
const search = ref('')
const work = ref<RefundWork[]>([])
const outstanding = ref<ReturnType<typeof pendingRefunds>>([])
const chosen = ref<{ item: RefundWork; action: 'refund' | 'retry-refund' }>()
const dialog = ref<HTMLDialogElement>()
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const dialogError = ref('')
const notice = ref('')

async function load() {
  const requested = orderId.value
  const generation = session.generation
  if (!requested || !hasPermission('ORDER_CANCEL')) return
  loading.value = true
  error.value = ''
  try {
    const items = await returnApi.refunds(requested)
    if (requested === orderId.value && generation === session.generation) work.value = items
  } catch (cause) {
    if (requested === orderId.value && generation === session.generation) error.value = errorCopy(cause)
  } finally {
    if (requested === orderId.value && generation === session.generation) {
      outstanding.value = session.account ? pendingRefunds(session.account.accountId, requested) : []
      loading.value = false
    }
  }
}

function findOrder() {
  const id = search.value.trim().toLowerCase()
  if (!uuid.test(id)) { error.value = t('Enter the full order ID.'); return }
  if (id === orderId.value) void load()
  else void router.push({ name: 'refund-operations', query: { order: id } })
}

function closeDialog() {
  dialog.value?.close()
  chosen.value = undefined
  dialogError.value = ''
}

function ask(item: RefundWork, action: 'refund' | 'retry-refund') {
  chosen.value = { item, action }
  dialogError.value = ''
  dialog.value?.showModal()
}

async function execute() {
  if (busy.value || !chosen.value || !session.account) return
  const { item, action } = chosen.value
  const id = orderId.value
  const generation = session.generation
  busy.value = true
  dialogError.value = ''
  notice.value = ''
  try {
    await submitReturnCommand(session.account.accountId, id, action, item.returnId, undefined,
      key => returnApi.action(id, true, item.returnId, action, key), result => result.status === 'PROCESSING',
      () => generation === session.generation && id === orderId.value)
    dialog.value?.close()
    if (id === orderId.value && generation === session.generation) {
      notice.value = t('Return request updated.')
      await load()
    }
  } catch (cause) {
    if (id === orderId.value && generation === session.generation) dialogError.value = errorCopy(cause)
  } finally {
    busy.value = false
  }
}

watch(orderId, id => {
  if (dialog.value?.open) dialog.value.close()
  chosen.value = undefined
  search.value = id
  work.value = []
  loading.value = false
  error.value = ''
  dialogError.value = ''
  notice.value = ''
  void load()
}, { immediate: true })
</script>

<template>
  <div class="operations-page refund-workspace">
    <h1>{{ t('Refund operations') }}</h1>
    <p v-if="!hasPermission('ORDER_CANCEL') && !hasPermission('PAYMENT_RECONCILE')" class="inline-state" role="status">{{ t('You do not have permission to process refunds or reconcile payments.') }}</p>
    <template v-else>
      <form class="refund-search" @submit.prevent="findOrder">
        <label>{{ t('Order ID') }}<input v-model="search" required :disabled="busy" autocomplete="off"></label>
        <button class="secondary-button" :disabled="busy || loading">{{ t('Open order') }}</button>
      </form>
      <p v-if="notice" role="status">{{ messageLabel(notice) }}</p>
      <p v-if="error" class="form-error" role="alert">{{ messageLabel(error) }}</p>
      <p v-if="orderId && !hasPermission('ORDER_CANCEL')" class="inline-state" role="status">{{ t('Approved refund actions require ORDER_CANCEL permission.') }}</p>

      <section v-if="orderId && hasPermission('ORDER_CANCEL')" aria-labelledby="refund-work-title">
        <h2 id="refund-work-title">{{ t('Approved refunds') }}</h2>
        <p v-if="loading" role="status">{{ t('Loading return requests…') }}</p>
        <p v-else-if="!work.length && !error">{{ t('No approved refunds for this order.') }}</p>
        <ul class="commerce-items">
          <li v-for="item in work" :key="item.returnId" class="commerce-item">
            <div><strong>{{ formatVnd(item.approvedRefundAmount) }}</strong><p>{{ t(item.refundStatus ? returnRefundLabels[item.refundStatus] : 'Approved refund') }} · {{ item.returnId.slice(0, 8).toUpperCase() }}</p></div>
            <div v-if="item.status === 'INSPECTED'" class="refund-actions">
              <button v-for="action in refundActions(item.returnId, item.refundStatus, outstanding)" :key="action"
                type="button" class="secondary-button" :disabled="busy || loading" @click="ask(item, action)">
                {{ t(action === 'refund' ? 'Send VNPAY refund' : 'Retry VNPAY refund') }}
              </button>
            </div>
          </li>
        </ul>
        <button type="button" class="text-button" :disabled="busy || loading" @click="load">{{ t('Refresh status') }}</button>
      </section>

      <ReversalReviewPanel v-if="orderId && hasPermission('PAYMENT_RECONCILE')" :key="orderId" :order-id="orderId" @changed="load" />
    </template>

    <dialog ref="dialog" class="terminal-dialog" aria-labelledby="refund-execution-title" aria-describedby="refund-execution-description" @cancel="closeDialog">
      <form v-if="chosen" @submit.prevent="execute">
        <h2 id="refund-execution-title">{{ t(chosen.action === 'refund' ? 'Send VNPAY refund' : 'Retry VNPAY refund') }}</h2>
        <p id="refund-execution-description">{{ t('This submits an authoritative VNPAY refund request for this approved return.') }}</p>
        <p><strong>SC-{{ orderId.slice(0, 8).toUpperCase() }}</strong> · {{ t('Return') }} {{ chosen.item.returnId.slice(0, 8).toUpperCase() }} · <strong>{{ formatVnd(chosen.item.approvedRefundAmount) }}</strong></p>
        <p v-if="dialogError" class="form-error" role="alert">{{ messageLabel(dialogError) }}</p>
        <div class="refund-actions">
          <button type="button" class="text-button" :disabled="busy" @click="closeDialog">{{ t('Back to requests') }}</button>
          <button class="primary-button" :disabled="busy">{{ t('Confirm') }}</button>
        </div>
      </form>
    </dialog>
  </div>
</template>

<style scoped>
.refund-workspace { display: grid; gap: 1rem; }
.refund-search, .refund-actions { display: flex; flex-wrap: wrap; align-items: end; gap: .6rem; }
.refund-search label { display: grid; flex: 1 1 17rem; gap: .35rem; max-width: 32rem; }
.refund-search input { min-width: 0; min-height: 44px; font: inherit; padding: .55rem; border: 1px solid var(--ink); }
</style>
