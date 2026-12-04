# Menu

Admin or staff upload a CSV with `day,meal,dishes` and select **Upload and publish**. Students and staff can browse daily cards or the Monday–Sunday table. Missing meals reuse the most recent published meal for that weekday.

- [Menu service and CSV validation](../../../src/main/java/com/giki/mess/campus/menu/Menus.java)
- [PostgreSQL menu upsert and weekday selection](../../../src/main/java/com/giki/mess/campus/persistence/MenuRepository.java)
- [Portal routes](../../../src/main/java/com/giki/mess/campus/web/Portal.java)

In PostgreSQL, `campus_menu` shows the published rows by date and meal. Its unique date and meal constraint supports replacing an existing slot on re-upload.
