import { corsHeaders, enforceRateLimit, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    await enforceRateLimit(admin, uid, "join", 10);

    const body = await req.json().catch(() => ({}));
    const nameplate = String(body?.nameplate ?? "").trim().toUpperCase();
    if (!/^[0-9A-Z]{4}$/.test(nameplate)) {
      throw new HttpError(400, "Invalid nameplate");
    }

    const { data: room, error: roomErr } = await admin
      .from("jam_nameplates")
      .select("nameplate, host_uid, expires_at, failures, joins, closed")
      .eq("nameplate", nameplate)
      .maybeSingle();

    if (roomErr) {
      throw new HttpError(500, "Lookup failed");
    }
    if (!room) {
      throw new HttpError(404, "Code not found or expired");
    }
    if (room.closed || room.failures >= 3) {
      throw new HttpError(423, "Room locked after failed attempts");
    }
    if (new Date(room.expires_at).getTime() <= Date.now()) {
      throw new HttpError(410, "Code expired");
    }

    const { data: existingMember } = await admin
      .from("jam_members")
      .select("uid")
      .eq("nameplate", nameplate)
      .eq("uid", uid)
      .maybeSingle();

    if (!existingMember) {
      if (room.joins >= 7) {
        throw new HttpError(409, "Room is full (max 8 participants)");
      }
      const { error: updErr } = await admin
        .from("jam_nameplates")
        .update({ joins: room.joins + 1 })
        .eq("nameplate", nameplate)
        .lt("joins", 7);
      if (updErr) {
        throw new HttpError(409, "Room is full");
      }

      const { error: insErr } = await admin.from("jam_members").upsert({
        nameplate,
        uid,
      });
      if (insErr) {
        throw new HttpError(500, "Failed to join room");
      }
    }

    return jsonResponse({
      nameplate,
      hostUid: room.host_uid,
      expiresAt: room.expires_at,
    });
  } catch (err) {
    return handleError(err);
  }
});
