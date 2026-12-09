ALTER TABLE show_ticket_types
    ADD COLUMN IF NOT EXISTS is_active BOOLEAN NOT NULL DEFAULT TRUE;

CREATE UNIQUE INDEX IF NOT EXISTS uq_show_ticket_name_lower
    ON show_ticket_types (show_id, LOWER(ticket_name));
