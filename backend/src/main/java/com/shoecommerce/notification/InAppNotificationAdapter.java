package com.shoecommerce.notification;

import java.util.UUID;

import org.springframework.stereotype.Component;

interface InAppNotificationAdapter {
    void deliver(DeliveryItem item);

    record DeliveryItem(long id, UUID publicId, UUID claimToken, int failures) { }

    @Component
    final class DefaultInAppNotificationAdapter implements InAppNotificationAdapter {
        @Override
        public void deliver(DeliveryItem item) {
            // In-app inbox persistence is finalized by marking the claimed row SENT.
        }
    }
}
