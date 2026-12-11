-- Лайки и уникальные просмотры подборок — одним файлом.
-- Выполнить один раз: Supabase → SQL Editor → вставить → Run.
-- Повторный запуск безопасен.

-- ── Лайки ────────────────────────────────────────────────────────────────
create table if not exists public.uc_likes (
    collection_id uuid not null references public.uc_collections(id) on delete cascade,
    device_id     text not null check (char_length(device_id) between 8 and 64),
    created_at    timestamptz not null default now(),
    primary key (collection_id, device_id)
);

alter table public.uc_likes enable row level security;
revoke all on table public.uc_likes from anon, authenticated;

create or replace function public.uc_like(p_collection uuid, p_device text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_count int;
begin
    if p_device is null or char_length(p_device) < 8 then
        raise exception 'bad device';
    end if;

    insert into public.uc_likes(collection_id, device_id)
    values (p_collection, p_device)
    on conflict (collection_id, device_id) do nothing;

    select count(*)::int into v_count
      from public.uc_likes
     where collection_id = p_collection;

    return v_count;
end;
$$;

create or replace function public.uc_unlike(p_collection uuid, p_device text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_count int;
begin
    delete from public.uc_likes
     where collection_id = p_collection
       and device_id = p_device;

    select count(*)::int into v_count
      from public.uc_likes
     where collection_id = p_collection;

    return v_count;
end;
$$;

revoke all on function public.uc_like(uuid, text) from public;
revoke all on function public.uc_unlike(uuid, text) from public;
grant execute on function public.uc_like(uuid, text) to anon, authenticated;
grant execute on function public.uc_unlike(uuid, text) to anon, authenticated;

-- ── Уникальные просмотры ─────────────────────────────────────────────────
create table if not exists public.uc_views (
    collection_id uuid not null references public.uc_collections(id) on delete cascade,
    device_id     text not null check (char_length(device_id) between 8 and 64),
    created_at    timestamptz not null default now(),
    primary key (collection_id, device_id)
);

alter table public.uc_views enable row level security;
revoke all on table public.uc_views from anon, authenticated;

create or replace function public.uc_view(p_collection uuid, p_device text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_count int;
begin
    if p_device is null or char_length(p_device) < 8 then
        raise exception 'bad device';
    end if;

    insert into public.uc_views(collection_id, device_id)
    values (p_collection, p_device)
    on conflict (collection_id, device_id) do nothing;

    select count(*)::int into v_count
      from public.uc_views
     where collection_id = p_collection;

    return v_count;
end;
$$;

revoke all on function public.uc_view(uuid, text) from public;
grant execute on function public.uc_view(uuid, text) to anon, authenticated;

-- ── Лента с обоими счётчиками ────────────────────────────────────────────
drop function if exists public.uc_feed(int, int);

create or replace function public.uc_feed(p_limit int default 30, p_offset int default 0)
returns table (
    id          uuid,
    title       text,
    description text,
    movie_ids   bigint[],
    author_name text,
    likes       int,
    views       int,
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
           (select count(*)::int from public.uc_likes l where l.collection_id = c.id) as likes,
           (select count(*)::int from public.uc_views v where v.collection_id = c.id) as views,
           c.updated_at
      from public.uc_collections c
      join public.uc_authors a on a.id = c.author_id
     where c.is_public
       and not c.is_hidden
     order by c.updated_at desc
     limit least(greatest(coalesce(p_limit, 30), 1), 100)
    offset greatest(coalesce(p_offset, 0), 0);
$$;

revoke all on function public.uc_feed(int, int) from public;
grant execute on function public.uc_feed(int, int) to anon, authenticated;
