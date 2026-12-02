import { HttpError } from "./http.js";
import { ID_RE, MAX_MEMBERS } from "./input.js";

const APP_PACKAGE = "com.example.chord";

export async function invitePage(env, id) {
  if (!ID_RE.test(id)) throw new HttpError(404, "Not found");
  const blend = await env.DB.prepare("SELECT id, locked FROM blends WHERE id=?").bind(id).first();
  const { results } = blend
    ? await env.DB.prepare("SELECT name FROM members WHERE blend_id=? ORDER BY joined_at ASC, uid ASC LIMIT 8").bind(id).all()
    : { results: [] };
  const who = results.slice(0, 3).map((r) => esc(r.name)).join(", ");
  const intent = `intent://blend/join/${id}#Intent;scheme=chord;package=${APP_PACKAGE};end`;
  let card;
  if (!blend) {
    card = `<h1>This Blend is gone</h1><p>The invite is no longer valid. Ask your friend for a new one.</p>`;
  } else if (blend.locked || results.length >= MAX_MEMBERS) {
    card = `<h1>This Blend is ${blend.locked ? "closed" : "full"}</h1><p>Ask your friend to make room or start a new one.</p>`;
  } else {
    card = `<h1>You're invited to a Blend</h1><p>${who ? `${who} wants to mix music tastes with you.` : "Mix your music taste with a friend."}</p>
<a class="btn" href="${intent}">Open in Chord</a>
<p>Or open Chord &gt; Blend &gt; Join and type:</p><div class="code">${id}</div>`;
  }
  const html = `<!doctype html><html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Join a Blend on Chord</title>
<style>
 body{margin:0;min-height:100vh;display:grid;place-items:center;background:#0b0b0f;color:#fff;font-family:system-ui,sans-serif}
 .card{max-width:360px;margin:24px;padding:28px;border-radius:24px;background:#17171f;text-align:center}
 h1{font-size:22px;font-weight:600;margin:0 0 8px}p{color:#b6b6c2;margin:6px 0}
 a.btn{display:block;margin:20px 0 10px;padding:14px;border-radius:50px;background:#fff;color:#000;font-weight:600;text-decoration:none}
 .code{font:600 26px ui-monospace,monospace;letter-spacing:4px;margin:10px 0;color:#fff}
</style></head><body><div class="card">
${card}
</div></body></html>`;
  return new Response(html, {
    headers: {
      "content-type": "text/html; charset=utf-8",
      "cache-control": "no-store",
      "referrer-policy": "no-referrer",
      "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'",
    },
  });
}

function esc(s) {
  return String(s).replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
}
