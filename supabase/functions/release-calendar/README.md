# Release calendar

Deploy the function to the Supabase project used by Anivio. It verifies the app session with Supabase Auth, so the legacy gateway JWT check can be disabled.

```sh
supabase functions deploy release-calendar --no-verify-jwt
```

Create an application in [AnimeSchedule's API settings](https://animeschedule.net/api/v3/documentation). In Supabase, add the application token to **Edge Functions → Secrets** as `ANIMESCHEDULE_TOKEN`. Keep it in Supabase secrets and out of app builds, source files, and chat. The function uses the default `SUPABASE_URL` and `SUPABASE_ANON_KEY` provided by Supabase.

The `week` action fetches one or two cached UTC timetables to cover a full week in the app user's time zone. The `resolve` action resolves a small batch of timetable routes to public AniList and MyAnimeList IDs. Neither action receives accounts, watch history, or list statuses from Anivio. The app uses AniList broadcast times when this function is unavailable.
