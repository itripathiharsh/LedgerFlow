-- Anonymous usage count: how many installs open the app each day.
--
-- Each install sends at most one row a day: a random id made on the phone (not linked to any
-- account, email or record), the app version, the app language and the Android version.
-- Apps can only add a row through record_app_open(); nobody with the public key can read the table.
-- Users can turn this off in Settings > Privacy and security.

create table if not exists public.app_opens (
  install_id   uuid        not null,
  day          date        not null default (now() at time zone 'Asia/Kolkata')::date,
  version_code integer     not null,
  version_name text        not null,
  lang         text        not null,
  sdk          integer     not null,
  first_seen   timestamptz not null default now(),
  primary key (install_id, day)
);

alter table public.app_opens enable row level security;
-- No policies: the anon and authenticated roles cannot select, insert, update or delete directly.
revoke all on public.app_opens from anon, authenticated;

create or replace function public.record_app_open(
  p_install_id uuid,
  p_version_code integer,
  p_version_name text,
  p_lang text,
  p_sdk integer
) returns void
language plpgsql
security definer
set search_path = public
as $$
begin
  if p_install_id is null
     or p_version_code is null or p_version_code < 1 or p_version_code > 100000
     or p_version_name is null or length(p_version_name) > 20
     or p_lang is null or length(p_lang) > 12
     or p_sdk is null or p_sdk < 1 or p_sdk > 100 then
    raise exception 'invalid usage ping';
  end if;
  insert into public.app_opens (install_id, version_code, version_name, lang, sdk)
  values (p_install_id, p_version_code, p_version_name, p_lang, p_sdk)
  on conflict (install_id, day) do nothing;
end;
$$;

revoke all on function public.record_app_open(uuid, integer, text, text, integer) from public;
grant execute on function public.record_app_open(uuid, integer, text, text, integer) to anon, authenticated;

-- For the owner (SQL editor or service role): one row of headline numbers.
create or replace view public.app_usage_summary
with (security_invoker = true) as
select
  count(distinct install_id)                                                         as installs_ever,
  count(distinct install_id) filter (where day = (now() at time zone 'Asia/Kolkata')::date) as active_today,
  count(distinct install_id) filter (where day > (now() at time zone 'Asia/Kolkata')::date - 7)  as active_7_days,
  count(distinct install_id) filter (where day > (now() at time zone 'Asia/Kolkata')::date - 30) as active_30_days
from public.app_opens;

revoke all on public.app_usage_summary from anon, authenticated;
