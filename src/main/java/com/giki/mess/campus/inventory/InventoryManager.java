package com.giki.mess.campus.inventory;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.NoSuchElementException;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("integrated")
public class InventoryManager {
    private static final int LOW_PERCENT = 15;
    private static final int FORECAST_DAYS = 7;
    private final JdbcClient db;
    private final Clock clock;

    public InventoryManager(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    public record Ingredient(long id, String name, long capacityGrams, long stockGrams, int breakfastGrams,
                             int lunchGrams, int dinnerGrams, boolean low, long forecastGrams) {}
    public record Alert(String name, long stockGrams, OffsetDateTime occurredAt) {}
    public record MealCount(String mealType, long entries) {}
    public record Setup(String name, long capacityGrams, long stockGrams, int breakfastGrams,
                        int lunchGrams, int dinnerGrams) {}
    private record Stock(long id, long stockGrams, long capacityGrams) {
        boolean low() { return stockGrams * 100 < capacityGrams * LOW_PERCENT; }
    }

    @Transactional
    public void add(Setup item) {
        if (item.name() == null || item.name().isBlank() || item.name().strip().length() > 80
                || item.capacityGrams() < 1 || item.capacityGrams() > 1_000_000_000L
                || item.stockGrams() < 0 || item.stockGrams() > item.capacityGrams()
                || !validPortion(item.breakfastGrams()) || !validPortion(item.lunchGrams()) || !validPortion(item.dinnerGrams())) {
            throw new IllegalArgumentException("Enter a name, stock within capacity, and valid grams per serving.");
        }
        lockUpdates();
        var inserted = db.sql("""
            insert into inventory_ingredient(name,capacity_grams,stock_grams,breakfast_grams,lunch_grams,dinner_grams,tracked_from)
            values (?,?,?,?,?,?,?) returning id,stock_grams,capacity_grams
            """).params(item.name().strip(), item.capacityGrams(), item.stockGrams(), item.breakfastGrams(),
                item.lunchGrams(), item.dinnerGrams(), OffsetDateTime.now(clock)).query(Stock.class).single();
        recordLowStock(null, inserted);
    }

    @Transactional
    public void countStock(long id, long stockGrams) {
        reconcile();
        var previous = db.sql("select id,stock_grams,capacity_grams from inventory_ingredient where id=?")
                .param(id).query(Stock.class).optional().orElseThrow(NoSuchElementException::new);
        if (stockGrams < 0 || stockGrams > previous.capacityGrams()) {
            throw new IllegalArgumentException("Stock must be between zero and capacity.");
        }
        saveStock(previous, stockGrams);
    }

    @Transactional
    public void reconcile() {
        lockUpdates();
        var changes = db.sql("""
            with pending as (
                select i.id as ingredient_id, s.id as scan_id,
                       case s.meal_type when 'BREAKFAST' then i.breakfast_grams
                           when 'LUNCH' then i.lunch_grams else i.dinner_grams end as demand_grams
                from inventory_ingredient i join scan_logs s
                    on s.scan_type='IN' and s.scanned_at>=i.tracked_from
                where not exists (
                    select 1 from inventory_consumption c where c.ingredient_id=i.id and c.scan_id=s.id)
            ), inserted as (
                insert into inventory_consumption(ingredient_id,scan_id,demand_grams)
                select ingredient_id,scan_id,demand_grams from pending where demand_grams>0
                on conflict do nothing returning ingredient_id,demand_grams
            )
            select i.id,i.stock_grams,i.capacity_grams,sum(s.demand_grams) as demand
            from inserted s join inventory_ingredient i on i.id=s.ingredient_id
            group by i.id
            """).query((rs, row) -> new Consumption(
                new Stock(rs.getLong("id"), rs.getLong("stock_grams"), rs.getLong("capacity_grams")),
                rs.getLong("demand"))).list();
        for (Consumption change : changes) {
            saveStock(change.previous(), Math.max(0, change.previous().stockGrams() - change.demand()));
        }
    }

    public List<Ingredient> ingredients() {
        LocalDate today = LocalDate.now(clock);
        return db.sql("""
            with meals as (
                select count(*) filter(where meal_type='BREAKFAST') as breakfast,
                       count(*) filter(where meal_type='LUNCH') as lunch,
                       count(*) filter(where meal_type='DINNER') as dinner
                from scan_logs where scan_type='IN' and scan_date>=? and scan_date<?
            )
            select i.id,i.name,i.capacity_grams,i.stock_grams,i.breakfast_grams,i.lunch_grams,i.dinner_grams,
                   i.stock_grams*100<i.capacity_grams*? as low,
                   ceil((m.breakfast*i.breakfast_grams+m.lunch*i.lunch_grams+m.dinner*i.dinner_grams)::numeric/?)::bigint
                       as forecast_grams
            from inventory_ingredient i cross join meals m order by i.name
            """).params(today.minusDays(FORECAST_DAYS), today, LOW_PERCENT, FORECAST_DAYS)
                .query(Ingredient.class).list();
    }

    public List<Alert> alerts() {
        return db.sql("""
            select i.name,a.stock_grams,a.occurred_at from inventory_alert a
            join inventory_ingredient i on i.id=a.ingredient_id order by a.id desc limit 20
            """).query(Alert.class).list();
    }

    public List<MealCount> today() {
        return db.sql("""
            select meal_type,count(*) as entries from scan_logs where scan_type='IN' and scan_date=?
            group by meal_type order by meal_type
            """).param(LocalDate.now(clock)).query(MealCount.class).list();
    }

    private void lockUpdates() {
        db.sql("select 1 from pg_advisory_xact_lock(1823402848)").query(Integer.class).single();
    }

    private void saveStock(Stock previous, long quantity) {
        db.sql("update inventory_ingredient set stock_grams=? where id=?").params(quantity, previous.id()).update();
        recordLowStock(previous, new Stock(previous.id(), quantity, previous.capacityGrams()));
    }

    private void recordLowStock(Stock previous, Stock current) {
        if (current.low() && (previous == null || !previous.low())) {
            db.sql("insert into inventory_alert(ingredient_id,stock_grams,occurred_at) values (?,?,?)")
                    .params(current.id(), current.stockGrams(), OffsetDateTime.now(clock)).update();
        }
    }

    private static boolean validPortion(int grams) {
        return grams >= 0 && grams <= 100_000;
    }

    private record Consumption(Stock previous, long demand) {}
}
