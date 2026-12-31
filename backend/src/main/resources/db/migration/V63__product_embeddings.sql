-- Lưu trữ vector embedding cho tìm kiếm giày bằng ảnh (IMAGE) và mô tả (TEXT).
-- Tách biệt khỏi bảng catalog_product để không ảnh hưởng schema gốc.
-- Yêu cầu SQL Server 2025 (compatibility level 170) hỗ trợ kiểu VECTOR và VECTOR_DISTANCE.
CREATE TABLE dbo.product_embedding (
    product_id   BIGINT        NOT NULL,
    kind         VARCHAR(10)   NOT NULL,
    embedding    VECTOR(768)   NOT NULL,
    model        VARCHAR(100)  NOT NULL,
    content_hash CHAR(64)      NOT NULL,
    updated_at   DATETIME2     NOT NULL CONSTRAINT df_product_embedding_updated_at DEFAULT SYSUTCDATETIME(),
    CONSTRAINT pk_product_embedding PRIMARY KEY (product_id, kind),
    CONSTRAINT fk_product_embedding_product FOREIGN KEY (product_id) REFERENCES dbo.catalog_product(id) ON DELETE CASCADE,
    CONSTRAINT chk_product_embedding_kind CHECK (kind IN ('IMAGE', 'TEXT'))
);
