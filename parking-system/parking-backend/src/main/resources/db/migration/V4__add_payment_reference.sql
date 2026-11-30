ALTER TABLE IF EXISTS parking_orders
    ADD COLUMN payment_reference uuid UNIQUE;
