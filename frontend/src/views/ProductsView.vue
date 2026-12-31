<script setup lang="ts">
import '../operations-ui'
import { operationsApi } from '../operations-api'
import { computed, onMounted, reactive, ref } from 'vue'
import { RouterLink, useRouter } from 'vue-router'
import { type ManagerProductListItem } from '../api'
import { aiSearchApi, type ProductTagSuggestion, type ReindexSummary } from '../ai-search-api'
import { errorCopy, formatVnd } from '../format'
import { statusLabel, t } from '../i18n'

const products = ref<ManagerProductListItem[]>([])
const router = useRouter()
const query = ref('')
const loading = ref(true)
const creating = ref(false)
const showCreate = ref(false)
const error = ref('')
const createError = ref('')
const draft = reactive({ name: '', category: '', collection: '', heroImage: '', primaryImage: '' })
const tagFile = ref<File | null>(null)
const tagging = ref(false)
const tagError = ref('')
const tagSuggestion = ref<ProductTagSuggestion | null>(null)
const reindexing = ref(false)
const reindexError = ref('')
const reindexSummary = ref<ReindexSummary | null>(null)
const primaryImageWarning = computed(() => {
  const path = draft.primaryImage.trim()
  if (!path) return 'Lưu ý AI: nếu chưa có primary_image (.jpg/.jpeg/.png cục bộ), sản phẩm chỉ được tìm theo mô tả chữ.'
  const lower = path.toLowerCase()
  if (lower.startsWith('http://') || lower.startsWith('https://') || path.includes('..')) {
    return 'Lưu ý AI: chỉ đường dẫn file ảnh cục bộ (ví dụ /products/ten-giay.jpg) mới được index cho tìm kiếm bằng ảnh.'
  }
  if (!lower.endsWith('.jpg') && !lower.endsWith('.jpeg') && !lower.endsWith('.png')) {
    return 'Lưu ý AI: định dạng chưa hỗ trợ cho tìm kiếm bằng ảnh (hiện chỉ index .jpg, .jpeg, .png cục bộ).'
  }
  return ''
})

function onTagFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0] ?? null
  tagError.value = ''
  tagSuggestion.value = null
  if (!file) { tagFile.value = null; return }
  if (file.type !== 'image/jpeg' && file.type !== 'image/png') {
    tagError.value = 'Chỉ chấp nhận ảnh định dạng JPEG hoặc PNG.'
    tagFile.value = null
    return
  }
  if (file.size > 5 * 1024 * 1024) {
    tagError.value = 'Dung lượng ảnh tối đa là 5 MB.'
    tagFile.value = null
    return
  }
  tagFile.value = file
}

// Chỉ điền gợi ý vào form để admin tự kiểm tra và sửa; tuyệt đối không tự gọi API tạo sản phẩm.
async function suggestTagsFromImage() {
  if (!tagFile.value) { tagError.value = 'Vui lòng chọn ảnh giày trước.'; return }
  tagging.value = true
  tagError.value = ''
  try {
    const suggestion = await aiSearchApi.suggestProductTags(tagFile.value)
    tagSuggestion.value = suggestion
    if (!draft.name.trim() && suggestion.suggestedName) draft.name = suggestion.suggestedName
    if (!draft.category.trim() && suggestion.suggestedCategory) draft.category = suggestion.suggestedCategory
    if (!draft.collection.trim() && suggestion.suggestedStyle) draft.collection = suggestion.suggestedStyle
  } catch (reason) {
    tagError.value = reason instanceof Error ? reason.message : 'Không thể gọi AI gợi ý thẻ.'
  } finally {
    tagging.value = false
  }
}

async function reindexEmbeddings() {
  reindexing.value = true
  reindexError.value = ''
  reindexSummary.value = null
  try {
    reindexSummary.value = await aiSearchApi.reindexEmbeddings()
  } catch (reason) {
    reindexError.value = reason instanceof Error ? reason.message : 'Không thể cập nhật vector AI.'
  } finally {
    reindexing.value = false
  }
}

async function load() {
  loading.value = true
  error.value = ''
  try { products.value = await operationsApi.managerCatalog(query.value.trim()) }
  catch (reason) { error.value = errorCopy(reason) }
  finally { loading.value = false }
}

function price(product: ManagerProductListItem) {
  if (product.minCurrentPrice == null || product.maxCurrentPrice == null) return t('Incomplete')
  return product.minCurrentPrice === product.maxCurrentPrice
    ? formatVnd(product.minCurrentPrice)
    : `${formatVnd(product.minCurrentPrice)} – ${formatVnd(product.maxCurrentPrice)}`
}

async function createProduct() {
  if (!draft.name.trim()) { createError.value = t('Enter a product name.'); return }
  creating.value = true; createError.value = ''
  try {
    const created = await operationsApi.createManagerProduct({
      name: draft.name.trim(), category: draft.category.trim() || null,
      collection: draft.collection.trim() || null, heroImage: draft.heroImage.trim() || null,
      primaryImage: draft.primaryImage.trim() || null,
    })
    await router.push(`/operations/products/${created.id}`)
  } catch (reason) { createError.value = errorCopy(reason) }
  finally { creating.value = false }
}

onMounted(load)
</script>

<template>
  <section class="operations-page product-management catalog-index">
    <header class="catalog-management-heading">
      <div><h1>{{ t('Products') }}</h1><p>{{ t('Draft and published catalog facts, pricing completeness, and authorized inventory evidence.') }}</p></div>
      <div class="catalog-heading-actions"><strong>{{ products.length }} {{ t('products') }}</strong><button class="text-button" type="button" :disabled="reindexing" @click="reindexEmbeddings">{{ reindexing ? 'Đang cập nhật vector…' : 'Cập nhật vector AI' }}</button><button class="primary-button" type="button" :disabled="creating" @click="showCreate = !showCreate">{{ t(showCreate ? 'Close' : 'Create product') }}</button></div>
    </header>
    <p v-if="reindexError" class="form-error" role="alert">{{ reindexError }}</p>
    <div v-if="reindexSummary" class="inline-state" role="status">
      <p>Đã cập nhật vector AI — Text: {{ reindexSummary.indexedText }}, Ảnh: {{ reindexSummary.indexedImage }}, Bỏ qua: {{ reindexSummary.skipped }}, Lỗi: {{ reindexSummary.failed }}.</p>
      <ul v-if="reindexSummary.imageWarnings?.length" class="warning-copy">
        <li v-for="warning in reindexSummary.imageWarnings" :key="warning">{{ warning }}</li>
      </ul>
    </div>

    <form v-if="showCreate" class="catalog-identity-form catalog-create-form" @submit.prevent="createProduct">
      <div class="catalog-section-heading"><div><h2>{{ t('Create product') }}</h2><p>{{ t('Start with identity facts, then continue variants, pricing, inventory, content, and publication on the product workspace.') }}</p></div></div>
      <div class="ai-autotag-box">
        <label>
          <span>Gợi ý bằng AI từ ảnh giày (JPEG/PNG, tối đa 5 MB)</span>
          <input type="file" accept="image/jpeg,image/png" :disabled="tagging || creating" @change="onTagFileChange">
        </label>
        <button class="text-button" type="button" :disabled="tagging || creating || !tagFile" @click="suggestTagsFromImage">
          {{ tagging ? 'Đang phân tích ảnh…' : 'Gợi ý thẻ bằng AI' }}
        </button>
        <p v-if="tagError" class="form-error" role="alert">{{ tagError }}</p>
        <div v-if="tagSuggestion" class="inline-state" role="status">
          <p><strong>Gợi ý (hãy kiểm tra và chỉnh sửa trước khi lưu):</strong></p>
          <p>Tên: {{ tagSuggestion.suggestedName }} · Danh mục: {{ tagSuggestion.suggestedCategory }} · Kiểu dáng: {{ tagSuggestion.suggestedStyle }}</p>
          <p>Màu: {{ tagSuggestion.suggestedColors.join(', ') }} · Mô tả: {{ tagSuggestion.suggestedDescription }}</p>
        </div>
      </div>
      <div class="catalog-form-grid">
        <label><span>{{ t('Product name') }}</span><input v-model.trim="draft.name" required maxlength="160" :disabled="creating"></label>
        <label><span>{{ t('Category') }}</span><input v-model.trim="draft.category" maxlength="32" :disabled="creating"></label>
        <label><span>{{ t('Collection') }}</span><input v-model.trim="draft.collection" maxlength="64" :disabled="creating"></label>
        <label><span>{{ t('Hero image reference') }}</span><input v-model.trim="draft.heroImage" maxlength="255" :disabled="creating"></label>
        <label><span>{{ t('Primary image reference') }}</span><input v-model.trim="draft.primaryImage" maxlength="255" :disabled="creating"></label>
      </div>
      <p v-if="primaryImageWarning" class="warning-copy" role="note">{{ primaryImageWarning }}</p>
      <p v-if="createError" class="form-error" role="alert">{{ createError }}</p>
      <button class="primary-button" type="submit" :disabled="creating">{{ t(creating ? 'Creating…' : 'Create and continue') }}</button>
    </form>

    <form class="catalog-management-search" role="search" @submit.prevent="load">
      <label for="catalog-search">{{ t('Search name, SKU, color, or category') }}</label>
      <div><input id="catalog-search" v-model.trim="query" type="search" maxlength="80" autocomplete="off"><button class="primary-button" type="submit" :disabled="loading">{{ t('Search') }}</button></div>
    </form>

    <p v-if="loading" class="inline-state" role="status">{{ t('Loading…') }}</p>
    <div v-else-if="error" class="inline-state" role="alert"><p>{{ error }}</p><button class="text-button" type="button" @click="load">{{ t('Try again') }}</button></div>
    <div v-else-if="!products.length" class="inline-state"><h2>{{ t('No products found') }}</h2><p>{{ t('Try another name, SKU, color, or category.') }}</p></div>
    <div v-else class="catalog-table-wrap" role="region" tabindex="0" :aria-label="t('Managed products')">
      <table class="catalog-management-table">
        <thead><tr><th>{{ t('Product') }}</th><th>{{ t('Publication') }}</th><th>{{ t('Variants') }}</th><th>{{ t('Current price') }}</th><th>{{ t('Availability') }}</th><th><span class="sr-only">{{ t('Open') }}</span></th></tr></thead>
        <tbody>
          <tr v-for="product in products" :key="product.id">
            <th scope="row"><RouterLink :to="`/operations/products/${product.id}`">{{ product.name }}</RouterLink><small>{{ product.category ?? t('Uncategorized') }}<template v-if="product.collection"> · {{ product.collection }}</template></small><span v-if="product.hasDuplicateOptions" class="warning-copy">{{ t('Duplicate color and size data') }}</span></th>
            <td><span class="state-label" :data-state="product.publication">{{ t(statusLabel(product.publication)) }}</span><small>{{ product.publishedVariantCount }} {{ t('published') }} · {{ product.draftVariantCount }} {{ t('draft') }} · {{ product.retiredVariantCount }} {{ t('retired') }}</small></td>
            <td class="number">{{ product.variantCount }}</td>
            <td class="number"><strong>{{ price(product) }}</strong><small v-if="!product.pricingComplete">{{ t('Price missing') }}</small></td>
            <td><template v-if="product.inventory"><strong v-if="product.inventory.state === 'AVAILABLE'">{{ product.inventory.available }} {{ t('available') }}</strong><strong v-else-if="product.inventory.state === 'SOLD_OUT'">{{ t('Sold out') }}</strong><strong v-else>{{ t('No inventory evidence') }}</strong><small v-if="product.inventory.state !== 'NO_INVENTORY_EVIDENCE'">{{ product.inventory.onHand }} {{ t('on hand') }} · {{ product.inventory.reserved }} {{ t('reserved') }}</small></template><span v-else>{{ t('Not authorized') }}</span></td>
            <td><RouterLink class="text-button" :to="`/operations/products/${product.id}`">{{ t('Open') }}</RouterLink></td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
