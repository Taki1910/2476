<script setup lang="ts">
import type { Order } from '../api'
import { formatVnd } from '../format'
import { t } from '../i18n'

defineProps<{ order: Pick<Order, 'merchandiseAmount' | 'merchandiseDiscountAmount' | 'deliveryFeeAmount' | 'shippingDiscountAmount' | 'totalAmount' | 'fulfillmentType' | 'adjustments'> }>()
</script>

<template>
  <section class="order-price-breakdown" :aria-label="t('Order price breakdown')">
    <h2>{{ t('Order price breakdown') }}</h2>
    <dl>
      <div v-if="order.merchandiseAmount != null"><dt>{{ t('Merchandise subtotal') }}</dt><dd>{{ formatVnd(order.merchandiseAmount) }}</dd></div>
      <div v-if="order.merchandiseDiscountAmount > 0"><dt>{{ t('Merchandise discount') }}</dt><dd>−{{ formatVnd(order.merchandiseDiscountAmount) }}</dd></div>
      <div v-if="order.deliveryFeeAmount != null && (order.fulfillmentType === 'DELIVERY' || order.deliveryFeeAmount > 0)"><dt>{{ t('Delivery fee') }}</dt><dd>{{ formatVnd(order.deliveryFeeAmount) }}</dd></div>
      <div v-if="order.shippingDiscountAmount > 0"><dt>{{ t('Shipping discount') }}</dt><dd>−{{ formatVnd(order.shippingDiscountAmount) }}</dd></div>
      <div class="order-price-total"><dt>{{ t('Order total') }}</dt><dd>{{ formatVnd(order.totalAmount) }}</dd></div>
    </dl>
    <ul v-if="order.adjustments?.length" :aria-label="t('Offers on this order')">
      <li v-for="(item, index) in order.adjustments" :key="index">
        <span>{{ t(item.acquisitionMode && item.acquisitionMode !== 'AUTOMATIC' ? 'Voucher' : item.layer === 'SHIPPING' ? 'Free shipping' : 'Automatic offer') }} · {{ item.name }}<small v-if="item.maskedCode">{{ t('Code') }} {{ item.maskedCode }}</small></span>
        <strong>−{{ formatVnd(item.amount) }}</strong>
      </li>
    </ul>
  </section>
</template>

<style scoped>
.order-price-breakdown { margin-block: 1.5rem; }
.order-price-breakdown h2 { margin: 0 0 .75rem; font-size: 1.125rem; }
.order-price-breakdown > dl { display: block; margin: 0; border: 0; border-top: 1px solid var(--ink); }
.order-price-breakdown > dl > div { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: baseline; min-height: 0; padding: .65rem 0; gap: .5rem; border: 0; border-bottom: 1px solid var(--line); }
.order-price-breakdown dd { margin: 0; font-variant-numeric: tabular-nums; white-space: nowrap; }
.order-price-total { font-weight: 800; }
.order-price-breakdown ul { margin-block: .6rem 0; padding: 0; list-style: none; }
.order-price-breakdown li { display: flex; justify-content: space-between; gap: .75rem; padding-block: .25rem; }
.order-price-breakdown li strong { white-space: nowrap; }
.order-price-breakdown small { display: block; }
</style>
