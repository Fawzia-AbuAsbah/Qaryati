\set ON_ERROR_STOP on
BEGIN;
DO $guard$
BEGIN
    IF current_database() <> 'qaryati_perf_final_20261201'
       OR current_user <> 'qaryati_perf_final_runner'
       OR (SELECT pg_get_userbyid(datdba) FROM pg_database WHERE datname = current_database()) <> current_user
       OR (SELECT rolsuper FROM pg_roles WHERE rolname = current_user)
       OR (SELECT array_agg(version::text ORDER BY installed_rank) FROM public.flyway_schema_history
           WHERE success) IS DISTINCT FROM ARRAY['1','2','3']
       OR EXISTS (SELECT FROM public.flyway_schema_history WHERE NOT success)
       OR EXISTS (SELECT FROM public.governorates)
       OR EXISTS (SELECT FROM public.villages)
       OR EXISTS (SELECT FROM public.sources)
       OR EXISTS (SELECT FROM public.population_records) THEN
        RAISE EXCEPTION 'Expected the isolated, newly migrated performance target';
    END IF;
END $guard$;
INSERT INTO public.governorates(name_ar)
VALUES ('K6_SYNTHETIC_READ'), ('K6_SYNTHETIC_WRITE');

INSERT INTO public.villages(governorate_id, name_ar, name_en, location_description, status)
SELECT g.id, 'K6_SYNTHETIC_' || lpad(i::text, 5, '0'),
       CASE WHEN i % 200 = 0 THEN 'K6 SYNTHETIC NEEDLE ' ELSE 'K6 SYNTHETIC CONTROL ' END ||
           lpad(i::text, 5, '0'),
       'SYNTHETIC PERFORMANCE TEST DATA ONLY', 'DRAFT'
FROM generate_series(1, 50000) AS i
CROSS JOIN public.governorates AS g
WHERE g.name_ar = 'K6_SYNTHETIC_READ'
ORDER BY i;
COMMIT;
ANALYZE public.villages;
