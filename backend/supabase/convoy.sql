-- Extension facultative après schema.sql. Un code aléatoire par groupe, aucun trajet.
create table if not exists public.convoy_notes (
  seq bigint generated always as identity primary key,
  room uuid not null,
  sender uuid not null,
  kind text not null check (kind in ('JOIN','BREAK','WAIT','CATCH_UP','ARRIVED','LEAVE')),
  created_at timestamptz not null default now()
);
create index if not exists convoy_room_idx on public.convoy_notes(room, seq desc);
create index if not exists convoy_time_idx on public.convoy_notes(created_at);
alter table public.convoy_notes enable row level security;
revoke all on public.convoy_notes from public, anon, authenticated;

create or replace function public.convoy_messages(p_room uuid, p_member uuid, p_signal text default null)
returns table(author text, signal text, sent_at timestamptz)
language plpgsql security definer set search_path = '' as $$
begin
  if p_room is null or p_member is null then raise exception 'missing_code'; end if;
  if p_signal is not null then
    perform public.check_ip_rate('convoy', 60, interval '1 minute');
    delete from public.convoy_notes where created_at < now() - interval '6 hours';
    insert into public.convoy_notes(room, sender, kind) values(p_room, p_member, p_signal);
  end if;
  return query select case when n.sender = p_member then 'Moi' else left(n.sender::text, 5) end,
    n.kind, n.created_at from public.convoy_notes n
    where n.room = p_room and n.created_at > now() - interval '6 hours'
    order by n.seq desc limit 20;
end $$;
revoke all on function public.convoy_messages(uuid, uuid, text) from public;
grant execute on function public.convoy_messages(uuid, uuid, text) to anon;
