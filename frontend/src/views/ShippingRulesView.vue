<script setup lang="ts">
import { provinceDistrictCode } from '../delivery-area'
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { api, type GeoReference, type ShippingLocation, type ShippingRule } from '../api'
import { formatVnd } from '../format'
import { statusLabel, t } from '../i18n'
const rules=ref<ShippingRule[]>([]),provinces=ref<GeoReference[]>([]),districts=ref<GeoReference[]>([]),locations=ref<ShippingLocation[]>([])
const error=ref(''),busy=ref(false),districtsLoading=ref(false),province=ref(''),district=ref(''),location=ref(''),family=ref(''),revision=ref(1)
const scope=ref<'LOCATION'|'GLOBAL'>('LOCATION')
const fee=ref(30000),priority=ref(0),zone=ref<ShippingRule['zoneCode']>('LOCAL_CORE')
const confirmDialog=ref<HTMLDialogElement>(),pendingAction=ref<{rule:ShippingRule;action:'retire'|'invalidate'}>()
let districtLoadVersion=0
async function load(){busy.value=true;error.value='';try{[rules.value,provinces.value,locations.value]=await Promise.all([operationsApi.shippingRules(),api.provinces(),operationsApi.shippingLocations()])}catch(e){error.value=e instanceof Error?e.message:String(e)}finally{busy.value=false}}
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
    if (version === districtLoadVersion) error.value = reason instanceof Error ? reason.message : String(reason)
  } finally {
    if (version === districtLoadVersion) districtsLoading.value = false
  }
}
async function create(){if(districtsLoading.value||!province.value||!district.value||(scope.value==='LOCATION'&&!location.value))return;busy.value=true;try{await operationsApi.createShippingRule({familyId:family.value||crypto.randomUUID(),revisionNumber:revision.value,originScope:scope.value,originLocationId:scope.value==='LOCATION'?location.value:undefined,provinceCode:province.value,districtCode:district.value,zoneCode:zone.value,feeAmount:fee.value,priority:priority.value,validFrom:new Date().toISOString()});family.value='';revision.value=1;scope.value='LOCATION';await load()}catch(e){error.value=e instanceof Error?e.message:String(e)}finally{busy.value=false}}
function nextRevision(r:ShippingRule){family.value=r.familyId;revision.value=r.revisionNumber+1;scope.value=r.originScope as 'LOCATION'|'GLOBAL';location.value=r.originLocationId??'';fee.value=r.feeAmount;priority.value=r.priority;zone.value=r.zoneCode;void selectProvince(r.provinceCode,r.districtCode);window.scrollTo({top:0,behavior:'smooth'})}
async function transition(r:ShippingRule,name:'publish'|'retire'|'invalidate'){busy.value=true;try{await operationsApi.transitionShippingRule(r.id,name);await load()}catch(e){error.value=e instanceof Error?e.message:String(e)}finally{busy.value=false}}
async function action(r:ShippingRule,name:'publish'|'retire'|'invalidate'){if(name==='retire'||name==='invalidate'){pendingAction.value={rule:r,action:name};await nextTick();confirmDialog.value?.showModal();return}void transition(r,name)}
function closeDialog(){pendingAction.value=undefined;confirmDialog.value?.close()}
async function confirmTransition(){const pending=pendingAction.value;closeDialog();if(pending)await transition(pending.rule,pending.action)}
onMounted(load)
onBeforeUnmount(()=>{++districtLoadVersion})
</script>
<template><div class="operations-page"><header class="page-heading"><h1>{{t('Shipping rate revisions')}}</h1><p>{{t('Published financial revisions are immutable. Create a new revision to change a fee.')}}</p></header><p v-if="error" class="form-error" role="alert">{{error}}</p>
<form class="report-controls" @submit.prevent="create"><label>{{t('Location')}}<select v-model="location" :required="scope==='LOCATION'" :disabled="scope==='GLOBAL'"><option value="" disabled>{{scope==='GLOBAL'?t('GLOBAL'):'—'}}</option><option v-for="l in locations" :key="l.id" :value="l.id">{{l.branchCode}} · {{l.code}} · {{l.name}}</option></select></label><label>{{t('Province / city')}}<select :value="province" required @change="changeProvince"><option value="" disabled>—</option><option v-for="p in provinces" :key="p.code" :value="p.code">{{p.label}}</option></select></label><label>{{t('Delivery area')}}<select v-model="district" required :disabled="!province||districtsLoading" :aria-busy="districtsLoading"><option value="" disabled>—</option><option v-for="d in districts" :key="d.code" :value="d.code">{{d.code === provinceDistrictCode(province) ? t('Two-level address') : d.label}}</option></select></label><label>{{t('Zone')}}<select v-model="zone"><option value="LOCAL_CORE">{{t('LOCAL_CORE')}}</option><option value="LOCAL_OUTER">{{t('LOCAL_OUTER')}}</option><option value="INTER_PROVINCE">{{t('INTER_PROVINCE')}}</option></select></label><label>{{t('Fee')}}<input v-model.number="fee" type="number" min="0" step="1" required /></label><label>{{t('Priority')}}<input v-model.number="priority" type="number" required /></label><button :disabled="busy||districtsLoading">{{t(family?'Create new revision':'Create draft')}}</button></form>
<div class="table-shell"><table><thead><tr><th>{{t('Rule family')}}</th><th>{{t('Revision')}}</th><th>{{t('Scope')}}</th><th>{{t('Destination')}}</th><th>{{t('Zone')}}</th><th>{{t('Fee')}}</th><th>{{t('Priority')}}</th><th>{{t('Effective period')}}</th><th>{{t('State')}}</th><th>{{t('Actions')}}</th></tr></thead><tbody><tr v-for="r in rules" :key="r.id"><td>{{r.familyId}}</td><td>{{r.revisionNumber}}</td><td>{{t(r.originScope)}}<br>{{r.originLocationId}}</td><td>{{r.provinceCode}} / {{r.districtCode === provinceDistrictCode(r.provinceCode) ? t('Two-level address') : r.districtCode||'*'}}</td><td>{{t(r.zoneCode)}}</td><td>{{formatVnd(r.feeAmount)}}</td><td>{{r.priority}}</td><td>{{new Date(r.validFrom).toLocaleString()}}<br>→ {{r.validTo?new Date(r.validTo).toLocaleString():'∞'}}</td><td>{{statusLabel(r.status)}}</td><td><button v-if="r.status==='DRAFT'" @click="action(r,'publish')">{{t('Publish')}}</button><button v-if="r.status==='PUBLISHED'" @click="nextRevision(r)">{{t('Create new revision')}}</button><button v-if="r.status==='PUBLISHED'" @click="action(r,'retire')">{{t('Retire')}}</button><button v-if="r.status==='PUBLISHED'" class="danger-button" @click="action(r,'invalidate')">{{t('Invalidate')}}</button></td></tr></tbody></table></div>
<dialog v-if="pendingAction" ref="confirmDialog" class="terminal-dialog" aria-labelledby="shipping-dialog-title" aria-describedby="shipping-dialog-description" @cancel="closeDialog"><form method="dialog" @submit.prevent><h2 id="shipping-dialog-title">{{t(pendingAction.action==='retire'?'Confirm retirement':'Confirm invalidation')}}</h2><p id="shipping-dialog-description">{{t(pendingAction.action==='retire'?'Retire this revision? It will stop applying to new quotes.':'Invalidate this revision immediately? Existing unconsumed quotes will be rejected.')}}</p><div><button class="text-button" type="button" @click="closeDialog">{{t('Cancel')}}</button><button :class="pendingAction.action==='invalidate'?'danger-button':'primary-button'" type="button" @click="confirmTransition">{{t(pendingAction.action==='retire'?'Retire':'Invalidate')}}</button></div></form></dialog></div></template>
