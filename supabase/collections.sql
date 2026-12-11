-- Пользовательские подборки и связка с Яндекс ID.
-- Выполнить один раз: Supabase → SQL Editor → New query → вставить → Run.
-- Файл идемпотентный: повторный запуск ничего не ломает.
--
-- Идентичность: у человека уже есть код синхронизации избранного (10 символов).
-- Автор подборок выводится из того же кода, но в базу уходит не код, а
-- отдельный секрет автора (клиент считает его из кода). Сервер хранит md5,
-- поэтому дампа таблицы недостаточно, чтобы подделывать публикации.
-- Яндекс (необязательный вход) нужен только чтобы вернуть код на новом
-- устройстве — второго кода пользователю запоминать не нужно.

-- ── Авторы ────────────────────────────────────────────────────────────────
create table if not exists public.uc_authors (
    id           uuid primary key default gen_random_uuid(),
    key_hash     text not null unique,
    display_name text not null default 'Автор' check (char_length(display_name) between 1 and 40),
    created_at   timestamptz not null default now(),
    updated_at   timestamptz not null default now()
);

-- ── Подборки ──────────────────────────────────────────────────────────────
create table if not exists public.uc_collections (
    id          uuid primary key default gen_random_uuid(),
    author_id   uuid not null references public.uc_authors(id) on delete cascade,
    -- id подборки на устройстве: по нему публикация обновляется, а не дублируется
    local_id    text not null check (char_length(local_id) between 1 and 64),
    title       text not null check (char_length(title) between 1 and 60),
    description text not null default '' check (char_length(description) <= 300),
    movie_ids   bigint[] not null default '{}',
    is_public   boolean not null default true,
    -- ручное скрытие: ставится из SQL Editor, если подборка нарушает правила
    is_hidden   boolean not null default false,
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now(),
    unique (author_id, local_id),
    constraint uc_movies_limit check (
        array_length(movie_ids, 1) is null or array_length(movie_ids, 1) <= 100
    )
);

create index if not exists uc_collections_feed_idx
    on public.uc_collections (updated_at desc)
    where is_public and not is_hidden;

-- ── Яндекс: одна строка на аккаунт, хранит только его код синхронизации ──
create table if not exists public.ya_accounts (
    yandex_id    text primary key,
    sync_code    text not null check (sync_code ~ '^[A-Z0-9]{10}$'),
    display_name text,
    avatar_url   text,
    created_at   timestamptz not null default now(),
    updated_at   timestamptz not null default now()
);

-- Прямой доступ с клиента закрыт: писать и читать можно только через
-- функции ниже и Edge Function, которые работают с service_role.
alter table public.uc_authors     enable row level security;
alter table public.uc_collections enable row level security;
alter table public.ya_accounts    enable row level security;

revoke all on table public.uc_authors     from anon, authenticated;
revoke all on table public.uc_collections from anon, authenticated;
revoke all on table public.ya_accounts    from anon, authenticated;

-- ── Публикация и снятие ───────────────────────────────────────────────────
create or replace function public.uc_publish(
    p_key         text,
    p_author_name text,
    p_local_id    text,
    p_title       text,
    p_description text,
    p_movie_ids   bigint[]
) returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
    v_hash   text;
    v_author uuid;
    v_id     uuid;
begin
    if p_key is null or char_length(p_key) < 24 then
        raise exception 'bad key';
    end if;
    if p_title is null or char_length(btrim(p_title)) = 0 then
        raise exception 'empty title';
    end if;
    if char_length(btrim(p_title)) > 60 then
        raise exception 'title too long';
    end if;
    if char_length(coalesce(p_description, '')) > 300 then
        raise exception 'description too long';
    end if;
    if array_length(p_movie_ids, 1) > 100 then
        raise exception 'too many movies';
    end if;

    v_hash := md5(p_key);

    insert into public.uc_authors(key_hash, display_name)
    values (v_hash, left(btrim(coalesce(nullif(p_author_name, ''), 'Автор')), 40))
    on conflict (key_hash) do update
        set display_name = excluded.display_name,
            updated_at   = now()
    returning id into v_author;

    insert into public.uc_collections(author_id, local_id, title, description, movie_ids, is_public, updated_at)
    values (v_author, p_local_id, btrim(p_title), coalesce(p_description, ''),
            coalesce(p_movie_ids, '{}'), true, now())
    on conflict (author_id, local_id) do update
        set title       = excluded.title,
            description = excluded.description,
            movie_ids   = excluded.movie_ids,
            is_public   = true,
            updated_at  = now()
    returning id into v_id;

    return v_id;
end;
$$;

create or replace function public.uc_unpublish(p_key text, p_local_id text)
returns void
language plpgsql
security definer
set search_path = public
as $$
begin
    if p_key is null or char_length(p_key) < 24 then
        raise exception 'bad key';
    end if;

    delete from public.uc_collections c
     using public.uc_authors a
     where a.id = c.author_id
       and a.key_hash = md5(p_key)
       and c.local_id = p_local_id;
end;
$$;

-- ── Что человек опубликовал (для восстановления на новом устройстве) ──────
create or replace function public.uc_mine(p_key text)
returns table (
    id          uuid,
    local_id    text,
    title       text,
    description text,
    movie_ids   bigint[],
    updated_at  timestamptz
)
language plpgsql
security definer
set search_path = public
as $$
begin
    if p_key is null or char_length(p_key) < 24 then
        raise exception 'bad key';
    end if;

    return query
        select c.id, c.local_id, c.title, c.description, c.movie_ids, c.updated_at
          from public.uc_collections c
          join public.uc_authors a on a.id = c.author_id
         where a.key_hash = md5(p_key)
         order by c.updated_at desc;
end;
$$;

-- ── Лента опубликованных подборок ─────────────────────────────────────────
create or replace function public.uc_feed(p_limit int default 30, p_offset int default 0)
returns table (
    id          uuid,
    title       text,
    description text,
    movie_ids   bigint[],
    author_name text,
    updated_at  timestamptz
)
language sql
security definer
set search_path = public
as $$
    select c.id,
           c.title,
           c.description,
           c.movie_ids,
           a.display_name as author_name,
           c.updated_at
      from public.uc_collections c
      join public.uc_authors a on a.id = c.author_id
     where c.is_public
       and not c.is_hidden
     order by c.updated_at desc
     limit least(greatest(coalesce(p_limit, 30), 1), 100)
    offset greatest(coalesce(p_offset, 0), 0);
$$;

-- ── Слияние двух кодов синхронизации (вход через Яндекс на втором устройстве) ──
-- Побеждает свежая метка по каждому фильму, результат остаётся в p_target,
-- исходный код удаляется. Возвращает объединённую карту для p_target.
create or replace function public.sync_merge(p_source text, p_target text)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_src    jsonb;
    v_dst    jsonb;
    v_merged jsonb;
begin
    if p_source is null or p_target is null
       or p_source !~ '^[A-Z0-9]{10}$' or p_target !~ '^[A-Z0-9]{10}$' then
        raise exception 'bad code';
    end if;

    if p_source = p_target then
        select coalesce(payload->'m', '{}'::jsonb) into v_merged
          from public.sync where code = p_target;
        return jsonb_build_object('v', 1, 'm', coalesce(v_merged, '{}'::jsonb));
    end if;

    insert into public.sync(code) values (p_target)
    on conflict (code) do nothing;

    select coalesce(payload->'m', '{}'::jsonb) into v_dst
      from public.sync where code = p_target
       for update;

    select coalesce(payload->'m', '{}'::jsonb) into v_src
      from public.sync where code = p_source
       for update;
    v_src := coalesce(v_src, '{}'::jsonb);

    select coalesce(jsonb_object_agg(key, value), '{}'::jsonb) into v_merged
      from (
            select distinct on (key) key, value
              from (
                    select key, value from jsonb_each(v_dst)
                    union all
                    select key, value from jsonb_each(v_src)
                   ) u
             order by key, (value->>0)::bigint desc
           ) d;

    update public.sync
       set payload = jsonb_build_object('v', 1, 'm', v_merged),
           updated_at = now()
     where code = p_target;

    delete from public.sync where code = p_source;

    return jsonb_build_object('v', 1, 'm', v_merged);
end;
$$;

revoke all on function public.uc_publish(text, text, text, text, text, bigint[]) from public;
revoke all on function public.uc_unpublish(text, text) from public;
revoke all on function public.uc_mine(text) from public;
revoke all on function public.uc_feed(int, int) from public;
revoke all on function public.sync_merge(text, text) from public;

grant execute on function public.uc_publish(text, text, text, text, text, bigint[]) to anon, authenticated;
grant execute on function public.uc_unpublish(text, text) to anon, authenticated;
grant execute on function public.uc_mine(text) to anon, authenticated;
grant execute on function public.uc_feed(int, int) to anon, authenticated;
grant execute on function public.sync_merge(text, text) to anon, authenticated;
