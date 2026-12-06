package com.giki.mess.campus;

import java.time.*;
import java.util.UUID;
import com.giki.mess.campus.domain.CaseTransitions;
import com.giki.mess.campus.domain.Rules;
import com.giki.mess.campus.contract.AlertEvent;
import com.giki.mess.campus.contract.BillingAdapter;

/** Same checks run with plain Java or through JUnit. */
public final class DomainChecks {
    private static int checks;
    private static void check(boolean value) {
        if (!value) throw new AssertionError("Failed check " + (checks + 1));
        checks++;
    }
    private static void rejects(Runnable action) {
        try { action.run(); } catch (IllegalArgumentException expected) { check(true); return; }
        throw new AssertionError("Expected validation failure");
    }
    public static void main(String... args) {
        checks = 0;
        for (int value : new int[]{1, 3, 5}) check(Rules.rating(value) == value);
        for (int value : new int[]{-1, 0, 6}) rejects(() -> Rules.rating(value));
        check(Rules.text("  Daal  ", 4).equals("Daal"));
        rejects(() -> Rules.text("  ", 10));
        rejects(() -> Rules.text("large", 4));
        rejects(() -> Rules.text(null, 4));
        checkCaseTransitions();
        check(Rules.meal("LUNCH").equals("LUNCH"));
        rejects(() -> Rules.meal("SNACK"));
        rejects(() -> Rules.text("private\0fixture",2000));
        check(Rules.offset(0)==0);
        check(Rules.offset(10000)==200000);
        rejects(() -> Rules.offset(-1));
        rejects(() -> Rules.offset(10001));
        var zone = ZoneId.of("Asia/Karachi");
        var due = LocalDate.of(2026,11,18);
        var midnight = due.atStartOfDay(zone).toInstant();
        check(Rules.dueKind(due, Clock.fixed(midnight.minusNanos(1),zone)).isEmpty());
        check(Rules.dueKind(due, Clock.fixed(midnight,zone)).orElseThrow() == AlertEvent.Kind.DUE);
        check(Rules.dueKind(due, Clock.fixed(midnight.plusSeconds(86400).minusNanos(1),zone)).orElseThrow() == AlertEvent.Kind.DUE);
        check(Rules.dueKind(due, Clock.fixed(midnight.plusSeconds(86400),zone)).orElseThrow() == AlertEvent.Kind.OVERDUE);
        var id = UUID.randomUUID();
        var wire = new BillingAdapter.Notice(id, midnight, "student", "BILL_ISSUED");
        var event = BillingAdapter.translate(wire);
        check(event.id().equals(id) && event.occurred().equals(midnight));
        check(event.kind() == AlertEvent.Kind.BILL && event.recipient().equals("student"));
        rejects(() -> BillingAdapter.translate(new BillingAdapter.Notice(id,midnight,"student","PAID")));
        checkAlertAudiences(id, midnight);
        rejects(() -> new AlertEvent(id, midnight, AlertEvent.Kind.MENU, null, "menu\0update"));
        rejects(() -> new AlertEvent(id, midnight, AlertEvent.Kind.BILL, "student\0id", "Bill update"));
        System.out.println("PASS " + checks + " domain and translation contract checks");
    }

    private static void checkCaseTransitions() {
        String[] states = {"OPEN", "IN_REVIEW", "RESOLVED", "CLOSED", "open", "UNKNOWN"};
        for (int from = 0; from < states.length; from++) {
            for (int to = 0; to < states.length; to++) {
                check(CaseTransitions.allows(states[from], states[to]) == (from < 3 && to == from + 1));
            }
            check(!CaseTransitions.allows(states[from], null));
        }
    }

    private static void checkAlertAudiences(UUID id, Instant occurred) {
        for (var kind : new AlertEvent.Kind[]{AlertEvent.Kind.BILL, AlertEvent.Kind.DUE, AlertEvent.Kind.OVERDUE}) {
            check(new AlertEvent(id, occurred, kind, "student", "Bill update").recipient().equals("student"));
            rejects(() -> new AlertEvent(id, occurred, kind, null, "Bill update"));
            rejects(() -> new AlertEvent(id, occurred, kind, "  ", "Bill update"));
        }
        for (var kind : new AlertEvent.Kind[]{AlertEvent.Kind.MENU, AlertEvent.Kind.ANNOUNCEMENT, AlertEvent.Kind.SPECIAL_MEAL}) {
            check(new AlertEvent(id, occurred, kind, null, "Campus update").recipient() == null);
            rejects(() -> new AlertEvent(id, occurred, kind, "student", "Campus update"));
        }
        check(new AlertEvent(id, occurred, AlertEvent.Kind.MENU, null, "x".repeat(250)).summary().length() == 250);
        rejects(() -> new AlertEvent(id, occurred, AlertEvent.Kind.MENU, null, "x".repeat(251)));
        rejects(() -> new AlertEvent(id, occurred, AlertEvent.Kind.MENU, null, "  "));
        rejects(() -> new AlertEvent(id, occurred, AlertEvent.Kind.MENU, null, null));
    }
}
