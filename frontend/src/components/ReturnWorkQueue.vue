<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { errorCopy, formatDateTime } from '../format'
import { messageLabel, t } from '../i18n'
import { returnApi, type ReturnWorkPage } from '../return-api'
import { returnKindLabels, returnRefundLabels, returnStatusLabels } from '../return-labels'

const queue = ref<ReturnWorkPage>()
const page = ref(0)
const loading = ref(true)
const error = ref('')

async function load(next = page.value) {
  loading.value = true
  error.value = ''
  try {
    queue.value = await returnApi.queue(next)
    page.value = next
  } catch (cause) {
    error.value = errorCopy(cause)
  } finally {
    loading.value = false
  }
}

onMounted(() => load())
</script>

<template>
  <section class="recovery-queue" aria-labelledby="returns-work-title" :aria-busy="loading">
    <h2 id="returns-work-title">{{ t('Returns needing attention') }}</h2>
    <p v-if="loading" role="status">{{ t('Loading return requests…') }}</p>
    <p v-else-if="error" class="form-error" role="alert">{{ messageLabel(error) }}</p>
    <p v-else-if="!queue?.items.length">{{ t('No open return requests in your locations.') }}</p>
    <ol v-if="queue?.items.length" class="pickup-list">
      <li v-for="entry in queue.items" :key="entry.returnId">
        <RouterLink :to="{ name: 'fulfillment-detail', params: { id: entry.orderId }, query: { request: entry.returnId } }" class="pickup-row">
          <div class="pickup-priority">{{ t(returnStatusLabels[entry.status]) }}</div>
          <div class="pickup-item"><strong>{{ t(returnKindLabels[entry.kind]) }}</strong>
            <span v-if="entry.refundStatus">{{ t(returnRefundLabels[entry.refundStatus]) }}</span>
            <time :datetime="entry.createdAt">{{ formatDateTime(entry.createdAt) }}</time></div>
          <div class="pickup-location"><strong>{{ t(entry.locationName) }}</strong></div>
          <code>SC-{{ entry.orderId.slice(0, 8).toUpperCase() }} · {{ entry.returnId.slice(0, 8).toUpperCase() }}</code>
          <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12h14m-6-6 6 6-6 6" /></svg>
        </RouterLink>
      </li>
    </ol>
    <div class="queue-filters">
      <button type="button" :disabled="loading" @click="load()">{{ t(error ? 'Try again' : 'Refresh') }}</button>
      <button v-if="page > 0" type="button" :disabled="loading" @click="load(page - 1)">{{ t('Previous') }}</button>
      <span v-if="page > 0 || queue?.hasMore">{{ t('Page {page}', { page: page + 1 }) }}</span>
      <button v-if="queue?.hasMore" type="button" :disabled="loading" @click="load(page + 1)">{{ t('Next') }}</button>
    </div>
  </section>
</template>
