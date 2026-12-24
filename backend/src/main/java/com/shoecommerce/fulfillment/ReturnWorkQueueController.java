package com.shoecommerce.fulfillment;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.shoecommerce.identity.SessionPrincipal;

@RestController
@RequestMapping("/api/v1/operations/returns")
class ReturnWorkQueueController {
    private final ReturnRequestService returns;

    ReturnWorkQueueController(ReturnRequestService returns) { this.returns = returns; }

    @GetMapping
    ReturnRequestService.WorkPage queue(@AuthenticationPrincipal SessionPrincipal actor,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return returns.queue(actor, page, size);
    }
}
