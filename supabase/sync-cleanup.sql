-- Автоматическая очистка «мёртвых» кодов синхронизации.
--
-- Выполнить один раз в Supabase → SQL Editor.
-- Удаляются только коды, которые одновременно:
--   1) не синхронизировались 45 дней (updated_at);
--   2) не содержат ни одного активного значения в payload->'m'
--      (ни избранного, ни просмотренного).
--
-- Коды с активным избранным или просмотренным не удаляются, даже если
-- устройство давно не заходило. Записи w:<id> считаются активностью.

create extension if not exists pg_cron;

create index if not exists sync_updated_at_idx
  on public.sync (updated_at);

create or replace function public.prune_dead_sync_codes(p_days int default 45)
returns integer
language plpgsql
set search_path = public
as $$
declare
  v_deleted integer;
begin
  if p_days is null or p_days < 1 then
    raise exception 'p_days must be positive';
  end if;

  delete from public.sync s
  where s.updated_at < now() - make_interval(days => p_days)
    and not exists (
      select 1
      from jsonb_each(coalesce(s.payload->'m', '{}'::jsonb)) e
      where coalesce(e.value->>1, '') = '1'
    );

  get diagnostics v_deleted = row_count;
  return v_deleted;
end;
$$;

-- Функция не нужна клиентам: её запускает только cron от имени postgres.
revoke all on function public.prune_dead_sync_codes(int) from public;
revoke all on function public.prune_dead_sync_codes(int) from anon, authenticated;

-- Ежедневно в 04:15 UTC. pg_cron использует UTC.
select cron.schedule(
  'prune-dead-sync-codes',
  '15 4 * * *',
  $$select public.prune_dead_sync_codes(45)$$
);

-- Проверка без удаления:
-- select code, updated_at, payload
-- from public.sync s
-- where s.updated_at < now() - interval '45 days'
--   and not exists (
--     select 1
--     from jsonb_each(coalesce(s.payload->'m', '{}'::jsonb)) e
--     where coalesce(e.value->>1, '') = '1'
--   )
-- order by updated_at;

-- Отключить очистку:
-- select cron.unschedule('prune-dead-sync-codes');
-- drop function if exists public.prune_dead_sync_codes(int);
