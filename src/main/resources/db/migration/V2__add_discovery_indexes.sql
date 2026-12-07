-- Indexes supporting Phase 4 public event discovery queries:
-- 1. Functional index on LOWER(venues.city) for case-insensitive city filtering in EXISTS subqueries and venue lookups.
-- 2. Composite index on shows(event_id, status, starts_at) for correlated EXISTS show filters, batch next-show MIN(starts_at), and ordered public show lookups.
CREATE INDEX IF NOT EXISTS idx_venues_city_lower ON venues (LOWER(city));
CREATE INDEX IF NOT EXISTS idx_shows_event_status_starts ON shows (event_id, status, starts_at);
