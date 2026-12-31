<script setup lang="ts">
import { onUnmounted, ref } from 'vue'
import { RouterLink } from 'vue-router'
import { aiSearchApi, type AiSearchProduct } from '../ai-search-api'
import { handleProductImageError, PRODUCT_IMAGE_PLACEHOLDER, productListingImage } from '../product-media'

const ALLOWED_TYPES = new Set(['image/jpeg', 'image/png'])
const MAX_BYTES = 5 * 1024 * 1024 // 5 MB
const MAX_QUERY_LENGTH = 300

type SearchMode = 'image' | 'semantic'

const open = ref(false)
const mode = ref<SearchMode>('image')
const selectedFile = ref<File | null>(null)
const previewUrl = ref<string | null>(null)
const semanticQuery = ref('')
const loading = ref(false)
const error = ref('')
const hasSearched = ref(false)
const results = ref<AiSearchProduct[]>([])

function revokePreview() {
  if (previewUrl.value) {
    URL.revokeObjectURL(previewUrl.value)
    previewUrl.value = null
  }
}

function switchMode(next: SearchMode) {
  mode.value = next
  error.value = ''
  hasSearched.value = false
  results.value = []
}

function onFileChange(event: Event) {
  const input = event.target as HTMLInputElement
  const file = input.files?.[0] ?? null
  error.value = ''
  hasSearched.value = false
  results.value = []
  revokePreview()
  selectedFile.value = null

  if (!file) return
  if (!ALLOWED_TYPES.has(file.type)) {
    error.value = 'Chỉ chấp nhận ảnh định dạng JPEG hoặc PNG.'
    return
  }
  if (file.size > MAX_BYTES) {
    error.value = 'Dung lượng ảnh tối đa là 5 MB.'
    return
  }
  selectedFile.value = file
  previewUrl.value = URL.createObjectURL(file)
}

function clearImage() {
  revokePreview()
  selectedFile.value = null
  error.value = ''
  hasSearched.value = false
  results.value = []
}

async function runImageSearch() {
  if (!selectedFile.value) {
    error.value = 'Vui lòng chọn ảnh đôi giày (JPEG hoặc PNG).'
    return
  }
  loading.value = true
  error.value = ''
  hasSearched.value = false
  try {
    results.value = await aiSearchApi.searchByImage(selectedFile.value, 8)
    hasSearched.value = true
  } catch (reason) {
    results.value = []
    error.value = reason instanceof Error ? reason.message : 'Không thể tìm kiếm bằng ảnh lúc này.'
  } finally {
    loading.value = false
  }
}

async function runSemanticSearch() {
  const trimmed = semanticQuery.value.trim()
  if (!trimmed) {
    error.value = 'Vui lòng nhập mô tả đôi giày cần tìm.'
    return
  }
  if (trimmed.length > MAX_QUERY_LENGTH) {
    error.value = `Câu tìm kiếm tối đa ${MAX_QUERY_LENGTH} ký tự.`
    return
  }
  loading.value = true
  error.value = ''
  hasSearched.value = false
  try {
    results.value = await aiSearchApi.searchBySemantic(trimmed, 8)
    hasSearched.value = true
  } catch (reason) {
    results.value = []
    error.value = reason instanceof Error ? reason.message : 'Không thể tìm kiếm theo mô tả lúc này.'
  } finally {
    loading.value = false
  }
}

onUnmounted(revokePreview)
</script>

<template>
  <section class="ai-search-panel" aria-label="Tìm kiếm giày bằng AI">
    <div class="ai-search-header">
      <button
        type="button"
        class="text-button ai-search-toggle"
        :aria-expanded="open"
        @click="open = !open"
      >
        {{ open ? 'Ẩn tìm kiếm AI' : 'Tìm bằng ảnh / mô tả AI' }}
      </button>
    </div>

    <div v-if="open" class="ai-search-body">
      <div class="ai-search-tabs" role="tablist" aria-label="Chế độ tìm kiếm AI">
        <button
          type="button"
          role="tab"
          :aria-selected="mode === 'image'"
          :class="['ai-search-tab', { active: mode === 'image' }]"
          @click="switchMode('image')"
        >
          Tìm bằng ảnh
        </button>
        <button
          type="button"
          role="tab"
          :aria-selected="mode === 'semantic'"
          :class="['ai-search-tab', { active: mode === 'semantic' }]"
          @click="switchMode('semantic')"
        >
          Tìm theo mô tả
        </button>
      </div>

      <form v-if="mode === 'image'" class="ai-search-form" @submit.prevent="runImageSearch">
        <label class="ai-search-field">
          <span>Chọn ảnh đôi giày (JPEG hoặc PNG, tối đa 5 MB)</span>
          <input
            type="file"
            accept="image/jpeg,image/png"
            :disabled="loading"
            @change="onFileChange"
          />
        </label>

        <div v-if="previewUrl" class="ai-search-preview">
          <img :src="previewUrl" alt="Ảnh giày đã chọn để tìm kiếm" />
          <button type="button" class="text-button" :disabled="loading" @click="clearImage">
            Xóa ảnh
          </button>
        </div>

        <button class="primary-button" type="submit" :disabled="loading || !selectedFile">
          {{ loading ? 'Đang tìm mẫu tương tự…' : 'Tìm giày giống ảnh này' }}
        </button>
      </form>

      <form v-else class="ai-search-form" @submit.prevent="runSemanticSearch">
        <label class="ai-search-field">
          <span>Mô tả nhu cầu của bạn</span>
          <input
            v-model="semanticQuery"
            type="search"
            :maxlength="MAX_QUERY_LENGTH"
            placeholder="VD: giày đi mưa, dễ phối đồ công sở"
            :disabled="loading"
          />
        </label>
        <button class="primary-button" type="submit" :disabled="loading">
          {{ loading ? 'Đang phân tích mô tả…' : 'Tìm theo mô tả' }}
        </button>
      </form>

      <p v-if="loading" class="inline-state" role="status">Đang xử lý tìm kiếm AI…</p>
      <p v-if="error" class="form-error ai-search-error" role="alert">{{ error }}</p>

      <div v-if="!loading && hasSearched && !results.length && !error" class="inline-state">
        <p>Chưa tìm thấy mẫu giày phù hợp hoặc chưa có dữ liệu embedding.</p>
      </div>

      <ul v-if="results.length" class="ai-search-results" aria-label="Kết quả tìm kiếm AI">
        <li v-for="item in results" :key="item.productId" class="ai-search-card">
          <RouterLink :to="`/products/${item.publicId}`">
            <img
              :src="productListingImage(item.primaryImage || PRODUCT_IMAGE_PLACEHOLDER)"
              :alt="item.name"
              @error="handleProductImageError"
            />
            <div class="ai-search-card-copy">
              <strong>{{ item.name }}</strong>
              <span v-if="item.category">{{ item.category }}</span>
            </div>
          </RouterLink>
        </li>
      </ul>
    </div>
  </section>
</template>

<style scoped>
.ai-search-panel {
  margin: 0.75rem 0 1.25rem;
}

.ai-search-body {
  margin-top: 0.75rem;
  padding: 1rem;
  border: 1px solid var(--border-subtle, #e2e2e2);
  border-radius: 10px;
  background: var(--surface-card, #ffffff);
  display: grid;
  gap: 0.85rem;
}

.ai-search-tabs {
  display: flex;
  gap: 0.5rem;
  flex-wrap: wrap;
}

.ai-search-tab {
  padding: 0.45rem 0.9rem;
  border: 1px solid var(--border-subtle, #d4d4d4);
  border-radius: 999px;
  background: transparent;
  cursor: pointer;
  font: inherit;
}

.ai-search-tab.active {
  background: var(--text-primary, #111111);
  color: #ffffff;
  border-color: var(--text-primary, #111111);
}

.ai-search-form {
  display: grid;
  gap: 0.75rem;
  max-width: 36rem;
}

.ai-search-field {
  display: grid;
  gap: 0.35rem;
}

.ai-search-preview {
  display: flex;
  align-items: center;
  gap: 0.75rem;
}

.ai-search-preview img {
  width: 96px;
  height: 96px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid var(--border-subtle, #e2e2e2);
}

.ai-search-results {
  list-style: none;
  padding: 0;
  margin: 0;
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(170px, 1fr));
  gap: 0.85rem;
}

.ai-search-card a {
  display: grid;
  gap: 0.4rem;
  text-decoration: none;
  color: inherit;
  border: 1px solid var(--border-subtle, #e5e5e5);
  border-radius: 8px;
  overflow: hidden;
  padding-bottom: 0.5rem;
}

.ai-search-card img {
  width: 100%;
  aspect-ratio: 4 / 3;
  object-fit: cover;
}

.ai-search-card-copy {
  display: grid;
  gap: 0.15rem;
  padding: 0 0.6rem;
}
</style>
