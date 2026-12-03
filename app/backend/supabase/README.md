# GX Jam Supabase Backend

Target project ref: `vwbdjslmwifclvatlhce`

## Prerequisites
1. Enable **Anonymous Sign-Ins** in Supabase Dashboard → Authentication → Providers.
2. Ensure **Realtime** is enabled and private channels are allowed.
3. Optional (for TURN relay across symmetric NATs): set Cloudflare Realtime TURN secrets:
   ```bash
   supabase secrets set CF_TURN_TOKEN_ID=... CF_TURN_API_TOKEN=... --project-ref vwbdjslmwifclvatlhce
   ```

## Deploy Migration & Edge Functions
```bash
cd app/backend
supabase link --project-ref vwbdjslmwifclvatlhce
supabase db push
supabase functions deploy allocate-nameplate
supabase functions deploy join-nameplate
supabase functions deploy report-failure
supabase functions deploy turn-credentials
```
