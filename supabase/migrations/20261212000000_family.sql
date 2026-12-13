-- Mốc 2 · Người nhà. Port of demo/serve.py.
-- Each device signs in anonymously; auth.uid() is the device identity.
-- Tables have RLS on and NO policies: clients can only go through the security-definer RPCs below,
-- which check the link/permission on every read and write.

create table public.settings (
  owner uuid primary key references auth.users on delete cascade,
  goal_ml int not null default 1500 check (goal_ml between 50 and 10000),
  cup_ml int not null default 200 check (cup_ml between 50 and 2000),
  configured boolean not null default false
);

create table public.invites (
  code text primary key check (code ~ '^[0-9]{6}$'),
  owner uuid not null references auth.users on delete cascade,
  expiry bigint not null,
  used boolean not null default false
);

create table public.links (
  id uuid primary key default gen_random_uuid(),
  owner uuid not null references auth.users on delete cascade,
  viewer uuid not null references auth.users on delete cascade,
  contact text not null check (length(contact) between 1 and 40),
  alias text not null check (length(alias) between 1 and 40),
  state text not null check (state in ('pending','active','expired','declined','revoked')),
  requested bigint not null,
  expiry bigint not null,
  accepted bigint,
  can_set_goal boolean not null default false
);
create index on public.links (owner, state);
create index on public.links (viewer);

create table public.attempts (actor uuid not null, at bigint not null);

create table public.water (
  owner uuid not null references auth.users on delete cascade,
  id uuid not null,
  drank bigint not null,
  cups int not null check (cups between 1 and 3),
  cup int not null check (cup between 50 and 2000),
  primary key (owner, id)
);

create table public.sync (owner uuid primary key references auth.users on delete cascade, at bigint not null);

alter table public.settings enable row level security;
alter table public.invites enable row level security;
alter table public.links enable row level security;
alter table public.attempts enable row level security;
alter table public.water enable row level security;
alter table public.sync enable row level security;

create function public._now() returns bigint language sql stable as $$ select (extract(epoch from clock_timestamp()) * 1000)::bigint $$;

-- A JWT can outlive its user (account deleted, project reset): answer HTTP 401 (PT401) so the app refreshes / re-registers.
create function public._actor() returns uuid language plpgsql stable as $$
begin
  if auth.uid() is null or not exists (select 1 from auth.users where id = auth.uid()) then
    raise exception 'Phiên đã hết hạn.' using errcode = 'PT401';
  end if;
  return auth.uid();
end $$;

-- Only touches the caller's own rows so polling stays cheap; redeem checks invite expiry itself.
create function public._expire(ts bigint, me uuid) returns void language sql as $$
  update public.links set state = 'expired' where state = 'pending' and expiry <= ts and (owner = me or viewer = me);
  delete from public.invites where expiry <= ts and owner = me;
$$;

create index on public.links (state, expiry);

create function public._goal(o uuid) returns jsonb language sql stable as $$
  select jsonb_build_object(
    'goalMl', coalesce(s.goal_ml, 1500), 'cupMl', coalesce(s.cup_ml, 200), 'configured', coalesce(s.configured, false))
  from (select 1) x left join public.settings s on s.owner = o
$$;

create function public.family_status() returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now();
begin
  perform _expire(ts, me);
  return jsonb_build_object(
    'invite', (select jsonb_build_object('code', code, 'expiry', expiry) from invites where owner = me and not used limit 1),
    'incoming', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'contact', contact, 'state', state, 'accepted', accepted, 'can_set_goal', can_set_goal) order by requested desc)
                          from links where owner = me and state in ('pending','active')), '[]'),
    'following', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'alias', alias, 'state', state, 'accepted', accepted) order by requested desc)
                           from links where viewer = me), '[]'),
    'serverTime', ts) || _goal(me);
end $$;

create function public.create_invite() returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now(); c text;
begin
  perform _expire(ts, me);
  delete from invites where owner = me and not used;
  loop
    c := (100000 + floor(random() * 900000))::int::text;
    begin
      insert into invites (code, owner, expiry) values (c, me, ts + 300000);
      return jsonb_build_object('code', c, 'expiry', ts + 300000);
    exception when unique_violation then -- retry another code
    end;
  end loop;
end $$;

-- Returns {error} instead of raising for a wrong code so the attempt row is kept (rate limit).
create function public.redeem_invite(code text, contact text, alias text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now(); inv invites; new_id uuid;
begin
  if code is null or code !~ '^[0-9]{6}$' then raise exception 'Nhập đúng sáu chữ số trên máy người thân.'; end if;
  contact := btrim(coalesce(contact, '')); alias := btrim(coalesce(alias, ''));
  if length(contact) not between 1 and 40 then raise exception 'Nhập tên của bạn để người thân nhận ra.'; end if;
  if length(alias) not between 1 and 40 then raise exception 'Nhập tên gọi của người thân.'; end if;
  perform _expire(ts, me);
  delete from attempts where at < ts - 300000;
  -- Per-device cap; Supabase also rate-limits anonymous sign-ups per IP.
  if (select count(*) from attempts where actor = me) >= 5 then
    raise exception 'Bạn đã thử nhiều lần. Hãy đợi vài phút rồi thử lại.';
  end if;
  insert into attempts values (me, ts);
  select * into inv from invites i where i.code = redeem_invite.code and not i.used and i.expiry > ts for update;
  if not found or inv.owner = me then
    return jsonb_build_object('error', 'Mã này sai, đã dùng hoặc đã hết hạn. Hãy lấy mã mới nếu cần.');
  end if;
  if exists (select 1 from links where owner = inv.owner and viewer = me and state in ('active','pending')) then
    return jsonb_build_object('error', 'Hai máy đã có kết nối hoặc đang chờ chấp nhận.');
  end if;
  update invites set used = true where invites.code = inv.code;
  insert into links (owner, viewer, contact, alias, state, requested, expiry)
    values (inv.owner, me, contact, alias, 'pending', ts, inv.expiry) returning id into new_id;
  delete from attempts where actor = me;
  return jsonb_build_object('id', new_id, 'state', 'pending');
end $$;

create function public.respond_link(link_id uuid, action text) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now(); l links; nxt text; earliest bigint;
begin
  perform _expire(ts, me);
  select * into l from links where id = link_id and owner = me for update;
  nxt := case
    when action = 'accept' and l.state = 'pending' then 'active'
    when action = 'decline' and l.state = 'pending' then 'declined'
    when action = 'revoke' and l.state = 'active' then 'revoked' end;
  if action not in ('accept','decline','revoke') then raise exception 'Thao tác này chưa hợp lệ.'; end if;
  if l.id is null or nxt is null then raise exception 'Yêu cầu này đã thay đổi. Hãy xem lại danh sách.'; end if;
  update links set state = nxt,
    accepted = case when action = 'accept' then ts else accepted end,
    can_set_goal = case when nxt = 'revoked' then false else can_set_goal end
    where id = link_id;
  select min(accepted) into earliest from links where owner = me and state = 'active';
  if earliest is null then
    delete from water where owner = me;
    delete from sync where owner = me;
  else
    delete from water where owner = me and drank < earliest;
  end if;
  return jsonb_build_object('state', nxt);
end $$;

create function public.set_goal_access(link_id uuid, enabled boolean) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor();
begin
  update links set can_set_goal = enabled where id = link_id and owner = me and state = 'active';
  if not found then raise exception 'Kết nối này chưa hoạt động.'; end if;
  return jsonb_build_object('canSetGoal', enabled);
end $$;

create function public.set_cup(ml int) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor();
begin
  if ml is null or ml not between 50 and 2000 then raise exception 'Nhập dung tích một ly từ 50 đến 2.000 ml.'; end if;
  insert into settings (owner, cup_ml) values (me, ml)
    on conflict (owner) do update set cup_ml = excluded.cup_ml;
  return _goal(me);
end $$;

-- link_id null: own goal. Otherwise a viewer with can_set_goal on an active link.
-- expected: the goal the caller last saw; if the server moved on (a family member changed it), nothing is
-- written and {conflict:true} + the current goal come back so the device can tell the user.
create function public.set_goal(ml int, link_id uuid default null, expected int default null) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); target uuid := me; current_goal int;
begin
  if link_id is not null then
    select owner into target from links where id = link_id and viewer = me and state = 'active' and can_set_goal;
    if not found then raise exception 'Bạn chưa được phép đổi mục tiêu của người này.'; end if;
  end if;
  if ml is null or ml not between 50 and 10000 then raise exception 'Nhập mục tiêu từ 50 đến 10.000 ml.'; end if;
  select goal_ml into current_goal from settings where owner = target and configured for update;
  if expected is not null and current_goal is not null and current_goal <> expected then
    return jsonb_build_object('conflict', true) || _goal(target);
  end if;
  insert into settings (owner, goal_ml, configured) values (target, ml, true)
    on conflict (owner) do update set goal_ml = excluded.goal_ml, configured = true;
  return _goal(target);
end $$;

-- Replaces the owner's shared water rows with the entries since the first active acceptance.
create function public.sync_water(entries jsonb) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now(); first_allowed bigint; e jsonb;
begin
  select min(accepted) into first_allowed from links where owner = me and state = 'active';
  if first_allowed is null then raise exception 'Bạn chưa bật chia sẻ lịch sử.'; end if;
  if jsonb_typeof(entries) <> 'array' or jsonb_array_length(entries) > 10000 then raise exception 'Dữ liệu lịch sử chưa hợp lệ.'; end if;
  for e in select * from jsonb_array_elements(entries) loop
    if e->>'kind' is distinct from 'water' then raise exception 'Chỉ gửi các lần ghi nước.'; end if;
    if coalesce(e->>'id', '') !~ '^[0-9a-f-]{36}$' then raise exception 'Mã lần ghi chưa hợp lệ.'; end if;
    if jsonb_typeof(e->'at') <> 'number' or (e->>'at')::numeric < 0
      or jsonb_typeof(e->'cups') <> 'number' or (e->>'cups')::numeric not in (1, 2, 3)
      or jsonb_typeof(e->'cup') <> 'number' or (e->>'cup')::numeric not between 50 and 2000
      or (e->>'cup')::numeric <> trunc((e->>'cup')::numeric) then
      raise exception 'Ngày giờ hoặc lượng nước chưa hợp lệ.';
    end if;
  end loop;
  delete from water where owner = me;
  insert into water (owner, id, drank, cups, cup)
    select distinct on ((x->>'id')::uuid) me, (x->>'id')::uuid, (x->>'at')::bigint, (x->>'cups')::int, (x->>'cup')::int
    from jsonb_array_elements(entries) x
    -- Entries from a phone clock running ahead are skipped (not rejected) and arrive on a later sync.
    where (x->>'at')::bigint >= first_allowed and (x->>'at')::bigint <= ts + 60000;
  insert into sync values (me, ts) on conflict (owner) do update set at = excluded.at;
  return jsonb_build_object('synced', true);
end $$;

create function public.read_history(link_id uuid) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); l links; synced bigint;
begin
  select * into l from links where viewer = me and id = link_id and state = 'active';
  if not found then raise exception 'Bạn chưa được phép xem lịch sử này.' using errcode = '42501'; end if;
  select at into synced from sync where owner = l.owner;
  return jsonb_build_object(
    'alias', l.alias, 'accepted', l.accepted, 'canSetGoal', l.can_set_goal,
    'lastSync', case when synced >= l.accepted then synced end,
    'entries', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'at', drank, 'cups', cups, 'cup', cup) order by drank desc)
                         from (select * from water where owner = l.owner and drank >= l.accepted order by drank desc limit 1000) w), '[]')
  ) || _goal(l.owner);
end $$;

revoke all on all functions in schema public from public, anon;
grant execute on function public.family_status, public.create_invite, public.redeem_invite, public.respond_link,
  public.set_goal_access, public.set_cup, public.set_goal, public.sync_water, public.read_history to authenticated;
