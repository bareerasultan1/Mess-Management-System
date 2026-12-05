# Notifications

Publish a menu and show the dismissible banner in a separate signed-in session. Each role can enable menu notices and dark mode in Profile. Students can control payment reminders.

- [Profile settings and notification banners](../../../src/main/java/com/giki/mess/campus/login/AccountProfile.java)
- [Delivery workers, reminders and asynchronous queue](../../../src/main/java/com/giki/mess/campus/alerts/)
- [Persistent notification event queue](../../../src/main/java/com/giki/mess/campus/persistence/PostgresOutbox.java)
- [PostgreSQL behavior tests](../../../src/test/java/com/giki/mess/campus/PostgresBehaviorTest.java)

`campus_event` is the event queue. `campus_inbox` remains a backend delivery table for earlier workflows. The portal uses banners and has no Inbox tab.
