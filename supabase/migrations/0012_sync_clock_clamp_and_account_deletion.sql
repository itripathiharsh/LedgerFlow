-- Sync hardening from audit report 10. Safe to run repeatedly. Apply after 0011.
--
-- NEEDS-OWNER-ACTION: this file is only a reference until it is run in the live project's SQL editor
-- (the repository never contacts the live project). The app works without it, with the weaknesses
-- described below.
--
--   S-01  A phone whose clock is ahead used to stamp edits in the future. Because the stale-edit check
--         below trusts client_updated_at, that edit then beat every real edit made on other phones, and
--         the server silently dropped theirs. client_updated_at is now never later than the server's own
--         clock, and rows already poisoned by a future time are treated as "now" when compared.
--   S-10  delete_my_account(): in-app account deletion (Google Play requires it for apps that create
--         accounts). Removes every row of the caller and then the auth user.
--
-- Not changed here, on purpose:
--   S-02  A row the cloud refuses (id clash with another user's row, CHECK violation) is isolated by the
--         app, which halves a failed batch until the offending row is alone. That needs no server change;
--         the primary key stays `id` because the starter-row id mapping and RLS already rely on it.

create or replace function public.ledgerflow_sync_stamp()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
declare
  server_now timestamptz := clock_timestamp();
  stored_edit timestamptz;
begin
  -- An edit cannot have been made in the future.
  if new.client_updated_at is not null and new.client_updated_at > server_now then
    new.client_updated_at := server_now;
  end if;

  if tg_op = 'UPDATE' and new.client_updated_at is not null and old.client_updated_at is not null then
    -- A stored time that is already in the future (written before this migration) counts as now.
    stored_edit := least(old.client_updated_at, server_now);
    if new.client_updated_at < stored_edit then
      return null; -- stale edit: keep the newer row
    end if;
  end if;

  new.server_updated_at := server_now;
  return new;
end;
$$;

-- Pull rows poisoned by a future time back to now, so they stop out-ranking real edits. The no-op
-- assignment is enough: the trigger above clamps the value and restamps server_updated_at, so every
-- phone reads the corrected row on its next pull.
do $$
declare
  t text;
begin
  foreach t in array array['accounts', 'categories', 'transactions', 'budgets', 'planned_payments', 'holdings', 'magic_rules']
  loop
    execute format(
      'update public.%I set client_updated_at = client_updated_at where client_updated_at > clock_timestamp()', t);
  end loop;
end;
$$;

-- In-app account deletion. SECURITY DEFINER because deleting from auth.users needs more than the caller
-- holds; it can only ever act on auth.uid(). The core tables cascade from auth.users; the explicit
-- deletes cover the 0005 tables, which have no foreign key to it.
create or replace function public.delete_my_account()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  uid uuid := auth.uid();
  t text;
begin
  if uid is null then
    raise exception 'not signed in' using errcode = '28000';
  end if;
  -- Tables from 0005 may not exist on every project, and have no foreign key to auth.users.
  foreach t in array array['shopping_items', 'shopping_lists', 'savings_goals', 'debts']
  loop
    if to_regclass('public.' || t) is not null then
      execute format('delete from public.%I where user_id = $1', t) using uid;
    end if;
  end loop;
  -- profiles and the seven synced tables are removed by their on-delete-cascade foreign keys.
  delete from auth.users where id = uid;
end;
$$;

revoke all on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated;

notify pgrst, 'reload schema';
