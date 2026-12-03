import { corsHeaders, enforceRateLimit, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

function randomNameplate(): string {
  const buf = new Uint32Array(1);
  crypto.getRandomValues(buf);
  const num = buf[0] % 10000;
  return num.toString().padStart(4, "0");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    await enforceRateLimit(admin, uid, "allocate", 5);

    const now = new Date();
    const expiresAt = new Date(now.getTime() + 10 * 60 * 1000).toISOString();

    for (let attempt = 0; attempt < 16; attempt++) {
      const candidate = randomNameplate();
      const { data: existing } = await admin
        .from("jam_nameplates")
        .select("nameplate, expires_at")
        .eq("nameplate", candidate)
        .maybeSingle();

      if (existing && new Date(existing.expires_at).getTime() > now.getTime()) {
        continue;
      }
      if (existing) {
        await admin.from("jam_nameplates").delete().eq("nameplate", candidate);
      }

      const { error: insErr } = await admin.from("jam_nameplates").insert({
        nameplate: candidate,
        host_uid: uid,
        expires_at: expiresAt,
        failures: 0,
        joins: 0,
        closed: false,
      });
      if (insErr) {
        continue;
      }

      const { error: memErr } = await admin.from("jam_members").upsert({
        nameplate: candidate,
        uid,
      });
      if (memErr) {
        throw new HttpError(500, "Failed to register host member");
      }

      return jsonResponse({
        nameplate: candidate,
        expiresAt,
        ttlSeconds: 600,
      });
    }

    throw new HttpError(503, "No nameplate available; retry");
  } catch (err) {
    return handleError(err);
  }
});
