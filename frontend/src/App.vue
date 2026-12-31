<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { RouterLink, RouterView, useRoute, useRouter } from 'vue-router'
import { SESSION_ENDED_EVENT } from './api'
import { locale, messageLabel, setLocale, t } from './i18n'
import { errorCopy } from './format'
import { clearPrivateSession, homeFor, refreshSessionRoute, session, SESSION_CHANGE_CHANNEL, SESSION_CHANGE_SOURCE, signOut } from './session'
import { cartCount, syncCartStorage } from './cart'
import { canViewNotifications, unreadCount, watchNotificationCount } from './notifications'
import { syncCheckoutStorage } from './checkout'
import { canManageStorefront } from './merchandising'
import { confirmBeforeSignOut } from './unsaved-guard'
import ProductComparison from './components/ProductComparison.vue'

const route = useRoute()
const router = useRouter()
watchNotificationCount(route)
const routeViewKey = computed(() => {
  const account = `${session.generation}:${session.account?.accountId ?? 'guest'}`
  return route.name === 'fulfillment-detail' || route.name === 'product-management'
    ? `${account}:${String(route.name)}:${String(route.params.id)}`
    : account
})
const SURFACE_STYLE_KEY = 'shoe-commerce:surface-style'
const surfaceMode = computed<'operations' | 'storefront'>(() => route.path.startsWith('/operations/') ? 'operations' : 'storefront')
const isBackOffice = computed(() =>
  route.path.startsWith('/operations/')
  && !route.path.startsWith('/operations/pos')
  && !route.path.startsWith('/operations/fulfillments'),
)
const surfaceStyle = computed(() => {
  if (surfaceMode.value !== 'storefront') return ''
  const queryStyle = typeof route.query.style === 'string' ? route.query.style.toLowerCase() : ''
  if (queryStyle === 'proof') {
    try { if (typeof sessionStorage !== 'undefined') sessionStorage.setItem(SURFACE_STYLE_KEY, 'proof') } catch { /* Storage optional. */ }
    return 'proof'
  }
  if (queryStyle === 'default' || queryStyle === 'soft') {
    try { if (typeof sessionStorage !== 'undefined') sessionStorage.removeItem(SURFACE_STYLE_KEY) } catch { /* Storage optional. */ }
    return ''
  }
  try {
    if (typeof sessionStorage !== 'undefined' && sessionStorage.getItem(SURFACE_STYLE_KEY) === 'proof') return 'proof'
  } catch { /* Storage optional. */ }
  return ''
})
let sessionChanges: BroadcastChannel | undefined
const logoutBusy = ref(false)
const logoutError = ref('')
const cartAcknowledged = ref(false)
const operationsMenu = ref<HTMLDetailsElement>()
const operationPermissions = new Set([
  'FULFILL_ORDER', 'POS_SELL', 'REPORT_VIEW', 'INVENTORY_TRANSFER', 'SHIPPING_RATE_MANAGE', 'ORDER_CANCEL', 'PAYMENT_RECONCILE',
  'PROMOTION_MANAGE', 'CATALOG_MANAGE', 'STOREFRONT_MANAGE', 'STAFF_MANAGE_SCOPED', 'IDENTITY_MANAGE',
])
const showOperations = computed(() => session.account?.permissions.some(permission => operationPermissions.has(permission)) ?? false)
let cartAcknowledgementTimer: ReturnType<typeof setTimeout> | undefined
watch(() => route.fullPath, () => { if (operationsMenu.value) operationsMenu.value.open = false })
watch(cartCount, (current, previous) => {
  if (current === previous) return
  cartAcknowledged.value = true
  clearTimeout(cartAcknowledgementTimer)
  cartAcknowledgementTimer = setTimeout(() => { cartAcknowledged.value = false }, 300)
})
async function reloadSession() {
  // An initial guard failure leaves no matched route to resume.
  if (!route.matched.length) { window.location.reload(); return }
  const destination = await refreshSessionRoute(route)
  if (destination) await router.replace(destination)
}
async function logout() {
  if (!(await confirmBeforeSignOut())) return
  logoutBusy.value = true; logoutError.value = ''
  try {
    const destination = await signOut()
    if (destination) await router.replace(destination)
  }
  catch (error) { logoutError.value = errorCopy(error) }
  finally { logoutBusy.value = false }
}
function handleDocumentClick(event: MouseEvent) {
  const menu = operationsMenu.value
  if (!menu?.open) return
  if (event.target instanceof Node && !menu.contains(event.target)) menu.open = false
}
function handleDocumentKeydown(event: KeyboardEvent) {
  const menu = operationsMenu.value
  if (event.key !== 'Escape' || !menu?.open) return
  menu.open = false
  menu.querySelector('summary')?.focus()
}
function endSession() {
  if (!session.account) return
  clearPrivateSession()
  router.replace({ path: '/login', query: { returnTo: route.fullPath, reason: 'expired' } })
}
onMounted(() => {
  window.addEventListener(SESSION_ENDED_EVENT, endSession)
  window.addEventListener('storage', syncCartStorage)
  window.addEventListener('storage', syncCheckoutStorage)
  if (typeof document !== 'undefined') {
    document.addEventListener('click', handleDocumentClick)
    document.addEventListener('keydown', handleDocumentKeydown)
  }
  sessionChanges = new BroadcastChannel(SESSION_CHANGE_CHANNEL)
  sessionChanges.onmessage = event => { if (event.data?.source !== SESSION_CHANGE_SOURCE) reloadSession() }
})
onBeforeUnmount(() => {
  window.removeEventListener(SESSION_ENDED_EVENT, endSession)
  window.removeEventListener('storage', syncCartStorage)
  window.removeEventListener('storage', syncCheckoutStorage)
  if (typeof document !== 'undefined') {
    document.removeEventListener('click', handleDocumentClick)
    document.removeEventListener('keydown', handleDocumentKeydown)
  }
  sessionChanges?.close()
  clearTimeout(cartAcknowledgementTimer)
})
</script>

<template>
  <a class="skip-link" href="#main">{{ t('Skip to main content') }}</a>
  <div class="app-shell" :data-surface="surfaceMode" :data-surface-style="surfaceStyle || undefined">
    <header class="site-header">
      <RouterLink class="logo" :to="session.account ? homeFor(session.account) : '/'" :aria-label="t('Shoe Commerce home')">
        <span aria-hidden="true">SC</span><strong>Shoe Commerce</strong>
      </RouterLink>
      <div class="account-controls">
        <nav class="store-nav" :aria-label="t('Store')">
          <RouterLink to="/">{{ t('Store') }}</RouterLink>
          <RouterLink to="/promotions" :class="{ 'router-link-active': route.path.startsWith('/promotions') }">{{ t('Offers') }}</RouterLink>
          <RouterLink to="/cart">{{ t('Cart') }}<span v-if="cartCount" class="cart-count" :class="{ acknowledged: cartAcknowledged }" :aria-label="t('Cart items')">{{ cartCount }}</span></RouterLink>
          <RouterLink v-if="session.account?.permissions.includes('ORDER_PLACE')" to="/orders">{{ t('My Orders') }}</RouterLink>
          <RouterLink v-if="session.account?.permissions.includes('ORDER_PLACE')" to="/account/vouchers">{{ t('My Vouchers') }}</RouterLink>
        </nav>
        <details v-if="showOperations" ref="operationsMenu" class="operations-menu" :class="{ 'is-current': route.path.startsWith('/operations/') }">
          <summary>{{ t('Operations') }}</summary>
          <nav :aria-label="t('Operations')">
            <RouterLink v-if="session.account?.permissions.some(p => p === 'FULFILL_ORDER' || p === 'POS_SELL')" to="/operations/fulfillments">{{ t('Fulfillment') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('POS_SELL')" to="/operations/pos">{{ t('POS') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('REPORT_VIEW')" to="/operations/reports">{{ t('Reports') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.some(permission => ['ORDER_CANCEL', 'PAYMENT_RECONCILE'].includes(permission))" to="/operations/refunds">{{ t('Refund operations') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('INVENTORY_TRANSFER')" to="/operations/inventory/transfers">{{ t('Inventory transfers') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('SHIPPING_RATE_MANAGE')" to="/operations/shipping">{{ t('Shipping rates') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('PROMOTION_MANAGE')" to="/operations/promotions">{{ t('Promotions') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('CATALOG_MANAGE')" to="/operations/products">{{ t('Products') }}</RouterLink>
            <RouterLink v-if="canManageStorefront(session.account)" to="/operations/storefront">{{ t('Storefront') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.includes('STOREFRONT_MANAGE')" to="/operations/product-presentations">{{ t('Product copy') }}</RouterLink>
            <RouterLink v-if="session.account?.permissions.some(permission => ['STAFF_MANAGE_SCOPED', 'IDENTITY_MANAGE'].includes(permission))" to="/operations/people">{{ t('People & Access') }}</RouterLink>
          </nav>
        </details>
        <RouterLink v-if="canViewNotifications" to="/notifications" class="notification-bell"
          :aria-label="unreadCount ? t('Notifications, {count} unread', { count: unreadCount }) : t('Notifications')">
          <svg width="23" height="23" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
            <path d="M5 10a7 7 0 0 1 14 0c0 4 2 5 2 7H3c0-2 2-3 2-7ZM10 20a2.5 2.5 0 0 0 4 0"/>
          </svg>
          <span v-if="unreadCount" class="cart-count" aria-hidden="true">{{ unreadCount > 99 ? '99+' : unreadCount }}</span>
        </RouterLink>
        <div class="locale-switch" :aria-label="t('Choose language')">
          <button type="button" :aria-pressed="locale === 'vi-VN'" @click="setLocale('vi-VN')">VI</button><span aria-hidden="true">/</span><button type="button" :aria-pressed="locale === 'en'" @click="setLocale('en')">EN</button>
        </div>
        <span v-if="session.account">{{ session.account.login }}</span>
        <button v-if="session.account" type="button" :disabled="logoutBusy" @click="logout">{{ t(logoutBusy ? 'Signing out…' : 'Sign out') }}</button>
        <div v-else class="guest-actions"><RouterLink to="/login">{{ t('Sign in') }}</RouterLink><RouterLink to="/register">{{ t('Register') }}</RouterLink></div>
      </div>
    </header>
    <main id="main">
      <p v-if="isBackOffice" class="backoffice-desktop-notice" role="note">{{ t('This management workspace is optimized for desktop or landscape tablet. Scroll tables horizontally on narrow screens.') }}</p>
      <p v-if="logoutError" class="form-error" role="alert">{{ messageLabel(logoutError) }}</p>
      <section v-if="session.unavailable" class="inline-state" role="alert">
        <h1>{{ t('Session service unavailable') }}</h1>
        <p>{{ t('We could not check your session. Retry when the server is ready.') }}</p>
        <button class="text-button" type="button" @click="reloadSession">{{ t('Retry') }}</button>
      </section>
      <RouterView v-else :key="routeViewKey" />
      <ProductComparison v-if="!route.path.startsWith('/operations/') && (route.path === '/' || route.path.startsWith('/products/'))" />
    </main>
    <footer v-if="!route.path.startsWith('/operations/')" class="site-footer">
      <div class="site-footer-brand">
        <strong>Shoe Commerce</strong>
        <p class="site-footer-support">{{ t('Support: {phone} · {email} ({hours})', { phone: '1900 636 820', email: 'support@shoecommerce.vn', hours: '08:30–21:00' }) }}</p>
      </div>
      <nav class="site-footer-nav" :aria-label="t('Footer navigation')">
        <RouterLink to="/">{{ t('Store') }}</RouterLink>
        <RouterLink to="/promotions">{{ t('Offers') }}</RouterLink>
        <RouterLink to="/cart">{{ t('Cart') }}</RouterLink>
        <RouterLink v-if="session.account?.permissions.includes('ORDER_PLACE')" to="/orders">{{ t('My Orders') }}</RouterLink>
        <RouterLink v-if="session.account?.permissions.includes('ORDER_PLACE')" to="/account/vouchers">{{ t('My Vouchers') }}</RouterLink>
      </nav>
    </footer>
  </div>
</template>
