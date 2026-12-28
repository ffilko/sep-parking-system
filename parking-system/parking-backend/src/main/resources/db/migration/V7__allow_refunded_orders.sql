-- On a fresh database Hibernate creates both tables with all statuses.
ALTER TABLE IF EXISTS parking_orders ADD COLUMN refund_after timestamp(6) with time zone;

ALTER TABLE IF EXISTS parking_orders DROP CONSTRAINT IF EXISTS parking_orders_status_check;
ALTER TABLE IF EXISTS parking_orders ADD CONSTRAINT parking_orders_status_check
    CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'PAYMENT_FAILED', 'REFUND_PENDING', 'REFUNDED'));

ALTER TABLE IF EXISTS parking_order_status_changes DROP CONSTRAINT IF EXISTS parking_order_status_changes_status_check;
ALTER TABLE IF EXISTS parking_order_status_changes ADD CONSTRAINT parking_order_status_changes_status_check
    CHECK (status IN ('PENDING_PAYMENT', 'PAID', 'PAYMENT_FAILED', 'REFUND_PENDING', 'REFUNDED'));
