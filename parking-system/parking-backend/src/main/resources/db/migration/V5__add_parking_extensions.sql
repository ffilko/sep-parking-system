-- On a fresh database Hibernate creates these tables and columns after Flyway runs.
-- 0 means that the zone does not allow extensions.
ALTER TABLE IF EXISTS parking_zones
    ADD COLUMN max_extensions integer NOT NULL DEFAULT 2;

ALTER TABLE IF EXISTS parking_orders
    ADD COLUMN extended_session_id bigint REFERENCES parking_sessions (id),
    ADD COLUMN previous_expires_at timestamp(6) with time zone;
