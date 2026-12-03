import { corsHeaders, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

// Short-lived TURN credentials via Cloudflare Realtime TURN (fallback to STUN-only if unconfigured).
Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    await requireAuth(req);

    const tokenId = Deno.env.get("CF_TURN_TOKEN_ID");
    const apiToken = Deno.env.get("CF_TURN_API_TOKEN");

    if (!tokenId || !apiToken) {
      return jsonResponse({
        iceServers: [{ urls: ["stun:stun.l.google.com:19302"] }],
        turnConfigured: false,
      });
    }

    const resp = await fetch(
      `https://rtc.live.cloudflare.com/v1/turn/keys/${tokenId}/credentials/generate-ice-servers`,
      {
        method: "POST",
        headers: {
          Authorization: `Bearer ${apiToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ ttl: 3600 }),
      },
    );

    if (!resp.ok) {
      throw new HttpError(502, `TURN provider returned ${resp.status}`);
    }
    const payload = await resp.json();
    const iceServers = Array.isArray(payload?.iceServers)
      ? payload.iceServers
      : payload?.iceServers
      ? [payload.iceServers]
      : [];

    return jsonResponse({
      iceServers: [
        { urls: ["stun:stun.l.google.com:19302"] },
        ...iceServers,
      ],
      turnConfigured: true,
    });
  } catch (err) {
    return handleError(err);
  }
});
