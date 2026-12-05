package com.giki.mess.campus.menu;

import com.giki.mess.campus.persistence.MenuRepository;
import com.giki.mess.campus.contract.*;
import com.giki.mess.campus.domain.Rules;
import com.giki.mess.campus.domain.Conflict;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Menus {
    public record Menu(UUID id, LocalDate day, String meal, String dishes, boolean special, boolean published, long version) {}
    public record Draft(LocalDate day, String meal, String dishes, boolean special) {}
    private final MenuRepository store;
    private final EventPublisher events;
    private final Clock clock;

    public Menus(MenuRepository store, EventPublisher events, Clock clock) {
        this.store = store; this.events = events; this.clock = clock;
    }
    @Transactional
    public UUID create(LocalDate day, String meal, String dishes, boolean special) {
        if (day == null) throw new IllegalArgumentException("Choose a date.");
        UUID id = UUID.randomUUID();
        store.insert(id,day,Rules.meal(meal),Rules.text(dishes,500),special);
        return id;
    }
    @Transactional
    public int importPublished(List<Draft> rows) {
        if (rows == null || rows.isEmpty() || rows.size() > 90 || rows.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Submit between 1 and 90 dated menu rows.");
        }
        record Slot(LocalDate day, String meal) {}
        var menu = new TreeMap<Slot,Draft>(Comparator.comparing(Slot::day).thenComparing(Slot::meal));
        for (Draft row : rows) {
            if (row.day() == null) throw new IllegalArgumentException("Each CSV row needs a date.");
            var slot = new Slot(row.day(), Rules.meal(row.meal()));
            var item = new Draft(slot.day(), slot.meal(), Rules.text(row.dishes(),500), row.special());
            if (menu.putIfAbsent(slot,item) != null) {
                throw new IllegalArgumentException("Duplicate meal for " + slot.day() + ": " + slot.meal());
            }
        }
        for (Draft item : menu.values()) {
            store.upsertPublished(UUID.randomUUID(),item.day(),item.meal(),item.dishes(),item.special())
                .ifPresent(this::announce);
        }
        return menu.size();
    }
    @Transactional
    public void edit(UUID id, long version, String dishes, boolean special) {
        Menu saved = store.edit(id,version,Rules.text(dishes,500),special).orElseThrow(Conflict::new);
        if (saved.published()) announce(saved);
    }
    @Transactional
    public UUID publish(UUID id, long version) {
        Menu saved = store.publish(id,version).orElseThrow(Conflict::new);
        return announce(saved);
    }
    private UUID announce(Menu menu) {
        UUID id = UUID.randomUUID();
        var kind = menu.special() ? AlertEvent.Kind.SPECIAL_MEAL : AlertEvent.Kind.MENU;
        events.publish(new AlertEvent(id, clock.instant(), kind, null, menu.day() + " " + menu.meal() + " menu updated."));
        return id;
    }
    public List<Menu> list(LocalDate day, String meal, boolean staff, int page) {
        String mealType = meal == null ? null : Rules.meal(meal);
        int offset = Rules.offset(page);
        if (!staff && day != null) return store.effectiveMenu(day,mealType,offset);
        return store.list(day,mealType,staff,offset);
    }
}
