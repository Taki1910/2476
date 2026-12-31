package com.shoecommerce.fulfillment;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.shoecommerce.identity.SessionPrincipal;

class CustomerReturnControllerTest {
    @Test
    void forwardsOptionalFocusParameterToReturnService() {
        ReturnRequestService service = mock(ReturnRequestService.class);
        CustomerReturnController controller = new CustomerReturnController(service);
        SessionPrincipal actor = mock(SessionPrincipal.class);
        UUID orderId = UUID.randomUUID();
        UUID focus = UUID.randomUUID();

        controller.list(actor, orderId, 1, 10, focus);

        verify(service).listOwn(actor, orderId, 1, 10, focus);
    }
}
