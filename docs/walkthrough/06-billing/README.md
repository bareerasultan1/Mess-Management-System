# Billing and payments

Admin can view daily charges per student. Students can preview weekly meal charges and download or simulate payment for finalized monthly bills. Staff have no billing screen.

- [Campus billing integration and month close](../../../src/main/java/com/giki/mess/campus/billing/IntegratedBilling.java)
- [Billing domain and tariff Strategy](../../../billing-payment/src/main/java/com/giki/mess/billing/)
- [Gateway Factory and payment reconciliation](../../../billing-payment/src/main/java/com/giki/mess/payment/)

Show `campus_billing_student` as the registration link and `bills` as the stored monthly invoice. Money is stored in paisa. The demo payment gateway is a simulator.
