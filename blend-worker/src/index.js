/**
 * Chord Blend server, v2. One Cloudflare Worker + one D1 database.
 *
 * What it stores: a blend id, each member's display name, avatar id, a hash of their secret key,
 * a small "taste" snapshot (top songs and artists with weights), the playlist of recent days,
 * and a shared artist -> genre cache. Never YouTube or Last.fm logins, never full play history.
 *
 * Auth: the app sends X-Uid and X-Key headers. We keep only sha256(key).
 *
 * API (JSON). v1 apps keep working: v2 only adds fields.
 *   POST   /blend                     {name, avatar, tz?, nonce?}     -> {id}
 *   POST   /blend/:id/join            {name, avatar}                  -> view
 *   PUT    /blend/:id/taste           {name, avatar, songs, artists}  -> view
 *   GET    /blend/:id                                                 -> view
 *   DELETE /blend/:id/me                                              -> {ok}
 *   DELETE /blend/:id/members/:ref    owner only                      -> view
 *   POST   /blend/:id/lock            owner only {locked}             -> view
 *   GET    /j/:id                     invite web page (opens the app)
 */

import { HttpError, json, text } from "./http.js";
import { invitePage } from "./invite.js";
import { cleanProfile, cleanTaste, readJson, identity, sha256, newId, ID_RE } from "./input.js";
import * as store from "./store.js";

export default {
  async fetch(request, env, ctx) {
    try {
      return await route(request, env, ctx);
    } catch (e) {
      if (e instanceof HttpError) return json({ error: e.message, reason: e.reason }, e.status);
      console.error(e && e.stack ? e.stack : String(e));
      return json({ error: "Server error" }, 500);
    }
  },
};

async function route(request, env, ctx) {
  const url = new URL(request.url);
  const parts = url.pathname.split("/").filter(Boolean);
  const method = request.method;
  const now = env.NOW ? env.NOW() : Date.now();

  if (parts.length === 0) return text("chord-blend ok");
  if (parts[0] === "j" && parts.length === 2 && method === "GET") {
    return invitePage(env, parts[1].toUpperCase());
  }
  if (parts[0] !== "blend") throw new HttpError(404, "Not found");

  const me = await identity(request);

  if (parts.length === 1 && method === "POST") {
    await limit(env, request, "create", 10, now);
    const body = await readJson(request);
    return json({ id: await store.create(env, me, cleanProfile(body), body, now, newId, sha256) });
  }

  const id = (parts[1] || "").toUpperCase();
  if (!ID_RE.test(id)) throw new HttpError(400, "Bad Blend code");
  const action = parts[2];
  const view = async () => json(await store.view(env, id, me, now));

  if (parts.length === 2 && method === "GET") {
    const result = await view();
    // Fill in missing genres after answering. They show up on the next refresh.
    ctx?.waitUntil?.(store.enrich(env, id, now));
    return result;
  }

  if (parts.length === 3 && action === "join" && method === "POST") {
    await limit(env, request, "join", 30, now);
    await store.join(env, id, me, cleanProfile(await readJson(request)), now);
    return view();
  }

  if (parts.length === 3 && action === "taste" && method === "PUT") {
    await store.requireMember(env, id, me);
    const body = await readJson(request);
    await store.putTaste(env, id, me, cleanProfile(body), cleanTaste(body), now);
    await store.enrich(env, id, now, me.uid);
    return view();
  }

  if (parts.length === 3 && action === "me" && method === "DELETE") {
    await store.leave(env, id, me);
    return json({ ok: true });
  }

  if (parts.length === 4 && action === "members" && method === "DELETE") {
    await store.removeMember(env, id, me, parts[3], now);
    return view();
  }

  if (parts.length === 3 && action === "lock" && method === "POST") {
    const body = await readJson(request);
    if (typeof body.locked !== "boolean") throw new HttpError(400, "Say locked true or false");
    await store.setLocked(env, id, me, body.locked);
    return view();
  }

  throw new HttpError(404, "Not found");
}

/** Per network, per hour. Stops code guessing and mass creation. */
async function limit(env, request, action, max, now) {
  const ip = request.headers.get("CF-Connecting-IP");
  if (!ip) return; // only missing outside Cloudflare
  const bucket = `${action}:${(await sha256(ip)).slice(0, 20)}`;
  const n = await store.hit(env, bucket, Math.floor(now / 3600000));
  if (n > max) throw new HttpError(429, "Too many tries. Wait a while and try again");
}
