// @ts-expect-error Vitest runs on Node; browser tsconfig intentionally omits @types/node.
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'
import loginSource from './views/LoginView.vue?raw'
import notificationsSource from './views/NotificationsView.vue?raw'
import ordersSource from './views/OrdersView.vue?raw'
import presentationsSource from './views/ProductPresentationsView.vue?raw'
import storefrontSource from './views/StorefrontManagementView.vue?raw'
import productsSource from './views/ProductsView.vue?raw'
import productDetailSource from './views/ProductManagementDetailView.vue?raw'
import peopleSource from './views/PeopleAccessView.vue?raw'
import transfersSource from './views/InventoryTransfersView.vue?raw'
import refundsSource from './views/RefundOperationsView.vue?raw'
import pickupQueueSource from './views/PickupQueueView.vue?raw'
import pickupDetailSource from './views/PickupDetailView.vue?raw'
import shippingSource from './views/ShippingRulesView.vue?raw'
import promotionsSource from './views/PromotionsView.vue?raw'
import posSource from './views/PosView.vue?raw'
import reportsSource from './views/ReportsView.vue?raw'
import appSource from './App.vue?raw'
import unsavedGuardSource from './unsaved-guard.ts?raw'
import offersSource from './views/OffersView.vue?raw'
import vouchersSource from './views/VouchersView.vue?raw'
import offerDetailSource from './views/OfferDetailView.vue?raw'
import registerSource from './views/RegisterView.vue?raw'
import returnRequestsSource from './components/ReturnRequestsPanel.vue?raw'
import reversalReviewSource from './components/ReversalReviewPanel.vue?raw'
import returnWorkQueueSource from './components/ReturnWorkQueue.vue?raw'
import productComparisonSource from './components/ProductComparison.vue?raw'
import catalogSource from './views/CatalogView.vue?raw'
import productSource from './views/ProductView.vue?raw'
import storefrontPreviewSource from './components/StorefrontSectionPreview.vue?raw'
const tokensCssSource = readFileSync(new URL('./styles/tokens.css', import.meta.url), 'utf8')
const catalogCssSource = readFileSync(new URL('./styles/catalog.css', import.meta.url), 'utf8')
const commerceCssSource = readFileSync(new URL('./styles/commerce.css', import.meta.url), 'utf8')
const responsiveCssSource = readFileSync(new URL('./styles/responsive.css', import.meta.url), 'utf8')
const operationsCssSource = readFileSync(new URL('./operations.css', import.meta.url), 'utf8')

describe('operations and customer UI/UX hardening', () => {
  it('guards unsaved drafts on in-app route leave without window.confirm', () => {
    for (const source of [presentationsSource, storefrontSource]) {
      expect(source).toContain('onBeforeRouteLeave')
      expect(source).toContain('<dialog')
      expect(source).not.toMatch(/window\.confirm|[^\w.]confirm\(/)
    }
    expect(presentationsSource).toContain("kind: 'switch-product'")
    expect(presentationsSource).toContain('Create draft to edit')
    expect(storefrontSource).toContain('restoreRemovedSection')
    expect(storefrontSource).toContain('restoreIgnoredCandidates')
    expect(storefrontSource).toContain('formatDateTime(management.published.publishedAt)')
  })

  it('never blocks opening an order when markRead fails and keeps OrdersView stable', () => {
    const openOrderBlock = notificationsSource.match(/async function openOrder[\s\S]*?router\.push/)?.[0] ?? ''
    expect(openOrderBlock).not.toMatch(/catch\s*\{[\s\S]*?return[\s\S]*?\}/)
    expect(notificationsSource).toContain('This account does not have customer order notifications.')
    expect(ordersSource).toContain('loading && !orders.length')
    expect(ordersSource).toContain("t('Page {page}'")
    expect(loginSource).toContain("Hide password")
    expect(loginSource).toContain("Show password")
  })

  it('separates ProductsView create errors and adds confirmations/focus feedback on management views', () => {
    expect(productsSource).toContain('createError')
    expect(productDetailSource).toContain('priceDialog')
    expect(productDetailSource).toContain('publishDialog')
    expect(productDetailSource).toContain('announceFeedback')
    expect(peopleSource).toContain('aria-selected')
    expect(peopleSource).toContain('detailHeading')
    expect(peopleSource).toContain('confirmDialog')
    expect(peopleSource).toContain('role="region" tabindex="0"')
    expect(transfersSource).toContain('stockQuery')
    expect(transfersSource).toContain('transfer-line-list')
    expect(transfersSource).toContain('confirmTransferAction')
  })

  it('hardens refunds, fulfillment, shipping rules, promotions, POS, and reports', () => {
    expect(refundsSource).toContain('dialogError')
    expect(refundsSource).toContain('aria-describedby="refund-execution-description"')
    expect(pickupQueueSource).toContain('filterCount(item.value)')
    expect(pickupQueueSource).toContain("t('Refresh')")
    expect(pickupDetailSource).toContain("error.value = t('Open a cashier shift at this location to collect cash.')")
    expect(shippingSource).toContain('locationLabel')
    expect(shippingSource).toContain('errorCopy(reason)')
    expect(shippingSource).toContain('formatDateTime(')
    expect(shippingSource).toContain("name==='publish'||name==='retire'||name==='invalidate'")
    expect(promotionsSource).toContain('errorCopy(')
    expect(promotionsSource).not.toContain('<main ')
    expect(promotionsSource).toContain('aria-current=')
    expect(posSource).toContain('cashInput.value?.focus()')
    expect(posSource).toContain('role="listbox"')
    expect(posSource).toContain('aria-activedescendant')
    expect(posSource).toContain("t('Add 50,000 VND')")
    expect(posSource).toContain("t('Clear selection')")
    expect(posSource).toContain('orderCode(receipt.orderId)')
    expect(reportsSource).toContain("t('SKUs with sales')")
    expect(reportsSource).toContain('inclusiveEndDate')
    expect(reportsSource).toContain('exportCsv')
    expect(reportsSource).toContain('orderCode(entry.orderId)')
  })

  it('closes final draft-guard, dialog, pagination, load-more, and a11y gaps', () => {
    expect(unsavedGuardSource).toContain('export function registerUnsavedGuard')
    expect(unsavedGuardSource).toContain('export async function confirmBeforeSignOut')
    expect(unsavedGuardSource).toContain('export function consumeSignOutBypass')
    expect(appSource).toMatch(/confirmBeforeSignOut\(\)\)\) return[\s\S]*?signOut\(\)/)
    expect(appSource).toContain("document.addEventListener('click', handleDocumentClick)")
    expect(appSource).toContain("document.addEventListener('keydown', handleDocumentKeydown)")
    expect(appSource).toContain("document.removeEventListener('click', handleDocumentClick)")
    expect(appSource).toContain("document.removeEventListener('keydown', handleDocumentKeydown)")

    for (const source of [storefrontSource, presentationsSource, transfersSource, promotionsSource]) {
      expect(source).toContain('registerUnsavedGuard')
      expect(source).toContain('consumeSignOutBypass')
      expect(source).toContain('onBeforeRouteLeave')
      expect(source).toContain('beforeunload')
    }
    expect(storefrontSource).toContain('lastRemovedSection.value = null')
    expect(transfersSource).toContain('hasEnteredQuantities')
    expect(transfersSource).toContain("'switch-source'")
    expect(promotionsSource).toContain('promotion-discard-title')
    expect(promotionsSource).toContain('editorDirty')

    expect(offersSource).toContain('error && !offers.length')
    expect(vouchersSource).toContain('error && !vouchers.length')
    expect(offerDetailSource).toContain('clearTimeout(copyTimer)')
    expect(offerDetailSource).toContain('aria-live="polite"')

    expect(registerSource).toContain('showPassword')
    expect(registerSource).toContain('showConfirmation')
    expect(registerSource).toContain('Show confirm password')
    expect(registerSource).toContain('register-error')

    expect(returnRequestsSource).toContain('dialogError')
    expect(returnRequestsSource).toContain('aria-describedby="return-action-description"')
    expect(returnRequestsSource).toContain('@cancel="closeDialog"')
    expect(returnRequestsSource).toContain('returnActionSummary')
    expect(returnRequestsSource).toContain("t('Page {page}'")
    expect(reversalReviewSource).toContain('dialogError')
    expect(reversalReviewSource).toContain('aria-describedby="reversal-confirm-description"')
    expect(reversalReviewSource).toContain('@cancel="closeDialog"')
    expect(returnWorkQueueSource).toContain(':aria-busy="loading"')
    expect(returnWorkQueueSource).toContain("t('Page {page}'")
    expect(refundsSource).toContain('@cancel="closeDialog"')

    expect(productComparisonSource).toContain('handleWindowKeydown')
    expect(productComparisonSource).toContain('onBeforeUnmount')
    expect(productComparisonSource).toContain('removeItem(id)')
  })

  it('enforces two-layer tokens, soft storefront default, h2 hierarchy, mobile login cleanup, and reports polish', () => {
    expect(tokensCssSource).toContain("[data-surface='operations']")
    expect(tokensCssSource).toContain("[data-surface='storefront'][data-surface-style='proof']")
    expect(tokensCssSource).toContain('--text-h2-ops:')
    expect(appSource).toContain(':data-surface="surfaceMode"')
    expect(appSource).toContain(':data-surface-style="surfaceStyle || undefined"')
    expect(appSource).toContain('backoffice-desktop-notice')
    expect(appSource).toContain("!route.path.startsWith('/operations/pos')")
    expect(appSource).toContain("!route.path.startsWith('/operations/fulfillments')")
    expect(commerceCssSource).toContain('.auth-page')
    expect(commerceCssSource).toContain('.login-visual')
    expect(commerceCssSource).not.toMatch(/\.login-form\s*\{[^}]*background:\s*var\(--accent\)/)
    expect(operationsCssSource).not.toMatch(/\.report-table-wrap\s*\{\s*overflow:\s*visible;/)
    expect(responsiveCssSource).toMatch(/\.report-table-wrap\s*\{\s*overflow-x:\s*auto;/)
    expect(responsiveCssSource).toMatch(/@media\s*\(max-width:\s*640px\)\s*\{[^}]*\.login-visual\s*\{\s*display:\s*none;/)
    expect(responsiveCssSource).toContain('.responsive-report-table th:first-child { position: sticky; left: 0;')
    expect(reportsSource).toContain('report-exception-banner')
    expect(reportsSource).toContain('report-breakdown-table')
    expect(reportsSource).toContain('exclusiveToDate')
    expect(reportsSource).toContain('report-export-button')
    expect(catalogSource).not.toContain('class="catalog-hero"')
    expect(catalogSource).not.toContain("{ label: 'Lifestyle', query: 'lifestyle'")
    expect(productSource.indexOf('class="product-actions-primary"')).toBeGreaterThan(-1)
    expect(productSource.indexOf('class="product-actions-primary"')).toBeLessThan(productSource.indexOf('class="purchase-assurance"'))
    expect(productSource.indexOf('class="product-actions-primary"')).toBeLessThan(productSource.indexOf('class="product-feel-strip"'))
    expect(posSource).toContain("t('Fixed: 1 pair / sale')")
    expect(operationsCssSource).toContain('grid-template-columns: minmax(12rem, 1fr) auto auto auto;')
    expect(operationsCssSource).not.toContain('.report-overview div:first-child, .report-overview div:last-child { grid-column: 1 / -1; }')
  })

  it('unifies customer categories, scopes PDP sticky bar trigger to actions, and keeps mobile occasion chips on one row', () => {
    expect(catalogSource).toContain('displayCategory(product.category)')
    expect(storefrontPreviewSource).toContain('displayCategory(product.category)')
    expect(productSource).toContain('displayCategory(product.value?.category)')

    expect(productSource).not.toContain('<section ref="selectionPanel" class="selection-panel"')
    expect(productSource).toContain('<section class="selection-panel"')
    expect(productSource).toContain('<div ref="selectionPanel" class="product-actions-primary">')

    expect(catalogCssSource).not.toContain('.occasion-chips-label { flex-basis: 100%; }')
    expect(responsiveCssSource).toMatch(/\.store-search\s*>\s*\.occasion-chips\s*\{[^}]*flex-wrap:\s*nowrap;[^}]*overflow-x:\s*auto;/)
  })
})
