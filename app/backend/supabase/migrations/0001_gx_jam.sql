-- GX Jam E2EE Watch-Together Schema & RLS
-- Server stores ONLY ephemeral routing state (nameplates, member uids, rate limits, mailboxes, encrypted invites).
-- No display names, file names, chat messages, or playback history are ever stored.

create extension if not exists pgcrypto;
create extension if not exists pg_cron;

create table if not exists public.jam_nameplates (
    nameplate text primary key,
    host_uid uuid not null,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    failures int not null default 0,
    joins int not null default 0,
    closed boolean not null default false
);

create index if not exists idx_jam_nameplates_expires_at on public.jam_nameplates (expires_at);

create table if not exists public.jam_members (
    nameplate text not null references public.jam_nameplates(nameplate) on delete cascade,
    uid uuid not null,
    joined_at timestamptz not null default now(),
    primary key (nameplate, uid)
);

create table if not exists public.mailboxes (
    mailbox_id text primary key,
    owner_uid uuid not null,
    ed_pub text not null,
    fcm_token text not null,
    updated_at timestamptz not null default now()
);

create table if not exists public.invites (
    id uuid primary key default gen_random_uuid(),
    to_mailbox text not null references public.mailboxes(mailbox_id) on delete cascade,
    ciphertext text not null,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null
);

create index if not exists idx_invites_expires_at on public.invites (expires_at);

create table if not exists public.jam_rate_limits (
    uid uuid not null,
    action text not null,
    window_start timestamptz not null,
    count int not null default 1,
    primary key (uid, action, window_start)
);

-- RLS: Deny-all for anon and authenticated clients. Access is strictly through Edge Functions using service_role.
alter table public.jam_nameplates enable row level security;
alter table public.jam_members enable row level security;
alter table public.mailboxes enable row level security;
alter table public.invites enable row level security;
alter table public.jam_rate_limits enable row level security;

revoke all on table public.jam_nameplates from anon, authenticated;
revoke all on table public.jam_members from anon, authenticated;
revoke all on table public.mailboxes from anon, authenticated;
revoke all on table public.invites from anon, authenticated;
revoke all on table public.jam_rate_limits from anon, authenticated;

-- Atomic per-minute rate limiter (service_role only)
create or replace function public.consume_rate_limit(
    p_uid uuid,
    p_action text,
    p_max int
) returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_window timestamptz := date_trunc('minute', now());
    v_count int;
begin
    insert into public.jam_rate_limits (uid, action, window_start, count)
    values (p_uid, p_action, v_window, 1)
    on conflict (uid, action, window_start)
    do update set count = public.jam_rate_limits.count + 1
    returning count into v_count;

    return v_count <= p_max;
end;
$$;

revoke all on function public.consume_rate_limit(uuid, text, int) from public, anon, authenticated;
grant execute on function public.consume_rate_limit(uuid, text, int) to service_role;

-- Atomic failure reporter (closes nameplate after 3 SPAKE2 confirmation failures)
create or replace function public.report_jam_failure(
    p_nameplate text,
    p_uid uuid
) returns table (failures int, closed boolean)
language plpgsql
security definer
set search_path = public
as $$
begin
    if not exists (
        select 1 from public.jam_members m
        where m.nameplate = p_nameplate and m.uid = p_uid
    ) then
        raise exception 'Not a member of nameplate';
    end if;

    return query
    update public.jam_nameplates n
    set failures = n.failures + 1,
        closed = (n.failures + 1 >= 3) or n.closed
    where n.nameplate = p_nameplate
    returning n.failures, n.closed;
end;
$$;

revoke all on function public.report_jam_failure(text, uuid) from public, anon, authenticated;
grant execute on function public.report_jam_failure(text, uuid) to service_role;

-- Supabase Realtime private channel authorization: jam:<nameplate>
-- RLS is already enabled on realtime.messages by Supabase (table is owned by supabase_realtime_admin).

drop policy if exists "gx_jam_realtime_select" on realtime.messages;
create policy "gx_jam_realtime_select"
on realtime.messages
for select
to authenticated
using (
    realtime.topic() like 'jam:%'
    and exists (
        select 1
        from public.jam_members m
        join public.jam_nameplates n on n.nameplate = m.nameplate
        where m.nameplate = split_part(realtime.topic(), ':', 2)
          and m.uid = auth.uid()
          and not n.closed
          and n.expires_at > now()
    )
);

drop policy if exists "gx_jam_realtime_insert" on realtime.messages;
create policy "gx_jam_realtime_insert"
on realtime.messages
for insert
to authenticated
with check (
    realtime.topic() like 'jam:%'
    and exists (
        select 1
        from public.jam_members m
        join public.jam_nameplates n on n.nameplate = m.nameplate
        where m.nameplate = split_part(realtime.topic(), ':', 2)
          and m.uid = auth.uid()
          and not n.closed
          and n.expires_at > now()
    )
);

-- Periodic purge every minute via pg_cron
select cron.unschedule('gx-jam-purge')
where exists (select 1 from cron.job where jobname = 'gx-jam-purge');

select cron.schedule(
    'gx-jam-purge',
    '* * * * *',
    $$
    delete from public.jam_nameplates where expires_at < now();
    delete from public.invites where expires_at < now();
    delete from public.jam_rate_limits where window_start < now() - interval '5 minutes';
    $$
);
