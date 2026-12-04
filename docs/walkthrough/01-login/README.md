# Login and profiles

Open the login screen and show the Student, Staff and Admin sign-in choices. Students can register. Each role can open Profile to change its own password and preferences.

- [Spring Security role gates](../../../src/main/java/com/giki/mess/campus/web/Security.java)
- [Shared authentication and login history](../../../src/main/java/com/giki/mess/campus/login/IntegratedAccounts.java)
- [Student registration](../../../src/main/java/com/giki/mess/campus/login/StudentRegistration.java)
- [Password change and recovery](../../../src/main/java/com/giki/mess/campus/login/PasswordRecovery.java)
- [Profile settings](../../../src/main/java/com/giki/mess/campus/login/AccountProfile.java)
- [Account rules and authentication service](../../../digital-mess/src/main/java/com/mess/service/)

Database tables include `users`, `campus_login_history`, and `campus_profile_settings`. Show account role and successful login history during the demo.
