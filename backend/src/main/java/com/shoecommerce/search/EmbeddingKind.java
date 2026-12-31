package com.shoecommerce.search;

/**
 * Loại vector embedding được lưu trong bảng product_embedding.
 * Tách riêng IMAGE và TEXT để ảnh so với ảnh, câu mô tả so với văn bản.
 */
public enum EmbeddingKind {
    IMAGE,
    TEXT
}
