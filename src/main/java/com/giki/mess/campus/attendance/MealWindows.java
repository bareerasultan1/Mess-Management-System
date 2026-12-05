package com.giki.mess.campus.attendance;

import com.mess.domain.MealType;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@Service
@Profile("integrated")
class MealWindows {
    private final JdbcClient db;

    MealWindows(JdbcClient db) {
        this.db = db;
    }

    record Window(MealType mealType, LocalTime startsAt, LocalTime endsAt) {}

    List<Window> all() {
        return db.sql("select meal_type,starts_at,ends_at from campus_meal_window order by starts_at")
                .query(Window.class).list();
    }

    Optional<MealType> mealAt(LocalTime time) {
        return db.sql("select meal_type from campus_meal_window where starts_at<=? and ends_at>?")
                .params(time, time).query(MealType.class).optional();
    }

    @Transactional
    public void replace(List<Window> windows) {
        if (windows == null || windows.size() != MealType.values().length || windows.stream()
                .anyMatch(w -> w == null || w.mealType() == null || w.startsAt() == null || w.endsAt() == null
                        || !w.startsAt().isBefore(w.endsAt()))
                || windows.stream().map(Window::mealType).distinct().count() != windows.size()) {
            throw new IllegalArgumentException("Enter one valid window for each meal.");
        }
        var sorted = windows.stream().sorted(Comparator.comparing(Window::startsAt)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            if (sorted.get(i).startsAt().isBefore(sorted.get(i - 1).endsAt())) {
                throw new IllegalArgumentException("Meal windows cannot overlap.");
            }
        }
        db.sql("select 1 from pg_advisory_xact_lock(1823402849)").query(Integer.class).single();
        for (Window window : sorted) {
            db.sql("update campus_meal_window set starts_at=?,ends_at=? where meal_type=?")
                    .params(window.startsAt(), window.endsAt(), window.mealType().name()).update();
        }
    }
}

@RestController
@Profile("integrated")
@RequestMapping("/api/admin/meal-windows")
class MealWindowsPortal {
    private final MealWindows windows;

    MealWindowsPortal(MealWindows windows) {
        this.windows = windows;
    }

    @GetMapping
    List<MealWindows.Window> all() { return windows.all(); }

    @PutMapping
    void replace(@RequestBody List<MealWindows.Window> updated) { windows.replace(updated); }
}
