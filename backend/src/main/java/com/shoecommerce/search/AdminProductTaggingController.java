package com.shoecommerce.search;

import com.shoecommerce.identity.AuthorizationPolicy;
import com.shoecommerce.identity.PermissionCode;
import com.shoecommerce.identity.SessionPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * REST API cho tính năng Auto-tagging (P3) phía admin.
 * Chỉ tài khoản có quyền CATALOG_MANAGE mới được phép sử dụng.
 */
@RestController
@RequestMapping("/api/v1/admin/products")
public class AdminProductTaggingController {

    private final ProductTaggingService productTaggingService;
    private final AuthorizationPolicy authorization;

    public AdminProductTaggingController(
            ProductTaggingService productTaggingService,
            AuthorizationPolicy authorization) {
        this.productTaggingService = productTaggingService;
        this.authorization = authorization;
    }

    @PostMapping(value = "/suggest-tags", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProductTaggingClient.ProductTagSuggestion suggestTags(
            @AuthenticationPrincipal SessionPrincipal actor,
            @RequestParam("file") MultipartFile file) {
        authorization.requirePermission(actor, PermissionCode.CATALOG_MANAGE);
        return productTaggingService.suggestTags(file);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(EmbeddingException.class)
    public ResponseEntity<Map<String, String>> handleAiFailure(EmbeddingException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", ex.getMessage()));
    }
}
