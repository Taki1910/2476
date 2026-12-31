package com.shoecommerce.search;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * REST API công khai cho tìm kiếm giày bằng ảnh (P1) và mô tả (P2).
 * Controller chỉ điều phối HTTP và trả lỗi rõ ràng; logic nghiệp vụ nằm trong SearchService.
 */
@RestController
@RequestMapping("/api/v1/search")
public class SearchController {

    private final SearchService searchService;

    public SearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @PostMapping(value = "/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public List<SearchService.SearchProductResult> searchByImage(
            @RequestParam("file") MultipartFile file,
            @RequestParam(name = "limit", defaultValue = "8") int limit) {
        return searchService.searchByImage(file, limit);
    }

    @GetMapping("/semantic")
    public List<SearchService.SearchProductResult> searchByText(
            @RequestParam("q") String query,
            @RequestParam(name = "limit", defaultValue = "8") int limit,
            @RequestParam(name = "minPrice", required = false) BigDecimal minPrice,
            @RequestParam(name = "maxPrice", required = false) BigDecimal maxPrice,
            @RequestParam(name = "category", required = false) String category,
            @RequestParam(name = "color", required = false) String color,
            @RequestParam(name = "inStock", required = false) Boolean inStock) {
        ProductEmbeddingRepository.SearchFilter filter = new ProductEmbeddingRepository.SearchFilter(
                minPrice, maxPrice, category, color, inStock);
        return searchService.searchByText(query, limit, filter);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(EmbeddingException.class)
    public ResponseEntity<Map<String, String>> handleEmbeddingFailure(EmbeddingException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", ex.getMessage()));
    }
}
