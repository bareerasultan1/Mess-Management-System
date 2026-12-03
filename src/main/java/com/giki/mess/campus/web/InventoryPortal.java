package com.giki.mess.campus.web;

import com.giki.mess.campus.inventory.InventoryManager;
import java.util.List;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("integrated")
@RequestMapping("/api/staff/inventory")
class InventoryPortal {
    private final InventoryManager inventory;

    InventoryPortal(InventoryManager inventory) {
        this.inventory = inventory;
    }

    record StockCount(Long stockGrams) {}
    record Snapshot(List<InventoryManager.Ingredient> ingredients, List<InventoryManager.Alert> alerts,
                    List<InventoryManager.MealCount> today) {}

    @GetMapping
    Snapshot inventory() {
        return new Snapshot(inventory.ingredients(), inventory.alerts(), inventory.today());
    }

    @PostMapping
    void add(@RequestBody InventoryManager.Setup item) {
        inventory.add(item);
    }

    @PutMapping("/{id}/stock")
    void count(@PathVariable long id, @RequestBody StockCount count) {
        if (count.stockGrams() == null) {
            throw new IllegalArgumentException("Enter the current stock in grams.");
        }
        inventory.countStock(id, count.stockGrams());
    }
}
