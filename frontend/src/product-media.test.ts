import { describe, expect, it } from 'vitest'
import {
  handleProductImageError,
  PRODUCT_IMAGE_PLACEHOLDER,
  productAlt,
  productDetailImage,
  productListingImage
} from './product-media'

describe('product media fallback', () => {
  it('uses only the canonical product name as fallback alt', () => {
    expect(productAlt('City Loafer')).toBe('City Loafer')
    expect(productAlt('City Loafer', 'Side profile on foot')).toBe('Side profile on foot')
    expect(productAlt('City Loafer', '  ')).toBe('City Loafer')
    expect(productAlt('Unknown Product')).toBe('Unknown Product')
    expect(productAlt('City Loafer')).not.toMatch(/leather|da |technical|mesh|suede/i)
  })

  it('uses a neutral local asset when product media is unavailable', () => {
    expect(PRODUCT_IMAGE_PLACEHOLDER).toBe('/products/placeholder.svg')
    expect(PRODUCT_IMAGE_PLACEHOLDER).not.toContain('court-classic')
  })

  it('serves the 640px WebP derivative for controlled listing artwork including the two details thumbnails', () => {
    expect(productListingImage('/products/city-loafer.png')).toBe('/products/city-loafer-640.webp')
    expect(productListingImage('/products/city-loafer-1200.webp')).toBe('/products/city-loafer-640.webp')
    expect(productListingImage('/products/city-loafer-640.webp')).toBe('/products/city-loafer-640.webp')
    expect(productListingImage('/products/lite-runner-details.png')).toBe('/products/lite-runner-details-640.webp')
    expect(productListingImage('/products/form-trainer-details.png')).toBe('/products/form-trainer-details-640.webp')
    expect(productListingImage(PRODUCT_IMAGE_PLACEHOLDER)).toBe(PRODUCT_IMAGE_PLACEHOLDER)
    expect(productListingImage('https://cdn.example/shoe.png')).toBe('https://cdn.example/shoe.png')
  })

  it('serves the 1200px WebP derivative for controlled detail artwork and passes through non-matching paths', () => {
    expect(productDetailImage('/products/city-loafer.png')).toBe('/products/city-loafer-1200.webp')
    expect(productDetailImage('/products/city-loafer-640.webp')).toBe('/products/city-loafer-1200.webp')
    expect(productDetailImage('/products/lite-runner-details.png')).toBe('/products/lite-runner-details-1200.webp')
    expect(productDetailImage(PRODUCT_IMAGE_PLACEHOLDER)).toBe(PRODUCT_IMAGE_PLACEHOLDER)
    expect(productDetailImage('https://cdn.example/shoe.png')).toBe('https://cdn.example/shoe.png')
    expect(productDetailImage('/products/city-loafer-1200.webp')).toBe('/products/city-loafer-1200.webp')
  })

  it('falls back to placeholder once on image load error', () => {
    const target = { src: '/products/missing.png', getAttribute: (name: string) => name === 'src' ? target.src : null }
    handleProductImageError({ target } as unknown as Event)
    expect(target.src).toBe(PRODUCT_IMAGE_PLACEHOLDER)
    handleProductImageError({ target } as unknown as Event)
    expect(target.src).toBe(PRODUCT_IMAGE_PLACEHOLDER)
  })
})
