import { corsHeaders, enforceRateLimit, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    await enforceRateLimit(admin, uid, "fetch_invite", 30);

    const body = await req.json().catch(() => ({}));
    const inviteId = body?.inviteId ? String(body.inviteId).trim() : null;

    const { data: ownedMailboxes, error: mbErr } = await admin
      .from("mailboxes")
      .select("mailbox_id")
      .eq("owner_uid", uid);

    if (mbErr) {
      throw new HttpError(500, "Failed to resolve mailbox ownership");
    }
    const mailboxIds = (ownedMailboxes ?? []).map((m) => m.mailbox_id);
    if (mailboxIds.length === 0) {
      return jsonResponse({ invite: null });
    }

    let query = admin
      .from("invites")
      .select("id, to_mailbox, ciphertext, expires_at")
      .in("to_mailbox", mailboxIds)
      .gt("expires_at", new Date().toISOString())
      .order("created_at", { ascending: false })
      .limit(1);

    if (inviteId) {
      query = query.eq("id", inviteId);
    }

    const { data: rows, error: invErr } = await query;
    if (invErr) {
      throw new HttpError(500, "Failed to fetch invite");
    }

    const row = rows?.[0];
    if (!row) {
      if (inviteId) {
        throw new HttpError(404, "Invite not found or expired");
      }
      return jsonResponse({ invite: null });
    }

    // Consume one-time invite upon fetch
    await admin.from("invites").delete().eq("id", row.id);

    return jsonResponse({
      invite: {
        inviteId: row.id,
        ciphertext: row.ciphertext,
        expiresAt: row.expires_at,
      },
    });
  } catch (err) {
    return handleError(err);
  }
});
