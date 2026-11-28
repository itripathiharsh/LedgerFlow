-- Reliable multi-device sync. Safe to run repeatedly. Apply after 0001, 0002 and 0010.
--
--   server_updated_at  assigned by the database on every insert and update, so a device can ask for
--                      "everything changed since" without trusting any phone's clock
--   client_updated_at  when the user made the edit; an older edit can no longer overwrite a newer one
--   opening_balance_minor / applied_minor  let every device derive the same balances
--   exclude_from_stats / spending_priority  carry the user's statistics choices
--
-- Without this migration the app still syncs correctly, but downloads every row each time and can
-- only compare upload times when two devices edit the same record.

alter table public.accounts
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp(),
  add column if not exists opening_balance_minor bigint,
  add column if not exists exclude_from_stats boolean not null default false;

alter table public.categories
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp(),
  add column if not exists spending_priority text not null default '';

alter table public.transactions
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp(),
  add column if not exists applied_minor bigint,
  add column if not exists applied_transfer_minor bigint,
  add column if not exists link_type text not null default '',
  add column if not exists link_id text not null default '';

alter table public.budgets
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp();

alter table public.planned_payments
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp(),
  add column if not exists anchor_day integer not null default 0;

alter table public.holdings
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp();

alter table public.magic_rules
  add column if not exists client_updated_at timestamptz,
  add column if not exists server_updated_at timestamptz not null default clock_timestamp();

create or replace function public.ledgerflow_sync_stamp()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
begin
  if tg_op = 'UPDATE'
     and new.client_updated_at is not null
     and old.client_updated_at is not null
     and new.client_updated_at < old.client_updated_at then
    return null; -- stale edit: keep the newer row
  end if;
  new.server_updated_at := clock_timestamp();
  return new;
end;
$$;

do $$
declare
  t text;
begin
  foreach t in array array['accounts', 'categories', 'transactions', 'budgets', 'planned_payments', 'holdings', 'magic_rules']
  loop
    -- Named to run before the updated_at trigger, so a rejected edit changes nothing at all.
    execute format('drop trigger if exists trg_%s_sync_stamp on public.%I', t, t);
    execute format(
      'create trigger trg_%s_sync_stamp before insert or update on public.%I '
      'for each row execute function public.ledgerflow_sync_stamp()', t, t);
    execute format(
      'create index if not exists %s_user_server_updated_idx on public.%I (user_id, server_updated_at, id)', t, t);
  end loop;
end;
$$;

-- Make PostgREST see the new columns immediately.
notify pgrst, 'reload schema';
