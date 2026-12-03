package com.giki.mess.campus.inventory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("integrated")
@ConditionalOnProperty(name = "mess.scheduling", havingValue = "true")
class InventorySchedule {
    private final InventoryManager inventory;

    InventorySchedule(InventoryManager inventory) {
        this.inventory = inventory;
    }

    @Scheduled(fixedDelayString = "${mess.inventory.refresh-ms:5000}")
    void refresh() {
        inventory.reconcile();
    }
}
