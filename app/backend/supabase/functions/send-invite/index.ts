import { corsHeaders, enforceRateLimit, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

interface ServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
}

function base64UrlEncode(data: Uint8Array | string): string {
  const bytes = typeof data === "string" ? new TextEncoder().encode(data) : data;
  let bin = "";
  for (const b of bytes) bin += String.fromCharCode(b);
  return btoa(bin).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function pemToArrayBuffer(pem: string): ArrayBuffer {
  const b64 = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  const bin = atob(b64);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return bytes.buffer;
}

async function sendFcmDataPush(sa: ServiceAccount, fcmToken: string, inviteId: string): Promise<boolean> {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = base64UrlEncode(JSON.stringify({ alg: "RS256", typ: "JWT" }));
  const claim = base64UrlEncode(
    JSON.stringify({
      iss: sa.client_email,
      scope: "https://www.googleapis.com/auth/firebase.messaging",
      aud: "https://oauth2.googleapis.com/token",
      iat: nowSec,
      exp: nowSec + 3600,
    }),
  );
  const unsigned = `${header}.${claim}`;
  const key = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"],
  );
  const sig = new Uint8Array(
    await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(unsigned)),
  );
  const jwt = `${unsigned}.${base64UrlEncode(sig)}`;

  const tokenResp = await fetch("https://oauth2.googleapis.com/token", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion: jwt,
    }),
  });
  if (!tokenResp.ok) return false;
  const tokenJson = await tokenResp.json();
  const accessToken = tokenJson?.access_token;
  if (!accessToken) return false;

  const fcmResp = await fetch(
    `https://fcm.googleapis.com/v1/projects/${sa.project_id}/messages:send`,
    {
      method: "POST",
      headers: {
        Authorization: `Bearer ${accessToken}`,
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        message: {
          token: fcmToken,
          android: { priority: "HIGH", ttl: "300s" },
          data: {
            type: "gx_jam_invite",
            inviteId,
          },
        },
      }),
    },
  );
  return fcmResp.ok;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    await enforceRateLimit(admin, uid, "invite", 10);

    const body = await req.json().catch(() => ({}));
    const toMailbox = String(body?.toMailbox ?? "").trim().toLowerCase();
    const ciphertext = String(body?.ciphertext ?? "").trim();

    if (!/^[0-9a-f]{64}$/.test(toMailbox)) {
      throw new HttpError(400, "Invalid recipient mailbox ID");
    }
    if (!ciphertext || ciphertext.length > 8192) {
      throw new HttpError(400, "Invalid sealed invite ciphertext");
    }

    const { data: mailbox, error: mbErr } = await admin
      .from("mailboxes")
      .select("mailbox_id, fcm_token")
      .eq("mailbox_id", toMailbox)
      .maybeSingle();

    if (mbErr) {
      throw new HttpError(500, "Mailbox lookup failed");
    }
    if (!mailbox) {
      throw new HttpError(404, "Friend has not registered a Jam mailbox yet");
    }

    const expiresAt = new Date(Date.now() + 5 * 60 * 1000).toISOString();
    const { data: inserted, error: insErr } = await admin
      .from("invites")
      .insert({
        to_mailbox: toMailbox,
        ciphertext,
        expires_at: expiresAt,
      })
      .select("id")
      .single();

    if (insErr || !inserted) {
      throw new HttpError(500, "Failed to store encrypted invite");
    }

    let pushSent = false;
    const saRaw = Deno.env.get("FCM_SERVICE_ACCOUNT_JSON") ?? "";
    if (saRaw && mailbox.fcm_token) {
      try {
        const sa = JSON.parse(saRaw) as ServiceAccount;
        pushSent = await sendFcmDataPush(sa, mailbox.fcm_token, inserted.id);
      } catch {
        pushSent = false;
      }
    }

    return jsonResponse({
      inviteId: inserted.id,
      expiresAt,
      ttlSeconds: 300,
      pushSent,
    });
  } catch (err) {
    return handleError(err);
  }
});
