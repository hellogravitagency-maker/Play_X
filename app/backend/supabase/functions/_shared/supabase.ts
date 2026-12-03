import { createClient, SupabaseClient } from "https://esm.sh/@supabase/supabase-js@2.47.10";

export const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
};

export function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "Content-Type": "application/json" },
  });
}

export async function requireAuth(req: Request): Promise<{
  uid: string;
  admin: SupabaseClient;
}> {
  const url = Deno.env.get("SUPABASE_URL") ?? "";
  const anonKey = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const authHeader = req.headers.get("Authorization");
  if (!authHeader) {
    throw new HttpError(401, "Missing Authorization header");
  }

  const userClient = createClient(url, anonKey, {
    global: { headers: { Authorization: authHeader } },
    auth: { persistSession: false },
  });
  const { data, error } = await userClient.auth.getUser();
  if (error || !data.user) {
    throw new HttpError(401, "Invalid or expired auth token");
  }

  const admin = createClient(url, serviceKey, {
    auth: { persistSession: false },
  });
  return { uid: data.user.id, admin };
}

export async function enforceRateLimit(
  admin: SupabaseClient,
  uid: string,
  action: string,
  maxPerMinute: number,
): Promise<void> {
  const { data, error } = await admin.rpc("consume_rate_limit", {
    p_uid: uid,
    p_action: action,
    p_max: maxPerMinute,
  });
  if (error) {
    throw new HttpError(500, "Rate limit check failed");
  }
  if (!data) {
    throw new HttpError(429, "Rate limit exceeded");
  }
}

export class HttpError extends Error {
  constructor(public readonly status: number, message: string) {
    super(message);
  }
}

export function handleError(err: unknown): Response {
  if (err instanceof HttpError) {
    return jsonResponse({ error: err.message }, err.status);
  }
  return jsonResponse({ error: "Internal server error" }, 500);
}
