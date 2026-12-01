\set ON_ERROR_STOP on
BEGIN READ ONLY;
DO $check$
DECLARE
    first_page bigint[];
BEGIN
    IF current_database() <> 'qaryati_perf_final_20261201'
       OR current_user <> 'qaryati_perf_final_runner' THEN
        RAISE EXCEPTION 'Wrong performance target';
    END IF;

    SELECT array_agg(id ORDER BY id) INTO first_page FROM (
        SELECT id FROM public.villages
        WHERE governorate_id = 1 AND archived_at IS NULL
          AND (name_ar LIKE '%needle%' ESCAPE '!' OR lower(name_en) LIKE '%needle%' ESCAPE '!')
        ORDER BY id LIMIT 20
    ) AS page;
    IF first_page IS DISTINCT FROM ARRAY(SELECT generate_series(200, 4000, 200)::bigint) THEN
        RAISE EXCEPTION 'Search page changed';
    END IF;

    IF (SELECT count(*) FROM public.villages
        WHERE governorate_id = 1 AND archived_at IS NULL
          AND (name_ar LIKE '%needle%' ESCAPE '!' OR lower(name_en) LIKE '%needle%' ESCAPE '!')) <> 250
       OR (SELECT count(*) FROM public.villages WHERE governorate_id = 1
           AND archived_at IS NULL AND name_ar LIKE '%!_00001' ESCAPE '!') <> 1
       OR EXISTS (SELECT FROM public.villages WHERE governorate_id = 1
                  AND archived_at IS NULL AND name_ar LIKE '%!%%' ESCAPE '!') THEN
        RAISE EXCEPTION 'Search count or literal wildcard behavior changed';
    END IF;
END $check$;
ROLLBACK;
