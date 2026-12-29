<script setup lang="ts">
import { provinceDistrictCode } from '../delivery-area'
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { api, type GeoReference, type ShippingLocation, type ShippingRule } from '../api'
import { errorCopy, formatDateTime, formatVnd } from '../format'
import { statusLabel, t } from '../i18n'

const rules = ref<ShippingRule[]>([])
const provinces = ref<GeoReference[]>([])
const districts = ref<GeoReference[]>([])
const locations = ref<ShippingLocation[]>([])
const error = ref('')
const loading = ref(true)
const busy = ref(false)
const districtsLoading = ref(false)
const province = ref('')
const district = ref('')
const location = ref('')
const family = ref('')
const revision = ref(1)
const scope = ref<'LOCATION' | 'GLOBAL'>('LOCATION')
const fee = ref(30000)
const priority = ref(0)
const zone = ref<ShippingRule['zoneCode']>('LOCAL_CORE')
const confirmDialog = ref<HTMLDialogElement>()
const pendingAction = ref<{ rule: ShippingRule; action: 'publish' | 'retire' | 'invalidate' }>()
let districtLoadVersion = 0

function locationLabel(locationId?: string) {
  if (!locationId) return '—'
  const match = locations.value.find(item => item.id === locationId)
  return match ? `${match.branchCode} / ${match.code}` : locationId.slice(0, 8).toUpperCase()
}

function shortId(id: string) {
  return id.slice(0, 8).toUpperCase()
}

async function load() {
  loading.value = true
  busy.value = true
  error.value = ''
  try {
    [rules.value, provinces.value, locations.value] = await Promise.all([
      operationsApi.shippingRules(),
      api.provinces(),
      operationsApi.shippingLocations(),
    ])
  } catch (reason) {
    error.value = errorCopy(reason)
  } finally {
    busy.value = false
    loading.value = false
  }
}

function changeProvince(event: Event) {
  void selectProvince((event.target as HTMLSelectElement).value)
}

async function selectProvince(value: string, preferredDistrict = '') {
  const version = ++districtLoadVersion
  province.value = value
  district.value = ''
  districts.value = []
  districtsLoading.value = !!value
  error.value = ''
  if (!value) return
  try {
    const result = await api.districts(value)
    if (version !== districtLoadVersion) return
    districts.value = result
    if (result.some(item => item.code === preferredDistrict)) district.value = preferredDistrict
  } catch (reason) {
    if (version === districtLoadVersion) error.value = errorCopy(reason)
  } finally {
    if (version === districtLoadVersion) districtsLoading.value = false
  }
}

async function create() {
  if (districtsLoading.value || !province.value || !district.value || (scope.value === 'LOCATION' && !location.value)) return
  busy.value = true
  error.value = ''
  try {
    await operationsApi.createShippingRule({
      familyId: family.value || crypto.randomUUID(),
      revisionNumber: revision.value,
      originScope: scope.value,
      originLocationId: scope.value === 'LOCATION' ? location.value : undefined,
      provinceCode: province.value,
      districtCode: district.value,
      zoneCode: zone.value,
      feeAmount: fee.value,
      priority: priority.value,
      validFrom: new Date().toISOString(),
    })
    family.value = ''
    revision.value = 1
    scope.value = 'LOCATION'
    await load()
  } catch (reason) {
    error.value = errorCopy(reason)
  } finally {
    busy.value = false
  }
}

function nextRevision(rule: ShippingRule) {
  family.value = rule.familyId
  revision.value = rule.revisionNumber + 1
  scope.value = rule.originScope as 'LOCATION' | 'GLOBAL'
  location.value = rule.originLocationId ?? ''
  fee.value = rule.feeAmount
  priority.value = rule.priority
  zone.value = rule.zoneCode
  void selectProvince(rule.provinceCode, rule.districtCode)
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

async function transition(rule: ShippingRule, name: 'publish' | 'retire' | 'invalidate') {
  busy.value = true
  error.value = ''
  try {
    await operationsApi.transitionShippingRule(rule.id, name)
    await load()
  } catch (reason) {
    error.value = errorCopy(reason)
  } finally {
    busy.value = false
  }
}

async function action(rule: ShippingRule, name: 'publish' | 'retire' | 'invalidate') {
  if(name==='publish'||name==='retire'||name==='invalidate'){
    pendingAction.value={rule,action:name}
    await nextTick()
    confirmDialog.value?.showModal()
    return
  }
  void transition(rule,name)
}

function closeDialog() {
  pendingAction.value = undefined
  confirmDialog.value?.close()
}

async function confirmTransition() {
  const pending = pendingAction.value
  closeDialog()
  if (pending) await transition(pending.rule, pending.action)
}

onMounted(load)
onBeforeUnmount(() => { ++districtLoadVersion })
</script>

<template>
  <div class="operations-page">
    <header class="page-heading">
      <h1>{{ t('Shipping rate revisions') }}</h1>
      <p>{{ t('Published financial revisions are immutable. Create a new revision to change a fee.') }}</p>
    </header>
    <p v-if="error" class="form-error" role="alert">{{ error }}</p>

    <form class="report-controls" @submit.prevent="create">
      <label>{{ t('Location') }}
        <select v-model="location" :required="scope === 'LOCATION'" :disabled="scope === 'GLOBAL'">
          <option value="" disabled>{{ scope === 'GLOBAL' ? t('GLOBAL') : '—' }}</option>
          <option v-for="loc in locations" :key="loc.id" :value="loc.id">{{ loc.branchCode }} · {{ loc.code }} · {{ loc.name }}</option>
        </select>
      </label>
      <label>{{ t('Province / city') }}
        <select :value="province" required @change="changeProvince">
          <option value="" disabled>—</option>
          <option v-for="prov in provinces" :key="prov.code" :value="prov.code">{{ prov.label }}</option>
        </select>
      </label>
      <label>{{ t('Delivery area') }}
        <select v-model="district" required :disabled="!province || districtsLoading" :aria-busy="districtsLoading">
          <option value="" disabled>—</option>
          <option v-for="dist in districts" :key="dist.code" :value="dist.code">{{ dist.code === provinceDistrictCode(province) ? t('Two-level address') : dist.label }}</option>
        </select>
      </label>
      <label>{{ t('Zone') }}
        <select v-model="zone">
          <option value="LOCAL_CORE">{{ t('LOCAL_CORE') }}</option>
          <option value="LOCAL_OUTER">{{ t('LOCAL_OUTER') }}</option>
          <option value="INTER_PROVINCE">{{ t('INTER_PROVINCE') }}</option>
        </select>
      </label>
      <label>{{ t('Fee') }}<input v-model.number="fee" type="number" min="0" step="1" required /></label>
      <label>{{ t('Priority') }}<input v-model.number="priority" type="number" required /></label>
      <button :disabled="busy || districtsLoading">{{ t(family ? 'Create new revision' : 'Create draft') }}</button>
    </form>

    <div v-if="loading && !rules.length" class="queue-loading" role="status"><span class="loader-mark"></span>{{ t('Loading shipping rules…') }}</div>
    <p v-else-if="!rules.length && !error" class="inline-empty">{{ t('No shipping rules configured yet.') }}</p>
    <div v-else class="table-shell" role="region" tabindex="0" :aria-label="t('Shipping rate revisions')">
      <table>
        <thead>
          <tr>
            <th>{{ t('Rule family') }}</th>
            <th>{{ t('Revision') }}</th>
            <th>{{ t('Scope') }}</th>
            <th>{{ t('Destination') }}</th>
            <th>{{ t('Zone') }}</th>
            <th>{{ t('Fee') }}</th>
            <th>{{ t('Priority') }}</th>
            <th>{{ t('Effective period') }}</th>
            <th>{{ t('State') }}</th>
            <th>{{ t('Actions') }}</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="rule in rules" :key="rule.id">
            <td><code :title="rule.familyId">{{ shortId(rule.familyId) }}</code></td>
            <td>R{{ rule.revisionNumber }}</td>
            <td>{{ t(rule.originScope) }}<br><span v-if="rule.originLocationId" :title="rule.originLocationId">{{ locationLabel(rule.originLocationId) }}</span></td>
            <td>{{ rule.provinceCode }} / {{ rule.districtCode === provinceDistrictCode(rule.provinceCode) ? t('Two-level address') : rule.districtCode || '*' }}</td>
            <td>{{ t(rule.zoneCode) }}</td>
            <td>{{ formatVnd(rule.feeAmount) }}</td>
            <td>{{ rule.priority }}</td>
            <td>{{ formatDateTime(rule.validFrom) }}<br>→ {{ rule.validTo ? formatDateTime(rule.validTo) : '∞' }}</td>
            <td>{{ statusLabel(rule.status) }}</td>
            <td>
              <button v-if="rule.status === 'DRAFT'" :aria-label="`${t('Publish')} ${shortId(rule.familyId)} R${rule.revisionNumber}`" @click="action(rule, 'publish')">{{ t('Publish') }}</button>
              <button v-if="rule.status === 'PUBLISHED'" :aria-label="`${t('Create new revision')} ${shortId(rule.familyId)} R${rule.revisionNumber}`" @click="nextRevision(rule)">{{ t('Create new revision') }}</button>
              <button v-if="rule.status === 'PUBLISHED'" :aria-label="`${t('Retire')} ${shortId(rule.familyId)} R${rule.revisionNumber}`" @click="action(rule, 'retire')">{{ t('Retire') }}</button>
              <button v-if="rule.status === 'PUBLISHED'" class="danger-button" :aria-label="`${t('Invalidate')} ${shortId(rule.familyId)} R${rule.revisionNumber}`" @click="action(rule, 'invalidate')">{{ t('Invalidate') }}</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>

    <dialog v-if="pendingAction" ref="confirmDialog" class="terminal-dialog" aria-labelledby="shipping-dialog-title" aria-describedby="shipping-dialog-description" @cancel="closeDialog">
      <form method="dialog" @submit.prevent>
        <h2 id="shipping-dialog-title">{{ t(pendingAction.action==='publish'?'Confirm publication':pendingAction.action==='retire'?'Confirm retirement':'Confirm invalidation') }}</h2>
        <p id="shipping-dialog-description">{{ t(pendingAction.action==='publish'?'Publish this shipping rate revision? Published financial revisions are immutable.':pendingAction.action==='retire'?'Retire this revision? It will stop applying to new quotes.':'Invalidate this revision immediately? Existing unconsumed quotes will be rejected.') }}</p>
        <div>
          <button class="text-button" type="button" @click="closeDialog">{{ t('Cancel') }}</button>
          <button :class="pendingAction.action==='invalidate'?'danger-button':'primary-button'" type="button" @click="confirmTransition">{{ t(pendingAction.action==='publish'?'Publish':pendingAction.action==='retire'?'Retire':'Invalidate') }}</button>
        </div>
      </form>
    </dialog>
  </div>
</template>
