package com.mess.repository;

import com.mess.domain.MealType;
import com.mess.domain.ScanLog;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

public interface IScanLogRepository {

    /** Runs a scan decision with the storage lock held where supported. */
    default <T> T withStudentLock(long userId, Function<IScanLogRepository, T> action) {
        return action.apply(this);
    }

    /** Inserts the log and returns a copy that carries the generated id. */
    ScanLog save(ScanLog log);

    Optional<ScanLog> findLastScan(long userId);

    Optional<ScanLog> findLastScanInGroup(long userId, boolean breakfast);

    /** True if the student already has an IN scan for this meal on this mess date. */
    boolean hasEntry(long userId, MealType mealType, LocalDate scanDate);
}
