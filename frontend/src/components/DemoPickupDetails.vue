<script setup lang="ts">
import { computed } from 'vue'
import { t } from '../i18n'

const props = defineProps<{ locationId?: string }>()

// These are the immutable public IDs assigned by DemoDataBootstrap.
const locations = new Map([
  ['14a4e131-1b19-3221-8962-0b024bb85bdd', {
    address: '12 Simulation Street, Zone A, Demo City',
    instructions: 'Use the main entrance and go to the pickup counter beside the cashier.',
  }],
  ['c11c1e2d-2498-3cc0-b4ef-88fe159ddf9e', {
    address: '24 Simulation Street, Zone B, Demo City',
    instructions: 'Use Gate B and show your order reference at the visitor desk.',
  }],
])
const details = computed(() => props.locationId ? locations.get(props.locationId) : undefined)
</script>

<template>
  <div v-if="details" class="demo-pickup-details" aria-live="polite">
    <p><strong>{{ t('Demo pickup address') }}</strong> {{ t(details.address) }}</p>
    <p>{{ t(details.instructions) }}</p>
  </div>
</template>

<style scoped>
.demo-pickup-details { margin-block: .75rem 0; padding-block: .75rem; border-top: 1px solid currentColor; }
.demo-pickup-details p { margin: 0; }
.demo-pickup-details p + p { margin-top: .35rem; }
.demo-pickup-details strong { display: block; }
</style>
