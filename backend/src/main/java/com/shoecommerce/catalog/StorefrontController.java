package com.shoecommerce.catalog;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.shoecommerce.pricing.CartQuoteService;
import com.shoecommerce.pricing.CartQuoteService.LineRequest;
import com.shoecommerce.identity.SessionPrincipal;
import com.shoecommerce.promotion.PromotionService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

@RestController
@RequestMapping("/api/v1/storefront")
public class StorefrontController {
    private final StorefrontCatalogService catalog;
    private final CartQuoteService cartPricing;

    public StorefrontController(StorefrontCatalogService catalog, CartQuoteService cartPricing) {
        this.catalog = catalog;
        this.cartPricing = cartPricing;
    }

    @GetMapping("/products")
    List<StorefrontCatalogService.ProductSummary> products(@RequestParam(required = false) String q) {
        return catalog.browse(q);
    }

    @GetMapping("/discovery")
    StorefrontCatalogService.DiscoveryResponse discovery(@RequestParam(required = false) String q) {
        return catalog.discover(q);
    }

    @GetMapping("/products/{productId}")
    StorefrontCatalogService.ProductDetail product(@PathVariable UUID productId) {
        return catalog.detail(productId);
    }

    @GetMapping("/products/{productId}/variants/{variantId}/branches")
    ResponseEntity<List<BranchAvailability>> branches(@PathVariable UUID productId, @PathVariable UUID variantId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.branches(productId, variantId));
    }

    @GetMapping("/hero")
    StorefrontCatalogService.HeroCarousel hero() {
        return catalog.hero();
    }

    @GetMapping("/shipping-benefits")
    StorefrontCatalogService.ShippingBenefit shippingBenefits() {
        return catalog.shippingBenefits();
    }

    @PostMapping("/cart-quotes") @ResponseStatus(HttpStatus.CREATED)
    CartQuoteService.QuoteView cartQuote(@AuthenticationPrincipal SessionPrincipal actor,
            @Valid @RequestBody CartQuoteRequest request) { return cartPricing.quote(actor, request.items(), request.fulfillment(), request.selection()); }

    @PostMapping("/shipping-estimates")
    ResponseEntity<CartQuoteService.ShippingEstimate> shippingEstimate(@Valid @RequestBody ShippingEstimateRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cartPricing.estimateShipping(request.items(),
                request.destinationProvinceCode(), request.destinationDistrictCode(), request.destinationWardCode()));
    }

    record ShippingEstimateRequest(@NotEmpty @Size(max = 50) List<@NotNull @Valid LineRequest> items,
            @NotBlank @Size(max = 32) String destinationProvinceCode,
            @NotBlank @Size(max = 32) String destinationDistrictCode,
            @NotBlank @Size(max = 32) String destinationWardCode) { }

    record CartQuoteRequest(@jakarta.validation.constraints.NotEmpty @jakarta.validation.constraints.Size(max = 50)
            List<@NotNull @Valid LineRequest> items, @Valid CartQuoteService.FulfillmentQuote fulfillment,
            @Valid VoucherSelectionRequest voucherSelection) {
        PromotionService.VoucherSelection selection() {
            if (voucherSelection == null) return PromotionService.VoucherSelection.none();
            try { return new PromotionService.VoucherSelection(voucherSelection.type(), voucherSelection.code(), voucherSelection.claimId()); }
            catch (IllegalArgumentException invalid) { throw new com.shoecommerce.platform.api.InvalidRequestException("INVALID_VOUCHER_SELECTION", "Choose no voucher, enter one code, or select one claimed offer."); }
        }
    }
    record VoucherSelectionRequest(@NotNull PromotionService.VoucherSelection.Type type, @Size(max = 64) String code, UUID claimId) { }
}
