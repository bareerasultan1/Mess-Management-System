package com.giki.mess.campus.login;

import java.security.Principal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/account")
@Profile("integrated")
class AccountProfile {
    private final JdbcClient db;
    private final Clock clock;

    AccountProfile(JdbcClient db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    record Settings(Boolean notifications, Boolean menuUpdates, Boolean paymentReminders, Boolean darkMode) {}
    record Details(String fullName, String registrationNumber, boolean notifications, boolean menuUpdates,
                   boolean paymentReminders, boolean darkMode) {}
    record Notice(UUID id, String kind, String summary) {}

    @GetMapping("/profile")
    Details profile(Principal principal) {
        return db.sql("""
                select u.full_name,b.registration_number,
                       coalesce(p.notifications,true) as notifications,
                       coalesce(p.menu_updates,true) as menu_updates,
                       coalesce(p.payment_reminders,true) as payment_reminders,
                       coalesce(p.dark_mode,false) as dark_mode
                from users u left join campus_profile_settings p on p.user_id=u.id
                left join campus_billing_student b on b.user_id=u.id
                where u.username=? and u.active
                """).param(principal.getName()).query(Details.class).optional().orElseThrow();
    }

    @PutMapping("/settings")
    void settings(Principal principal, @RequestBody Settings request) {
        if (request.notifications()==null || request.menuUpdates()==null
                || request.paymentReminders()==null || request.darkMode()==null) {
            throw new IllegalArgumentException("Supply all profile settings.");
        }
        int updated = db.sql("""
                insert into campus_profile_settings(user_id,notifications,menu_updates,payment_reminders,dark_mode)
                select id,?,?,?,? from users where username=? and active
                on conflict(user_id) do update set notifications=excluded.notifications,menu_updates=excluded.menu_updates,
                    payment_reminders=excluded.payment_reminders,dark_mode=excluded.dark_mode
                """).params(request.notifications(),request.menuUpdates(),request.paymentReminders(),request.darkMode(),
                        principal.getName()).update();
        if (updated!=1) throw new java.util.NoSuchElementException();
    }

    @GetMapping("/notices")
    List<Notice> notices(Principal principal) {
        var settings=profile(principal);
        if (!settings.notifications()) return List.of();
        return db.sql("""
                select id,kind,summary from (
                    select distinct on (recipient is null) id,kind,summary,occurred
                    from campus_event where occurred>=? and (
                        (? and recipient is null and kind in ('MENU','SPECIAL_MEAL'))
                        or (? and recipient=? and kind in ('BILL','DUE','OVERDUE'))
                    )
                    order by (recipient is null),occurred desc,id desc
                ) latest order by occurred desc,id desc
                """).params(OffsetDateTime.now(clock).minusDays(1),settings.menuUpdates(),settings.paymentReminders(),
                        principal.getName()).query(Notice.class).list();
    }
}
