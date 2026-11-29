package dev.balaio.orders.payment;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the reconciler in the background. Off with {@code orders.reconciler.enabled=false} (tests). */
@Component
@ConditionalOnProperty(name = "orders.reconciler.enabled", havingValue = "true", matchIfMissing = true)
class ReconcilerJob {

    private final Reconciler reconciler;

    ReconcilerJob(Reconciler reconciler) {
        this.reconciler = reconciler;
    }

    @Scheduled(fixedDelayString = "${orders.reconciler.delay:2s}")
    void tick() {
        while (reconciler.runOnce() >= Reconciler.BATCH) {
            // a full batch: there may be more due right now
        }
    }
}
