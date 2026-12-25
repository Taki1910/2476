<script lang="ts">
import type { Locale } from '../i18n'

const needs = ['running', 'daily', 'trail'] as const
const colors = ['white', 'black', 'cream', 'navy'] as const
const viNeeds: Record<typeof needs[number], string> = {
  running: 'chạy bộ',
  daily: 'hằng ngày',
  trail: 'địa hình',
}
const viColors: Record<typeof colors[number], string> = {
  white: 'trắng',
  black: 'đen',
  cream: 'kem',
  navy: 'xanh navy',
}

export function discoveryQuery(filters: { need: string; color: string; budget: string }, lang: Locale = 'en') {
  const need = needs.includes(filters.need as typeof needs[number]) ? filters.need as typeof needs[number] : ''
  const color = colors.includes(filters.color as typeof colors[number]) ? filters.color as typeof colors[number] : ''
  const budget = Number(filters.budget)
  const needToken = need ? (lang === 'vi-VN' ? viNeeds[need] : need) : ''
  const colorToken = color ? (lang === 'vi-VN' ? viColors[color] : color) : ''
  const budgetToken = Number.isSafeInteger(budget) && budget > 0 && budget <= 1_000_000_000
    ? `${lang === 'vi-VN' ? 'dưới' : 'under'} ${budget}`
    : ''
  return [needToken, colorToken, budgetToken].filter(Boolean).join(' ')
}
</script>

<script setup lang="ts">
import { ref, watch } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { locale, t } from '../i18n'

const route = useRoute()
const router = useRouter()
const need = ref('')
const color = ref('')
const budget = ref('')
const intents = [
  { label: 'Road running', query: 'running', viQuery: 'chạy bộ' },
  { label: 'Everyday wear', query: 'daily', viQuery: 'hằng ngày' },
  { label: 'Trail', query: 'trail', viQuery: 'địa hình' },
]

function matchesToken(value: string, token: string) {
  return new RegExp(`(?:^|\\s)${token}(?=$|\\s)`).test(value)
}

function syncFilters(query: unknown) {
  const value = typeof query === 'string' ? query.trim().toLowerCase() : ''
  need.value = needs.find(option => matchesToken(value, option) || matchesToken(value, viNeeds[option])) ?? ''
  color.value = colors.find(option => matchesToken(value, option) || matchesToken(value, viColors[option])) ?? ''
  budget.value = value.match(/(?:^|\s)(?:under|dưới)\s+([1-9]\d*)$/)?.[1] ?? ''
}

watch(() => route.query.q, syncFilters, { immediate: true })

function updateNeed(event: Event) { need.value = (event.target as HTMLSelectElement).value }
function updateColor(event: Event) { color.value = (event.target as HTMLSelectElement).value }
function updateBudget(event: Event) { budget.value = (event.target as HTMLInputElement).value }

async function applyFilters() {
  const query = discoveryQuery({ need: need.value, color: color.value, budget: budget.value }, locale.value)
  await router.push({ path: '/', query: { ...route.query, q: query || undefined }, hash: '#product-search' })
}

async function clearFilters() {
  need.value = ''; color.value = ''; budget.value = ''
  await router.push({ path: '/', query: { ...route.query, q: undefined }, hash: '#product-search' })
}
</script>

<template>
  <details class="storefront-discovery">
    <summary>{{ t('Filter by color & budget') }}</summary>
    <nav class="storefront-intents" :aria-label="t('Find your next pair')">
      <h2>{{ t('Find your next pair') }}</h2>
      <RouterLink v-for="intent in intents" :key="intent.query" :to="{ path: '/', query: { q: locale === 'vi-VN' ? intent.viQuery : intent.query }, hash: '#product-search' }">
        <span>{{ t(intent.label) }}</span><span aria-hidden="true">→</span>
      </RouterLink>
      <form class="storefront-intent-filters" @submit.prevent="applyFilters">
        <label>{{ t('Need') }}<select :value="need" @change="updateNeed"><option value="">{{ t('Any need') }}</option><option value="running">{{ t('Road running') }}</option><option value="daily">{{ t('Everyday wear') }}</option><option value="trail">{{ t('Trail') }}</option></select></label>
        <label>{{ t('Color') }}<select :value="color" @change="updateColor"><option value="">{{ t('Any color') }}</option><option value="white">{{ t('White') }}</option><option value="black">{{ t('Black') }}</option><option value="cream">{{ t('Cream') }}</option><option value="navy">{{ t('Navy') }}</option></select></label>
        <label>{{ t('Maximum budget (VND)') }}<input :value="budget" type="number" min="1" max="1000000000" step="1" inputmode="numeric" @input="updateBudget" /></label>
        <button type="submit">{{ t('Apply filters') }}</button>
        <button type="button" class="text-button" @click="clearFilters">{{ t('Clear filters') }}</button>
      </form>
    </nav>
  </details>
</template>
