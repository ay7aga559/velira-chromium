// Velira private activation server (Cloudflare Worker, free tier).
// Secrets (wrangler secret put): ADMIN_SECRET, SIGNING_SECRET, GITHUB_TOKEN
// Vars: GITHUB_OWNER, GITHUB_REPO. KV binding: CODES.
// Codes are stored only as SHA-256 hashes. Files stay in a PRIVATE
// GitHub repo release; this Worker proxies them with short-lived
// HMAC-signed tokens. No public file links exist.
const enc = new TextEncoder();
const hex = b => [...new Uint8Array(b)].map(x => x.toString(16).padStart(2, "0")).join("");
async function sha256(s) { return hex(await crypto.subtle.digest("SHA-256", enc.encode(s))); }
async function hmac(secret, s) {
  const k = await crypto.subtle.importKey("raw", enc.encode(secret), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  return hex(await crypto.subtle.sign("HMAC", k, enc.encode(s)));
}
function timingSafeEq(a, b) {
  if (a.length !== b.length) return false;
  let r = 0; for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}
const json = (o, status = 200) => new Response(JSON.stringify(o), { status, headers: { "content-type": "application/json" } });
const normCode = c => String(c || "").toUpperCase().replace(/[^A-Z0-9]/g, "");
async function codeHash(env, code) { return sha256(env.SIGNING_SECRET + ":" + normCode(code)); }

async function rateLimit(env, key, max = 20) {
  const k = "rl:" + key + ":" + Math.floor(Date.now() / 3600000);
  const n = parseInt(await env.CODES.get(k) || "0", 10) + 1;
  await env.CODES.put(k, String(n), { expirationTtl: 3700 });
  return n <= max;
}
function matches(f, d) {
  const ok = (v, want) => !v || v === "universal" || v === "any" || v === want;
  return ok(f.abi, d.abi) && ok(f.language, d.language) && ok(f.density, d.density);
}
async function signedFiles(env, origin, device) {
  const raw = await env.CODES.get("release:manifest");
  if (!raw) return null;
  const m = JSON.parse(raw);
  const exp = Math.floor(Date.now() / 1000) + 600; // 10 minutes
  const files = [];
  for (const f of m.files || []) {
    if (!matches(f, device)) continue;
    const payload = f.assetId + "." + exp;
    const sig = await hmac(env.SIGNING_SECRET, payload);
    files.push({ name: f.name, sha256: f.sha256, size: f.size,
      url: origin + "/download?asset=" + f.assetId + "&exp=" + exp + "&sig=" + sig });
  }
  return { versionCode: m.versionCode, versionName: m.versionName,
    minVersionCode: m.minVersionCode || 0, notes: m.notes || "", files };
}
async function validateAndBind(env, code, deviceId) {
  const h = await codeHash(env, code);
  const raw = await env.CODES.get("code:" + h);
  if (!raw) return { error: "invalid_code" };
  const rec = JSON.parse(raw);
  if (rec.revoked) return { error: "revoked" };
  const devHash = await sha256(env.SIGNING_SECRET + ":dev:" + deviceId);
  if (!rec.device) {
    rec.device = devHash; rec.activatedAt = new Date().toISOString();
    await env.CODES.put("code:" + h, JSON.stringify(rec));
    await env.CODES.put("device:" + devHash, h);
  } else if (!timingSafeEq(rec.device, devHash)) return { error: "bound_to_other_device" };
  return { ok: true, hash: h };
}
function isAdmin(req, env) {
  const a = req.headers.get("authorization") || "";
  return env.ADMIN_SECRET && timingSafeEq(a, "Bearer " + env.ADMIN_SECRET);
}
function genCode() {
  const alphabet = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
  const rnd = crypto.getRandomValues(new Uint8Array(12));
  const s = [...rnd].map(x => alphabet[x % alphabet.length]).join("");
  return "VELIRA-" + s.slice(0, 4) + "-" + s.slice(4, 8) + "-" + s.slice(8, 12);
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const ip = req.headers.get("cf-connecting-ip") || "unknown";
    try {
      if (url.pathname === "/admin" && req.method === "GET")
        return new Response(ADMIN_HTML, { headers: { "content-type": "text/html; charset=utf-8" } });
      if (url.pathname === "/health") return json({ ok: true });

      if (url.pathname === "/api/activate" && req.method === "POST") {
        if (!await rateLimit(env, "act:" + ip)) return json({ error: "rate_limited" }, 429);
        const b = await req.json();
        if (!b.code || !b.deviceId) return json({ error: "missing_fields" }, 400);
        const v = await validateAndBind(env, b.code, b.deviceId);
        if (v.error) return json({ error: v.error }, 403);
        const rel = await signedFiles(env, url.origin, b);
        if (!rel) return json({ error: "no_release" }, 503);
        return json({ ok: true, ...rel });
      }
      if (url.pathname === "/api/update-check" && req.method === "POST") {
        if (!await rateLimit(env, "upd:" + ip, 60)) return json({ error: "rate_limited" }, 429);
        const b = await req.json();
        // Authorized either by activation code or by a bound device id.
        let authorized = false;
        if (b.code && b.deviceId) authorized = !(await validateAndBind(env, b.code, b.deviceId)).error;
        else if (b.deviceId) {
          const devHash = await sha256(env.SIGNING_SECRET + ":dev:" + b.deviceId);
          authorized = !!(await env.CODES.get("device:" + devHash));
        }
        if (!authorized) return json({ error: "not_activated" }, 403);
        const raw = await env.CODES.get("release:manifest");
        if (!raw) return json({ error: "no_release" }, 503);
        const m = JSON.parse(raw);
        return json({ ok: true, versionCode: m.versionCode, versionName: m.versionName,
          minVersionCode: m.minVersionCode || 0, notes: m.notes || "" });
      }
      if (url.pathname === "/download" && req.method === "GET") {
        const asset = url.searchParams.get("asset"), exp = url.searchParams.get("exp"),
              sig = url.searchParams.get("sig") || "";
        if (!asset || !exp || Math.floor(Date.now() / 1000) > +exp)
          return json({ error: "expired" }, 403);
        const want = await hmac(env.SIGNING_SECRET, asset + "." + exp);
        if (!timingSafeEq(sig, want)) return json({ error: "bad_signature" }, 403);
        const gh = await fetch("https://api.github.com/repos/" + env.GITHUB_OWNER + "/" +
          env.GITHUB_REPO + "/releases/assets/" + asset, {
          headers: { authorization: "Bearer " + env.GITHUB_TOKEN,
            accept: "application/octet-stream", "user-agent": "velira-activation" },
          redirect: "follow" });
        if (!gh.ok) return json({ error: "upstream_" + gh.status }, 502);
        return new Response(gh.body, { headers: {
          "content-type": "application/vnd.android.package-archive",
          "content-length": gh.headers.get("content-length") || "" } });
      }
      if (url.pathname.startsWith("/admin/")) {
        if (!isAdmin(req, env)) return json({ error: "unauthorized" }, 401);
        if (url.pathname === "/admin/codes" && req.method === "POST") {
          const b = await req.json().catch(() => ({}));
          const count = Math.min(Math.max(b.count || 1, 1), 500);
          const codes = [];
          for (let i = 0; i < count; i++) {
            const code = genCode();
            await env.CODES.put("code:" + await codeHash(env, code),
              JSON.stringify({ createdAt: new Date().toISOString(), note: b.note || "" }));
            codes.push(code);
          }
          return json({ ok: true, codes }); // shown once; only hashes stored
        }
        if (url.pathname === "/admin/revoke" && req.method === "POST") {
          const b = await req.json();
          const h = await codeHash(env, b.code);
          const raw = await env.CODES.get("code:" + h);
          if (!raw) return json({ error: "not_found" }, 404);
          const rec = JSON.parse(raw); rec.revoked = true;
          await env.CODES.put("code:" + h, JSON.stringify(rec));
          if (rec.device) await env.CODES.delete("device:" + rec.device);
          return json({ ok: true });
        }
        if (url.pathname === "/admin/release" && req.method === "POST") {
          const m = await req.json();
          if (!m.versionCode || !Array.isArray(m.files)) return json({ error: "bad_manifest" }, 400);
          await env.CODES.put("release:manifest", JSON.stringify(m));
          return json({ ok: true });
        }
      }
      return json({ error: "not_found" }, 404);
    } catch (e) { return json({ error: "server_error" }, 500); }
  }
};

const ADMIN_HTML = `<!doctype html><html lang="ar" dir="rtl"><meta charset="utf-8">
<title>Velira — أكواد التفعيل</title>
<body style="font-family:sans-serif;max-width:560px;margin:40px auto;padding:16px">
<h2>Velira — لوحة أكواد التفعيل</h2>
<label>سر الإدارة <input id="secret" type="password" style="width:100%"></label>
<p><label>العدد <input id="count" type="number" value="1" min="1" max="500"></label>
<button onclick="gen()">توليد أكواد</button></p>
<pre id="out" dir="ltr" style="background:#f4f4f4;padding:12px;white-space:pre-wrap"></pre>
<p><input id="revoke" placeholder="VELIRA-XXXX-XXXX-XXXX" dir="ltr">
<button onclick="rev()">إيقاف كود</button></p>
<script>
const H=()=>({authorization:"Bearer "+document.getElementById("secret").value,"content-type":"application/json"});
async function gen(){const r=await fetch("/admin/codes",{method:"POST",headers:H(),
body:JSON.stringify({count:+document.getElementById("count").value})});
const j=await r.json();document.getElementById("out").textContent=
j.codes?j.codes.join("\\n"):"خطأ: "+j.error;}
async function rev(){const r=await fetch("/admin/revoke",{method:"POST",headers:H(),
body:JSON.stringify({code:document.getElementById("revoke").value})});
document.getElementById("out").textContent=JSON.stringify(await r.json());}
</script></body></html>`;
