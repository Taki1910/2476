-- Cập nhật primary_image của 14 ảnh mẫu (18 sản phẩm demo) sang bản .jpg để AI visual search có thể index.
-- Giữ nguyên file .webp gốc và hero_image; không chỉnh sửa các migration đã chạy (V1-V63).
UPDATE dbo.catalog_product
SET primary_image = REPLACE(primary_image, '.webp', '.jpg')
WHERE primary_image IN (
    '/products/after-dark-1200.webp',
    '/products/basket-retro-1200.webp',
    '/products/city-loafer-1200.webp',
    '/products/court-classic-1200.webp',
    '/products/court-high-1200.webp',
    '/products/daily-canvas-1200.webp',
    '/products/form-trainer-1200.webp',
    '/products/lite-runner-1200.webp',
    '/products/metro-runner-1200.webp',
    '/products/pace-knit-1200.webp',
    '/products/studio-low-1200.webp',
    '/products/trail-edge-1200.webp',
    '/products/trail-form-1200.webp',
    '/products/urban-hiker-1200.webp'
);
