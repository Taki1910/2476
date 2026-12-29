package com.shoecommerce.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "notifications.worker.enabled", havingValue = "true", matchIfMissing = true)
public class NotificationDeliveryScheduler {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationDeliveryScheduler.class);

    private final NotificationDeliveryService delivery;

    public NotificationDeliveryScheduler(NotificationDeliveryService delivery) {
        this.delivery = delivery;
    }

    @Scheduled(fixedDelayString = "${notifications.worker.poll-delay:PT2S}")
    public void poll() {
        try {
            delivery.processDue();
        } catch (RuntimeException exception) {
            LOG.warn("Notification worker poll failed: {}", exception.getMessage());
        }
    }
}
