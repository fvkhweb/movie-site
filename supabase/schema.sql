-- Синхронизация избранного «Что посмотреть?».
-- Выполнить один раз: Supabase → SQL Editor → New query → вставить → Run.

-- Одна строка на пару устройств. В payload лежит карта избранного:
--   {"v":1,"m":{"12345":[1764300000000,1],"67890":[1764300000001,0]}}
-- где ключ — id фильма, [метка времени в мс, 1 = в избранном / 0 = удалён].
create table if not exists public.sync (
    code       text primary key,
    payload    jsonb not null default '{"v":1,"m":{}}'::jsonb,
    updated_at timestamptz not null default now(),
    -- 10 символов из алфавита без похожих букв: ~50 бит энтропии,
    -- перебрать код через API нереально.
    constraint sync_code_format check (code ~ '^[A-Z0-9]{10}$'),
    constraint sync_payload_size check (pg_column_size(payload) < 100000)
);

alter table public.sync enable row level security;

-- Прямой доступ к таблице закрыт для всех: читать и писать можно только
-- через функцию ниже, иначе любой с anon-ключом выкачал бы все списки.
revoke all on table public.sync from anon, authenticated;

create or replace function public.sync_favorites(p_code text, p_map jsonb default '{}'::jsonb)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_cur    jsonb;
    v_merged jsonb;
begin
    if p_code is null or p_code !~ '^[A-Z0-9]{10}$' then
        raise exception 'bad code';
    end if;

    if p_map is null then
        p_map := '{}'::jsonb;
    end if;

    if pg_column_size(p_map) > 100000 then
        raise exception 'payload too large';
    end if;

    insert into public.sync(code) values (p_code)
    on conflict (code) do nothing;

    -- Блокировка строки: два устройства не перетрут друг друга.
    select coalesce(payload->'m', '{}'::jsonb) into v_cur
      from public.sync where code = p_code
       for update;

    -- Слияние по каждому фильму: побеждает запись с большей меткой времени.
    select coalesce(jsonb_object_agg(key, value), '{}'::jsonb) into v_merged
      from (
            select distinct on (key) key, value
              from (
                    select key, value from jsonb_each(v_cur)
                    union all
                    select key, value from jsonb_each(p_map)
                   ) u
             order by key, (value->>0)::bigint desc
           ) d;

    update public.sync
       set payload = jsonb_build_object('v', 1, 'm', v_merged),
           updated_at = now()
     where code = p_code;

    return jsonb_build_object('v', 1, 'm', v_merged);
end;
$$;

revoke all on function public.sync_favorites(text, jsonb) from public;
grant execute on function public.sync_favorites(text, jsonb) to anon, authenticated;
