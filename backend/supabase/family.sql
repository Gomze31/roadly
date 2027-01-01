-- Après schema.sql. Les codes de lecture et d’écriture sont distincts.
create table if not exists public.family_latest (
    room uuid primary key, owner_token uuid not null,
    lat double precision not null, lon double precision not null, eta bigint not null,
    changed timestamptz not null default now()
);
alter table public.family_latest enable row level security;
revoke all on public.family_latest from public, anon, authenticated;

create or replace function public.family_position(p_room uuid, p_owner uuid default null,
    p_lat double precision default null, p_lon double precision default null, p_eta bigint default null)
returns table(latitude double precision, longitude double precision, eta_ms bigint, sent_at timestamptz)
language plpgsql security definer set search_path = '' as $$
begin
  if p_room is null then raise exception 'missing_code'; end if;
  perform public.check_ip_rate('family', 80, interval '1 minute');
  delete from public.family_latest where changed <= now() - interval '90 seconds';
  if p_owner is not null then
    if p_lat is null and p_lon is null and p_eta is null then
      delete from public.family_latest where room=p_room and owner_token=p_owner;
      return;
    end if;
    if p_lat between -90 and 90 and p_lon between -180 and 180 and p_eta > 0 then
      insert into public.family_latest(room, owner_token, lat, lon, eta)
      values (p_room, p_owner, round(p_lat::numeric,3), round(p_lon::numeric,3), p_eta)
      on conflict (room) do update set lat=excluded.lat, lon=excluded.lon, eta=excluded.eta, changed=now()
      where family_latest.owner_token=excluded.owner_token;
      if not found then raise exception 'invalid_owner'; end if;
    else raise exception 'invalid_position'; end if;
  end if;
  return query select f.lat, f.lon, f.eta, f.changed from public.family_latest f
    where f.room=p_room and f.changed > now() - interval '90 seconds';
end $$;
revoke all on function public.family_position(uuid,uuid,double precision,double precision,bigint) from public;
grant execute on function public.family_position(uuid,uuid,double precision,double precision,bigint) to anon;
-- Activer pg_cron puis programmer aussi la purge en absence de consultation.
-- select cron.schedule('family-purge','* * * * *', $$delete from public.family_latest where changed <= now() - interval '90 seconds'$$);
