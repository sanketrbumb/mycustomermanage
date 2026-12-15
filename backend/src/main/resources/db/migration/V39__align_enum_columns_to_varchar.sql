-- V39: Align remaining V1 PostgreSQL enum columns with JPA @Enumerated(EnumType.STRING) VARCHAR mappings.

ALTER TABLE public.users
    ALTER COLUMN role DROP DEFAULT;
ALTER TABLE public.users
    ALTER COLUMN role TYPE VARCHAR(20) USING role::text;
ALTER TABLE public.users
    ALTER COLUMN role SET DEFAULT 'STAFF';

ALTER TABLE public.invoices
    ALTER COLUMN status DROP DEFAULT;
ALTER TABLE public.invoices
    ALTER COLUMN status TYPE VARCHAR(20) USING status::text;
ALTER TABLE public.invoices
    ALTER COLUMN status SET DEFAULT 'DRAFT';

ALTER TABLE public.resource_schedules
    ALTER COLUMN day_of_week TYPE VARCHAR(15) USING day_of_week::text;
