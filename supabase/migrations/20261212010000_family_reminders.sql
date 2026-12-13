-- Mốc 3 · Người nhà gửi lời nhắc một lần. Same model as mốc 2: RLS on, no policies, RPC only.
-- The owner's phone pulls its reminders and schedules local notifications (no push service needed).

alter table public.links add column can_send_reminder boolean not null default true;

create table public.reminders (
  id uuid primary key default gen_random_uuid(),
  link_id uuid not null references public.links on delete cascade,
  sender uuid not null references auth.users on delete cascade,
  recipient uuid not null references auth.users on delete cascade,
  message text not null check (length(message) between 1 and 200),
  due bigint not null,
  state text not null default 'scheduled' check (state in ('scheduled', 'opened', 'cancelled')),
  created bigint not null,
  opened bigint
);
create index on public.reminders (recipient, state);
create index on public.reminders (link_id);
alter table public.reminders enable row level security;

-- Viewer: send to the owner of an active link that allows reminders. due = 0 means "now".
create function public.send_reminder(link_id uuid, message text, due bigint) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now(); l links; new_id uuid;
begin
  select * into l from links where id = link_id and viewer = me and state = 'active';
  if not found then raise exception 'Bạn chưa được phép gửi lời nhắc cho người này.' using errcode = '42501'; end if;
  if not l.can_send_reminder then raise exception 'Người thân đã tắt nhận lời nhắc từ bạn.'; end if;
  message := btrim(coalesce(message, ''));
  if length(message) not between 1 and 200 then raise exception 'Nhập lời nhắc từ 1 đến 200 ký tự.'; end if;
  if due is null or due = 0 or due < ts then due := ts; end if;
  if due > ts + 7 * 86400000 then raise exception 'Chỉ hẹn lời nhắc trong vòng 7 ngày.'; end if;
  -- Limits so a viewer can't flood the parent's phone ("gửi ngay" included).
  if (select count(*) from reminders r where r.link_id = l.id and r.state = 'scheduled' and r.due > ts - 86400000) >= 20 then
    raise exception 'Đã có 20 lời nhắc đang chờ. Hãy hủy bớt rồi gửi tiếp.';
  end if;
  if (select count(*) from reminders r where r.link_id = l.id and r.created > ts - 3600000) >= 10 then
    raise exception 'Bạn đã gửi 10 lời nhắc trong một giờ. Hãy đợi rồi gửi tiếp.';
  end if;
  insert into reminders (link_id, sender, recipient, message, due, created)
    values (l.id, me, l.owner, message, due, ts) returning id into new_id;
  return jsonb_build_object('id', new_id, 'due', due);
end $$;

create function public.cancel_reminder(reminder_id uuid) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor();
begin
  update reminders set state = 'cancelled' where id = reminder_id and sender = me and state = 'scheduled';
  if not found then raise exception 'Lời nhắc này đã được mở hoặc đã hủy.'; end if;
  return jsonb_build_object('state', 'cancelled');
end $$;

-- Owner: reminders still to show (scheduled), from links that are active and allowed. Includes recent opened
-- ones so a re-installed or second refresh doesn't show them again as new.
create function public.my_reminders() returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now();
begin
  return jsonb_build_object('serverTime', ts, 'reminders', coalesce((
    select jsonb_agg(jsonb_build_object('id', r.id, 'message', r.message, 'due', r.due, 'sender', l.contact, 'state', r.state) order by r.due)
    from reminders r join links l on l.id = r.link_id
    where r.recipient = me and l.state = 'active' and l.can_send_reminder
      and (r.state = 'scheduled' or (r.state = 'opened' and r.opened > ts - 86400000))
  ), '[]'));
end $$;

create function public.open_reminder(reminder_id uuid) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now();
begin
  update reminders set state = 'opened', opened = ts where id = reminder_id and recipient = me and state = 'scheduled';
  return jsonb_build_object('state', case when found then 'opened' else 'unchanged' end);
end $$;

-- Owner turns the sender's reminder right on/off. Turning off cancels that link's future reminders.
create function public.set_reminder_access(link_id uuid, enabled boolean) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor();
begin
  update links set can_send_reminder = enabled where id = link_id and owner = me and state = 'active';
  if not found then raise exception 'Kết nối này chưa hoạt động.'; end if;
  if not enabled then update reminders r set state = 'cancelled' where r.link_id = set_reminder_access.link_id and r.state = 'scheduled'; end if;
  return jsonb_build_object('canSendReminder', enabled);
end $$;

-- Ending a share cancels that link's future reminders (spec mốc 3).
create function public._cancel_reminders_on_end() returns trigger language plpgsql as $$
begin
  if new.state <> 'active' and old.state = 'active' then
    update public.reminders set state = 'cancelled' where link_id = new.id and state = 'scheduled';
  end if;
  return new;
end $$;
create trigger links_cancel_reminders after update of state on public.links
  for each row execute function public._cancel_reminders_on_end();

-- Viewer's history now also carries the reminders they sent on this link and whether they may send.
create or replace function public.read_history(link_id uuid) returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); l links; synced bigint;
begin
  select * into l from links where viewer = me and id = link_id and state = 'active';
  if not found then raise exception 'Bạn chưa được phép xem lịch sử này.' using errcode = '42501'; end if;
  select at into synced from sync where owner = l.owner;
  return jsonb_build_object(
    'alias', l.alias, 'accepted', l.accepted, 'canSetGoal', l.can_set_goal, 'canSendReminder', l.can_send_reminder,
    'lastSync', case when synced >= l.accepted then synced end,
    'entries', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'at', drank, 'cups', cups, 'cup', cup) order by drank desc)
                         from (select * from water where owner = l.owner and drank >= l.accepted order by drank desc limit 1000) w), '[]'),
    'reminders', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'message', message, 'due', due, 'state', state, 'opened', opened) order by due desc)
                         from (select * from reminders r where r.link_id = l.id order by due desc limit 30) x), '[]')
  ) || _goal(l.owner);
end $$;

-- Owner's status shows the reminder right per link.
create or replace function public.family_status() returns jsonb
language plpgsql security definer set search_path = public as $$
declare me uuid := _actor(); ts bigint := _now();
begin
  perform _expire(ts, me);
  return jsonb_build_object(
    'invite', (select jsonb_build_object('code', code, 'expiry', expiry) from invites where owner = me and not used limit 1),
    'incoming', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'contact', contact, 'state', state, 'accepted', accepted,
                            'can_set_goal', can_set_goal, 'can_send_reminder', can_send_reminder) order by requested desc)
                          from links where owner = me and state in ('pending','active')), '[]'),
    'following', coalesce((select jsonb_agg(jsonb_build_object('id', id, 'alias', alias, 'state', state, 'accepted', accepted) order by requested desc)
                           from links where viewer = me), '[]'),
    'serverTime', ts) || _goal(me);
end $$;

revoke all on function public.send_reminder, public.cancel_reminder, public.my_reminders, public.open_reminder,
  public.set_reminder_access, public._cancel_reminders_on_end from public, anon;
grant execute on function public.send_reminder, public.cancel_reminder, public.my_reminders, public.open_reminder,
  public.set_reminder_access to authenticated;
