# Attendance and Mess In / Out

Explain the two student controls. Breakfast resets daily, and the switch operates 7–9 a.m. Pakistan time. Lunch & Dinner can be switched IN from 8 p.m. to 10 a.m. and stays IN until switched OUT. Staff use a separate terminal scan and roster.

- [Student attendance, roster and shared entry point](../../../src/main/java/com/giki/mess/campus/attendance/IntegratedAttendance.java)
- [Terminal scan decisions and Java locking](../../../digital-mess/src/main/java/com/mess/service/AttendanceTracker.java)
- [Reader Adapter](../../../digital-mess/src/main/java/com/mess/adapter/)
- [Integration tests](../../../src/test/java/com/giki/mess/campus/IntegratedMessTest.java)

The portal obtains a PostgreSQL user-row lock before updating status. The database also restricts students to one open Lunch & Dinner enrollment. The database demo shows `scan_logs` and `campus_lunch_dinner`.
