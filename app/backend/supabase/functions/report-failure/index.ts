import { corsHeaders, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    const body = await req.json().catch(() => ({}));
    const nameplate = String(body?.nameplate ?? "").trim().toUpperCase();
    if (!/^[0-9A-Z]{4}$/.test(nameplate)) {
      throw new HttpError(400, "Invalid nameplate");
    }

    const { data, error } = await admin.rpc("report_jam_failure", {
      p_nameplate: nameplate,
      p_uid: uid,
    });
    if (error) {
      throw new HttpError(403, error.message);
    }

    const row = Array.isArray(data) ? data[0] : data;
    return jsonResponse({
      failures: row?.failures ?? 0,
      closed: row?.closed ?? false,
    });
  } catch (err) {
    return handleError(err);
  }
});
