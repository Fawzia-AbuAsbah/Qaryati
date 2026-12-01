CREATE EXTENSION IF NOT EXISTS pg_trgm WITH SCHEMA public;

-- Match both branches of VillageService's literal substring predicate.
CREATE INDEX ix_villages_active_name_ar_trgm
    ON public.villages USING gin (name_ar public.gin_trgm_ops)
    WHERE archived_at IS NULL;

CREATE INDEX ix_villages_active_name_en_lower_trgm
    ON public.villages USING gin (lower(name_en) public.gin_trgm_ops)
    WHERE archived_at IS NULL;
