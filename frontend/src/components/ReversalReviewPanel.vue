<script setup lang="ts">
import { computed, ref } from 'vue'
import { errorCopy, formatVnd } from '../format'
import { messageLabel, t } from '../i18n'
import { returnApi, type ReversalAttempt, type ReversalReview } from '../return-api'
import { submitReturnCommand } from '../return-command'
import { session } from '../session'

const props = defineProps<{ orderId: string }>()
const emit = defineEmits<{ changed: [] }>()
const review = ref<ReversalReview>()
const signed = ref('')
const selection = ref<Record<string, string>>({})
const busy = ref(false)
const error = ref('')
const dialogError = ref('')
const notice = ref('')
const recovery = ref<ReversalAttempt>()
const dialog = ref<HTMLDialogElement>()
const confirmation = ref<'resolve' | 'cancel'>()
const outcomes: Record<string, string> = {
  CREATED: 'Refund processing', SUCCEEDED: 'Payment refunded', DEFINITIVE_FAILED: 'Refund failed',
  UNKNOWN: 'Refund confirmation pending', REVIEW_REQUIRED: 'Refund under review',
}
const label = (value: string) => t(outcomes[value] ?? value)
const selected = computed(() => Object.fromEntries(Object.entries(selection.value)
  .filter(([, hash]) => hash).sort(([left], [right]) => left.localeCompare(right))))
const proofs = (attemptId: string) => (review.value?.evidence ?? []).filter(evidence => evidence.attemptId === attemptId)

async function run(action: () => Promise<void>, inDialog = false) {
  if (busy.value) return
  busy.value = true
  if (inDialog) dialogError.value = ''
  else error.value = ''
  notice.value = ''
  try { await action() }
  catch (cause) {
    if (inDialog) dialogError.value = errorCopy(cause)
    else error.value = errorCopy(cause)
  }
  finally { busy.value = false }
}

async function refresh() { review.value = await returnApi.review(props.orderId) }

function observe() {
  void run(async () => {
    const result = await returnApi.observe(props.orderId, signed.value)
    notice.value = t(result.disposition === 'UNCORRELATED' ? 'Evidence does not identify this payment.'
      : result.disposition === 'MATCHED' ? 'Evidence matches the recorded reversal outcome.' : 'Evidence recorded for review.')
    signed.value = ''
    await refresh()
  })
}

function resolve() {
  void run(async () => {
    if (!session.account) return
    const evidence = selected.value
    const generation = session.generation
    await submitReturnCommand(session.account.accountId, props.orderId, 'resolve', undefined, evidence,
      key => returnApi.resolve(props.orderId, key, evidence), undefined, () => generation === session.generation)
    selection.value = {}
    closeDialog()
    notice.value = t('Reconciliation saved.')
    emit('changed')
    await refresh()
  }, true)
}

function confirm(action: 'resolve' | 'cancel', attempt?: ReversalAttempt) {
  confirmation.value = action
  recovery.value = attempt
  dialogError.value = ''
  dialog.value?.showModal()
}

function closeDialog() {
  dialog.value?.close()
  confirmation.value = undefined
  recovery.value = undefined
  dialogError.value = ''
}

function cancelUndispatched() {
  if (!recovery.value) return
  const attempt = recovery.value
  void run(async () => {
    if (!session.account) return
    const generation = session.generation
    await submitReturnCommand(session.account.accountId, props.orderId, 'cancel-undispatched', undefined, attempt.attemptId,
      key => returnApi.cancelUndispatched(props.orderId, key, attempt), undefined, () => generation === session.generation)
    closeDialog()
    notice.value = t('Undispatched attempt cancelled.')
    emit('changed')
    await refresh()
  }, true)
}
</script>

<template>
  <section class="review-panel" aria-labelledby="reversal-review-title">
    <h2 id="reversal-review-title">{{ t('Refund reconciliation') }}</h2>
    <button type="button" class="secondary-button" :disabled="busy" @click="run(refresh)">{{ t(review ? 'Refresh reconciliation' : 'Load reconciliation') }}</button>
    <p v-if="busy" role="status">{{ t('Working…') }}</p>
    <p v-if="notice" role="status">{{ messageLabel(notice) }}</p>
    <p v-if="error" role="alert" class="form-error">{{ messageLabel(error) }}</p>
    <template v-if="review">
      <form @submit.prevent="observe">
        <label>{{ t('Signed VNPAY refund response') }}<textarea v-model="signed" rows="4" maxlength="8192" required /></label>
        <button class="secondary-button" :disabled="busy">{{ t('Verify evidence') }}</button>
      </form>
      <p v-if="review.openConflicts.some(conflict => !conflict.attemptId)">{{ t('Evidence without a verified attempt remains under review. A matching amount alone cannot identify the refund.') }}</p>
      <p v-if="!review.attempts.length">{{ t('No reversal attempts for this order.') }}</p>
      <form v-else @submit.prevent="confirm('resolve')">
        <ul>
          <li v-for="attempt in review.attempts" :key="attempt.attemptId">
            <strong>{{ t('Attempt {generation}', { generation: attempt.generation }) }} · {{ label(attempt.effectiveStatus) }} · {{ formatVnd(attempt.amount) }}</strong>
            <p v-if="attempt.effectiveStatus !== attempt.status">{{ t('Original outcome') }}: {{ label(attempt.status) }}</p>
            <label v-if="review.openConflicts.length && proofs(attempt.attemptId).length">{{ t('Verified evidence') }}
              <select v-model="selection[attempt.attemptId]">
                <option value="">{{ t('Select evidence') }}</option>
                <option v-for="evidence in proofs(attempt.attemptId)" :key="evidence.evidenceHash" :value="evidence.evidenceHash">
                  {{ label(evidence.outcome) }} · {{ evidence.providerReference || evidence.evidenceHash.slice(0, 12) }}
                </option>
              </select>
            </label>
            <button v-if="attempt.canCancelUndispatched" type="button" class="secondary-button" :disabled="busy" @click="confirm('cancel', attempt)">{{ t('Cancel undispatched attempt') }}</button>
          </li>
        </ul>
        <button v-if="review.openConflicts.length" class="primary-button" :disabled="busy || !Object.keys(selected).length">{{ t('Resolve with selected evidence') }}</button>
      </form>
    </template>
    <dialog ref="dialog" class="terminal-dialog" aria-labelledby="reversal-confirm-title" aria-describedby="reversal-confirm-description" @cancel="closeDialog">
      <form @submit.prevent="confirmation === 'resolve' ? resolve() : cancelUndispatched()">
        <h3 id="reversal-confirm-title">{{ t(confirmation === 'resolve' ? 'Confirm refund reconciliation' : 'Cancel undispatched attempt') }}</h3>
        <p v-if="confirmation === 'resolve'" id="reversal-confirm-description">{{ t('Apply the selected evidence to the affected refund attempts?') }}</p>
        <p v-else-if="recovery" id="reversal-confirm-description">{{ t('Release capacity for this undispatched attempt?') }} · {{ formatVnd(recovery.amount) }}</p>
        <p v-if="dialogError" class="form-error" role="alert">{{ messageLabel(dialogError) }}</p>
        <div class="review-actions">
          <button type="button" class="text-button" :disabled="busy" @click="closeDialog">{{ t('Return to reconciliation') }}</button>
          <button class="primary-button" :disabled="busy">{{ t('Confirm') }}</button>
        </div>
      </form>
    </dialog>
  </section>
</template>

<style scoped>
.review-panel { display: grid; justify-items: start; gap: 1rem; margin-block: 1.5rem; padding: clamp(1rem, 3vw, 1.5rem); border: 1px solid var(--ink); background: var(--white); min-width: 0; }
.review-panel :is(h2, p) { margin: 0; }
.review-panel :is(form, label, li, ul) { display: grid; gap: .65rem; width: 100%; }
.review-panel ul { margin: 0; padding: 0; }
.review-panel li { border-top: 1px solid var(--ink); padding-top: .75rem; }
.review-panel :is(select, textarea) { width: 100%; min-width: 0; min-height: 44px; border: 1px solid var(--ink); padding: .55rem; font: inherit; color: var(--ink); background: var(--white); }
.review-panel form button { justify-self: start; }
.review-actions { display: flex; flex-wrap: wrap; align-items: center; gap: .65rem; }
</style>
