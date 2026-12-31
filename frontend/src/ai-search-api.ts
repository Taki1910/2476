// Client API cho các tính năng AI theo PLAN-AI-shoe-store.md.
// API key chỉ nằm ở backend; Vue chỉ gửi FormData / query lên REST API nội bộ.

export type AiSearchProduct = {
  productId: number
  publicId: string
  name: string
  category: string | null
  collection: string | null
  primaryImage: string | null
  distance: number
}

export type ProductTagSuggestion = {
  suggestedName: string
  suggestedCategory: string
  suggestedStyle: string
  suggestedColors: string[]
  suggestedDescription: string
}

export type ReindexSummary = {
  indexedText: number
  indexedImage: number
  skipped: number
  failed: number
  imageWarnings?: string[]
}

type CsrfToken = {
  headerName: string
  token: string
}

async function fetchCsrf(): Promise<CsrfToken> {
  const response = await fetch('/api/v1/auth/csrf', { credentials: 'include' })
  if (!response.ok) {
    throw new Error('Không lấy được mã bảo vệ CSRF từ hệ thống.')
  }
  return response.json() as Promise<CsrfToken>
}

async function parseErrorMessage(response: Response): Promise<string> {
  try {
    const data = (await response.json()) as { error?: string; detail?: string; message?: string }
    if (data.error) return data.error
    if (data.detail) return data.detail
    if (data.message) return data.message
  } catch {
    // Bỏ qua lỗi parse JSON nếu response không phải JSON
  }
  return `Yêu cầu thất bại (HTTP ${response.status}).`
}

export const aiSearchApi = {
  async searchByImage(file: File, limit = 8): Promise<AiSearchProduct[]> {
    const token = await fetchCsrf()
    const form = new FormData()
    form.append('file', file)
    const response = await fetch(`/api/v1/search/image?limit=${encodeURIComponent(String(limit))}`, {
      method: 'POST',
      credentials: 'include',
      headers: { [token.headerName]: token.token },
      body: form,
    })
    if (!response.ok) {
      throw new Error(await parseErrorMessage(response))
    }
    return response.json() as Promise<AiSearchProduct[]>
  },

  async searchBySemantic(query: string, limit = 8): Promise<AiSearchProduct[]> {
    const params = new URLSearchParams({ q: query, limit: String(limit) })
    const response = await fetch(`/api/v1/search/semantic?${params.toString()}`, {
      credentials: 'include',
    })
    if (!response.ok) {
      throw new Error(await parseErrorMessage(response))
    }
    return response.json() as Promise<AiSearchProduct[]>
  },

  async suggestProductTags(file: File): Promise<ProductTagSuggestion> {
    const token = await fetchCsrf()
    const form = new FormData()
    form.append('file', file)
    const response = await fetch('/api/v1/admin/products/suggest-tags', {
      method: 'POST',
      credentials: 'include',
      headers: { [token.headerName]: token.token },
      body: form,
    })
    if (!response.ok) {
      throw new Error(await parseErrorMessage(response))
    }
    return response.json() as Promise<ProductTagSuggestion>
  },

  async reindexEmbeddings(): Promise<ReindexSummary> {
    const token = await fetchCsrf()
    const response = await fetch('/api/v1/admin/embeddings/reindex', {
      method: 'POST',
      credentials: 'include',
      headers: { [token.headerName]: token.token },
    })
    if (!response.ok) {
      throw new Error(await parseErrorMessage(response))
    }
    return response.json() as Promise<ReindexSummary>
  },
}
