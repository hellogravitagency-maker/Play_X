import { corsHeaders, enforceRateLimit, handleError, HttpError, jsonResponse, requireAuth } from "../_shared/supabase.ts";

function hexToBytes(hex: string): Uint8Array {
  if (!/^[0-9a-f]+$/i.test(hex) || hex.length % 2 !== 0) {
    throw new HttpError(400, "Invalid hex encoding");
  }
  const out = new Uint8Array(hex.length / 2);
  for (let i = 0; i < out.length; i++) {
    out[i] = parseInt(hex.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

function bytesToHex(bytes: Uint8Array): string {
  return Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }
  try {
    const { uid, admin } = await requireAuth(req);
    await enforceRateLimit(admin, uid, "mailbox", 10);

    const body = await req.json().catch(() => ({}));
    const mailboxId = String(body?.mailboxId ?? "").trim().toLowerCase();
    const edPubHex = String(body?.edPubHex ?? "").trim().toLowerCase();
    const fcmToken = String(body?.fcmToken ?? "").trim();
    const signatureHex = String(body?.signatureHex ?? "").trim().toLowerCase();
    const timestampMs = Number(body?.timestampMs ?? 0);

    if (!/^[0-9a-f]{64}$/.test(mailboxId) || !/^[0-9a-f]{64}$/.test(edPubHex) || !/^[0-9a-f]{128}$/.test(signatureHex)) {
      throw new HttpError(400, "Invalid mailbox registration parameters");
    }
    if (!Number.isFinite(timestampMs) || Math.abs(Date.now() - timestampMs) > 5 * 60 * 1000) {
      throw new HttpError(400, "Expired registration timestamp");
    }
    if (fcmToken.length > 512) {
      throw new HttpError(400, "Invalid FCM token");
    }

    const edPubBytes = hexToBytes(edPubHex);
    const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", edPubBytes));
    if (bytesToHex(digest) !== mailboxId) {
      throw new HttpError(400, "Mailbox ID does not match Ed25519 public key");
    }

    const key = await crypto.subtle.importKey(
      "raw",
      edPubBytes,
      { name: "Ed25519" },
      false,
      ["verify"],
    );
    const challenge = new TextEncoder().encode(`gx-jam-mailbox-v1|${mailboxId}|${uid}|${fcmToken}|${timestampMs}`);
    const sigBytes = hexToBytes(signatureHex);
    const valid = await crypto.subtle.verify("Ed25519", key, sigBytes, challenge);
    if (!valid) {
      throw new HttpError(401, "Invalid Ed25519 mailbox signature");
    }

    const { error } = await admin.from("mailboxes").upsert({
      mailbox_id: mailboxId,
      owner_uid: uid,
      ed_pub: edPubHex,
      fcm_token: fcmToken,
      updated_at: new Date().toISOString(),
    });
    if (error) {
      throw new HttpError(500, "Failed to register mailbox");
    }

    return jsonResponse({ mailboxId, registered: true });
  } catch (err) {
    return handleError(err);
  }
});
