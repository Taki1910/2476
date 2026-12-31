import { createSSRApp } from 'vue'
import { renderToString } from 'vue/server-renderer'
import { createMemoryHistory, createRouter } from 'vue-router'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { aiSearchApi } from './ai-search-api'
import AiShoeSearchPanel from './components/AiShoeSearchPanel.vue'
import panelSource from './components/AiShoeSearchPanel.vue?raw'
import productsViewSource from './views/ProductsView.vue?raw'

function makeRouter() {
  return createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component: { template: '<div />' } },
      { path: '/products/:id', component: { template: '<div />' } },
    ],
  })
}

describe('AI shoe search & auto-tagging', () => {
  afterEach(() => {
    vi.restoreAllMocks()
    vi.unstubAllGlobals()
  })

  it('gửi FormData kèm CSRF token lên /api/v1/search/image và trả kết quả', async () => {
    const fetchMock = vi.fn(async (url: string) => {
      if (url.includes('/api/v1/auth/csrf')) {
        return new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 'tok' }), { status: 200 })
      }
      return new Response(JSON.stringify([
        {
          productId: 1,
          publicId: '11111111-1111-1111-1111-111111111111',
          name: 'Stride Pro',
          category: 'RUNNING',
          collection: 'Metro',
          primaryImage: '/images/stride.png',
          distance: 0.15,
        },
      ]), { status: 200 })
    })
    vi.stubGlobal('fetch', fetchMock)

    const file = new File(['img'], 'shoe.jpg', { type: 'image/jpeg' })
    const results = await aiSearchApi.searchByImage(file, 8)

    expect(results).toHaveLength(1)
    expect(results[0]?.name).toBe('Stride Pro')
    const [calledUrl, init] = fetchMock.mock.calls[1] as unknown as [string, RequestInit]
    expect(calledUrl).toContain('/api/v1/search/image')
    expect(init.method).toBe('POST')
    expect(init.body).toBeInstanceOf(FormData)
    expect((init.headers as Record<string, string>)['X-XSRF-TOKEN']).toBe('tok')
  })

  it('gửi semantic query và ném thông báo lỗi rõ ràng khi AI lỗi 503', async () => {
    const fetchMock = vi.fn(async () =>
      new Response(JSON.stringify({ error: 'Gemini HTTP 429' }), { status: 503 }))
    vi.stubGlobal('fetch', fetchMock)

    await expect(aiSearchApi.searchBySemantic('giày đi mưa, dễ phối đồ công sở', 8))
      .rejects.toThrow('Gemini HTTP 429')
  })

  it('gọi suggest-tags và reindex kèm CSRF token', async () => {
    const fetchMock = vi.fn(async (url: string) => {
      if (url.includes('/api/v1/auth/csrf')) {
        return new Response(JSON.stringify({ headerName: 'X-XSRF-TOKEN', token: 'tok' }), { status: 200 })
      }
      if (url.includes('/api/v1/admin/products/suggest-tags')) {
        return new Response(JSON.stringify({
          suggestedName: 'Giày chạy bộ tối giản',
          suggestedCategory: 'Running',
          suggestedStyle: 'Cổ thấp',
          suggestedColors: ['Trắng'],
          suggestedDescription: 'Gọn nhẹ đi hằng ngày.',
        }), { status: 200 })
      }
      return new Response(JSON.stringify({
        indexedText: 2,
        indexedImage: 1,
        skipped: 3,
        failed: 0,
      }), { status: 200 })
    })
    vi.stubGlobal('fetch', fetchMock)

    const file = new File(['img'], 'shoe.png', { type: 'image/png' })
    const suggestion = await aiSearchApi.suggestProductTags(file)
    expect(suggestion.suggestedCategory).toBe('Running')

    const summary = await aiSearchApi.reindexEmbeddings()
    expect(summary.indexedText).toBe(2)
    expect(summary.skipped).toBe(3)
  })

  it('render SSR panel tìm kiếm AI và đảm bảo kiểm tra JPEG/PNG + 5 MB, không tự lưu ở admin', async () => {
    const html = await renderToString(createSSRApp(AiShoeSearchPanel).use(makeRouter()))
    expect(html).toContain('Tìm bằng ảnh / mô tả AI')
    expect(html).toContain('aria-expanded="false"')

    expect(panelSource).toContain('image/jpeg')
    expect(panelSource).toContain('image/png')
    expect(panelSource).toContain('5 * 1024 * 1024')
    expect(panelSource).toContain('URL.revokeObjectURL')
    expect(panelSource).not.toContain('similarityPercent')
    expect(panelSource).not.toContain('Độ tương đồng')

    expect(productsViewSource).toContain('suggestProductTags')
    expect(productsViewSource).toContain('reindexEmbeddings')
    expect(productsViewSource).not.toMatch(/suggestProductTags[\s\S]{0,600}createProduct\(/)
  })
})
