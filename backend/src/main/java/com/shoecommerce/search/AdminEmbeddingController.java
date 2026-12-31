package com.shoecommerce.search;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Endpoint quản trị để tạo/cập nhật lại vector embedding cho toàn bộ sản phẩm.
 * Chỉ tài khoản có quyền CATALOG_MANAGE (admin/quản lý) mới được phép gọi.
 */
@RestController
@RequestMapping("/api/v1/admin/embeddings")
public class AdminEmbeddingController {

    private final IndexingService indexingService;
    private final AuthorizationPolicy authorization;

    public AdminEmbeddingController(IndexingService indexingService, AuthorizationPolicy authorization) {
        this.indexingService = indexingService;
        this.authorization = authorization;
    }

    @PostMapping("/reindex")
    public IndexingService.ReindexSummary reindex(@AuthenticationPrincipal SessionPrincipal actor) {
        authorization.requirePermission(actor, PermissionCode.CATALOG_MANAGE);
        return indexingService.reindexAll();
    }

    @ExceptionHandler(EmbeddingException.class)
    public ResponseEntity<Map<String, String>> handleEmbeddingFailure(EmbeddingException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", ex.getMessage()));
    }
}
