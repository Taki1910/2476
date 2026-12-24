export const PRODUCT_IMAGE_PLACEHOLDER = '/products/placeholder.svg'
export const productAlt = (name: string, description?: string) => description?.trim() || name
export const productListingImage = (source: string) =>
  /^\/products\/[^/?#]+\.png$/.test(source)
    ? source.replace(/\.png$/, '-640.webp')
    : source
export const productDetailImage = (source: string) =>
  /^\/products\/[^/?#]+\.png$/.test(source)
    ? source.replace(/\.png$/, '-1200.webp')
    : source

export function handleProductImageError(event: Event) {
  const image = event.target as HTMLImageElement | null
  if (!image || image.getAttribute('src')?.endsWith(PRODUCT_IMAGE_PLACEHOLDER)) return
  image.src = PRODUCT_IMAGE_PLACEHOLDER
}
