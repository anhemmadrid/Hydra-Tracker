-- Pin search_path on helper functions (Supabase advisor 0011) so a caller's search_path can't redirect them.
alter function public._now() set search_path = public;
alter function public._actor() set search_path = public;
alter function public._expire(bigint, uuid) set search_path = public;
alter function public._goal(uuid) set search_path = public;
alter function public._cancel_reminders_on_end() set search_path = public;
