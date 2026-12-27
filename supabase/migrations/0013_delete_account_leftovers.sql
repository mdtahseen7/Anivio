-- Deleting an account cascades through every table that references auth.users. Watch parties store the
-- user's id without a reference, and imported history only forgets who claimed it, so both stayed
-- behind. This removes them together with the account.
begin;
create or replace function public.delete_account_leftovers()
returns trigger language plpgsql security definer set search_path='' as $$
begin
 -- The watch party tables aren't part of these migrations, so a backend may not have them.
 if to_regclass('public.watch_parties') is not null
  and to_regclass('public.watch_party_members') is not null
  and to_regclass('public.watch_party_messages') is not null then
  -- A party its host is gone from can't go on. Its members and messages cascade.
  delete from public.watch_parties p using public.watch_party_members m
   where m.user_id=old.id and p.host_member_id=m.id;
  delete from public.watch_party_messages c using public.watch_party_members m
   where m.user_id=old.id and c.member_id=m.id;
  delete from public.watch_party_members where user_id=old.id;
 end if;
 if to_regclass('public.imported_watch_progress') is not null then
  delete from public.imported_watch_progress where claimed_by=old.id;
 end if;
 return old;
end; $$;
revoke all on function public.delete_account_leftovers() from public,anon,authenticated;
drop trigger if exists delete_account_leftovers on auth.users;
create trigger delete_account_leftovers before delete on auth.users
 for each row execute function public.delete_account_leftovers();
commit;
