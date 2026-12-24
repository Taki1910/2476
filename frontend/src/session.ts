import { reactive } from 'vue'
import type { RouteLocationNormalized, RouteLocationRaw } from 'vue-router'
import { api, ApiError, clearCsrfCache, type Account } from './api'
import { activateCart, cart } from './cart'

export const SESSION_CHANGE_CHANNEL = 'shoe-commerce:session-change'
export const GUEST_DELIVERY_AREA_KEY = 'shoe-commerce:guest-delivery-area'
export const signedInDeliveryKey = (accountId: string) => `shoe-commerce:delivery-draft:${accountId}`
export const SESSION_CHANGE_SOURCE = crypto.randomUUID()
export const session = reactive<{ loaded: boolean; unavailable: boolean; generation: number; account?: Account }>({ loaded: false, unavailable: false, generation: 0 })
let pendingLogins = 0

export function clearPrivateSession() {
  const previousAccountId = session.account?.accountId
  session.generation++
  clearCsrfCache()
  activateCart(null)
  session.account = undefined
  try {
    if (typeof sessionStorage !== 'undefined') {
      sessionStorage.removeItem(GUEST_DELIVERY_AREA_KEY)
      if (previousAccountId) sessionStorage.removeItem(signedInDeliveryKey(previousAccountId))
    }
  } catch { /* Ignore storage restrictions when clearing transient UI state. */ }
}

function notifySessionChange() {
  const channel = new BroadcastChannel(SESSION_CHANGE_CHANNEL)
  channel.postMessage({ source: SESSION_CHANGE_SOURCE })
  channel.close()
}

export async function loadSession() {
  const generation = ++session.generation
  session.unavailable = false
  if (pendingLogins) { session.loaded = false; return }
  try {
    const account = await api.me()
    if (generation === session.generation) {
      await activateCart(account.accountId)
      if (generation !== session.generation) return
      session.account = account
    }
  }
  catch (error) {
    if (generation !== session.generation) return
    session.account = undefined
    session.unavailable = !(error instanceof ApiError && error.status === 401)
    activateCart(null)
  }
  finally { if (generation === session.generation) session.loaded = !session.unavailable }
}

export async function signIn(login: string, password: string) {
  const generation = ++session.generation
  const consumeGuest = cart.owner === null
  pendingLogins++
  activateCart(null)
  session.account = undefined
  session.loaded = false
  try {
    const account = await api.login(login, password).finally(() => { pendingLogins-- })
    if (generation !== session.generation) throw new Error('Sign-in superseded')
    await activateCart(account.accountId, consumeGuest)
    if (generation !== session.generation) throw new Error('Sign-in superseded')
    session.account = account
    session.unavailable = false
    session.loaded = true
    notifySessionChange()
    return account
  } catch (error) {
    if (generation === session.generation) {
      const clientRejected = error instanceof ApiError && error.status >= 400 && error.status < 500
      session.account = undefined
      session.unavailable = !clientRejected
      session.loaded = clientRejected
    }
    throw error
  }
}

export async function signOut() {
  const accountId = session.account?.accountId
  try {
    await api.logout()
  } catch (logoutError) {
    // A lost response can occur after the server has already invalidated the session.
    try {
      await api.me()
    } catch (sessionError) {
      if (!(sessionError instanceof ApiError) || sessionError.status !== 401) throw logoutError
      if (session.account && session.account.accountId !== accountId) return undefined
      if (session.account) clearPrivateSession()
      notifySessionChange()
      return '/'
    }
    throw logoutError
  }
  if (session.account && session.account.accountId !== accountId) return undefined
  clearPrivateSession()
  notifySessionChange()
  return '/'
}

export function hasPermission(permission?: string) {
  return !permission || !!session.account?.permissions.includes(permission)
}

export function safeReturnTo(value: unknown, fallback = '/') {
  return typeof value === 'string' && value.startsWith('/') && !value.startsWith('//') ? value : fallback
}

export function homeFor(account: Account) {
  if (account.permissions.includes('CATALOG_BROWSE') || account.permissions.includes('ORDER_PLACE')) return '/'
  if (account.permissions.includes('FULFILL_ORDER')) return '/operations/fulfillments'
  if (account.permissions.includes('POS_SELL')) return '/operations/pos'
  if (account.permissions.includes('INVENTORY_TRANSFER')) return '/operations/inventory/transfers'
  if (account.permissions.some(permission => ['STAFF_MANAGE_SCOPED', 'IDENTITY_MANAGE'].includes(permission))) return '/operations/people'
  if (account.permissions.includes('STOREFRONT_MANAGE')) return '/operations/storefront'
  if (account.permissions.includes('REPORT_VIEW')) return '/operations/reports'
  if (account.permissions.includes('PAYMENT_RECONCILE') || account.permissions.includes('ORDER_CANCEL')) return '/operations/refunds'
  return '/'
}

export function loginDestination(value: unknown, account: Account) {
  return safeReturnTo(value, homeFor(account))
}

type SessionRoute = Pick<RouteLocationNormalized, 'name' | 'fullPath' | 'query' | 'meta'>

export function routeAccessDestination(
  to: SessionRoute,
  account: Account | undefined = session.account,
): RouteLocationRaw | undefined {
  if ((to.name === 'login' || to.name === 'register') && account) return loginDestination(to.query.returnTo, account)
  if (to.meta.requiresAuth && !account) return { path: '/login', query: { returnTo: to.fullPath } }
  const anyPermission = to.meta.permissions as string[] | undefined
  if (account && ((to.meta.permission && !account.permissions.includes(to.meta.permission as string))
    || anyPermission && !anyPermission.some(permission => account.permissions.includes(permission)))) return '/forbidden'
}

export async function refreshSessionRoute(to: SessionRoute) {
  clearPrivateSession()
  const check = loadSession()
  const generation = session.generation
  await check
  return session.unavailable || generation !== session.generation ? undefined : routeAccessDestination(to)
}
