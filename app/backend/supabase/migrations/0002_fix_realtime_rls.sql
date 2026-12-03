-- Fix Realtime private channel RLS evaluation:
-- `public.jam_members` and `public.jam_nameplates` deny all direct access from `authenticated`,
-- so the `realtime.messages` policies must check membership via a SECURITY DEFINER helper.

create or replace function public.is_active_jam_member(p_topic text)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select p_topic like 'jam:%'
       and exists (
           select 1
           from public.jam_members m
           join public.jam_nameplates n on n.nameplate = m.nameplate
           where m.nameplate = split_part(p_topic, ':', 2)
             and m.uid = auth.uid()
             and not n.closed
             and n.expires_at > now()
       );
$$;

revoke all on function public.is_active_jam_member(text) from public, anon;
grant execute on function public.is_active_jam_member(text) to authenticated;

drop policy if exists "gx_jam_realtime_select" on realtime.messages;
create policy "gx_jam_realtime_select"
on realtime.messages
for select
to authenticated
using (public.is_active_jam_member(realtime.topic()));

drop policy if exists "gx_jam_realtime_insert" on realtime.messages;
create policy "gx_jam_realtime_insert"
on realtime.messages
for insert
to authenticated
with check (public.is_active_jam_member(realtime.topic()));
