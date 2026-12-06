package com.giki.mess.campus.domain;

/** Legal changes to the stored state of a feedback or complaint case. */
public final class CaseTransitions {
    private CaseTransitions() {}

    public static boolean allows(String from, String to) {
        return switch (from) {
            case "OPEN" -> "IN_REVIEW".equals(to);
            case "IN_REVIEW" -> "RESOLVED".equals(to);
            case "RESOLVED" -> "CLOSED".equals(to);
            default -> false;
        };
    }
}
