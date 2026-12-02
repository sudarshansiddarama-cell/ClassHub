-- Community identity policy
--
-- Every community post and comment is anonymous except the CR's. The feed
-- masks author ids for everyone else and only exposes the CR's display name.
-- Comments carry an is_cr flag so the UI can sign the CR without leaking the
-- identities of other commenters.

create or replace function public.community_get_feed()
returns table(
  post_id uuid,
  post_content text,
  anonymous boolean,
  post_created_at timestamp with time zone,
  media_url text,
  media_type text,
  like_count bigint,
  liked_by_me boolean,
  comments jsonb,
  author_id uuid,
  is_mine boolean,
  can_delete boolean
)
language plpgsql
security definer
set search_path to ''
as $function$
declare
  cr uuid := '953bb1d4-b22e-4458-b618-d8d0d8681231'::uuid;
begin
  if auth.uid() is null then
    raise exception 'Please sign in first';
  end if;

  return query
  select
    p.id,
    p.content,
    p.is_anonymous,
    p.created_at,
    p.media_url,
    p.media_type,
    (
      select count(*)
      from public.post_likes as l
      where l.post_id = p.id
    ),
    exists (
      select 1
      from public.post_likes as l
      where l.post_id = p.id
        and l.user_id = auth.uid()
    ),
    (
      select coalesce(
        jsonb_agg(
          jsonb_build_object(
            'id', c.id,
            'content', c.content,
            'created_at', c.created_at,
            'is_cr', (c.user_id = cr),
            'author_name', case
              when c.user_id = cr then coalesce(nullif(btrim(pr.display_name), ''), 'CR')
              else null
            end
          )
          order by c.created_at
        ),
        '[]'::jsonb
      )
      from public.post_comments as c
      left join public.profiles as pr on pr.id = c.user_id
      where c.post_id = p.id
    ),
    case when p.author_id = cr then p.author_id else null::uuid end,
    (p.author_id = auth.uid()),
    (p.author_id = auth.uid() or auth.uid() = cr)
  from public.community_posts as p
  order by p.created_at desc;
end;
$function$;
