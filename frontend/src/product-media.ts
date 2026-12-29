const CONTROLLED_PRODUCT_RASTER = /^\/products\/([^/?#]+?)(?:-(?:640|1200))?\.(?:png|webp)$/

export const PRODUCT_IMAGE_PLACEHOLDER = '/products/placeholder.svg'
export const productAlt = (name: string, description?: string) => description?.trim() || name
export const productListingImage = (source: string) =>
  CONTROLLED_PRODUCT_RASTER.test(source)
    ? source.replace(CONTROLLED_PRODUCT_RASTER, '/products/$1-640.webp')
    : source
export const productDetailImage = (source: string) =>
  CONTROLLED_PRODUCT_RASTER.test(source)
    ? source.replace(CONTROLLED_PRODUCT_RASTER, '/products/$1-1200.webp')
    : source

export function handleProductImageError(event: Event) {
  const image = event.target as HTMLImageElement | null
  if (!image || image.getAttribute('src')?.endsWith(PRODUCT_IMAGE_PLACEHOLDER)) return
  image.src = PRODUCT_IMAGE_PLACEHOLDER
}
