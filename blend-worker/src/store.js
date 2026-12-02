/**
 * All database work.
 *
 * Concurrency rules (D1 runs a batch as one transaction):
 *  - checks that guard a write live inside the SQL of that write, never only in JavaScript;
 *  - blends.rev goes up in the same batch as every change that must rebuild the playlist;
 *  - a day's playlist is saved only if rev is still the one it was built from, and an older
 *    build never replaces a newer one. Whoever loses reads the winner's row.
 */

import { ALGO, buildMix, genreWanted, isMeaningfulChange, tasteBasis } from "./engine.js";
import { enrichGenres, readGenres } from "./genres.js";
import { HttpError } from "./http.js";
import { allowedAvatar, MAX_MEMBERS, safeEqual, sha256 } from "./input.js";

const DAY_MS = 86400000;
const KEEP_DAYS = 30;
const TRIES = 6;
const MEMBERS = "SELECT uid, key_hash, name, avatar, joined_at, taste, taste_at FROM members WHERE blend_id=? ORDER BY joined_at ASC, uid ASC";
// The longest-standing member owns the Blend. If they leave, the next one does.
const OWNER = "(SELECT uid FROM members WHERE blend_id=? ORDER BY joined_at ASC, uid ASC LIMIT 1)";

const gone = () => new HttpError(404, "This Blend does not exist any more", "gone");
const stranger = () => new HttpError(404, "You are not in this Blend", "gone");

export async function requireMember(env, id, me) {
  const row = await env.DB.prepare("SELECT key_hash, taste_basis, taste_ver FROM members WHERE blend_id=? AND uid=?")
    .bind(id, me.uid).first();
  if (!row) throw stranger();
  if (!safeEqual(row.key_hash, me.keyHash)) throw new HttpError(403, "Not allowed");
  return row;
}

/** Public handle of a member. The real uid is never sent out. */
export const memberRef = async (blendId, uid) => (await sha256(`${blendId}:${uid}`)).slice(0, 12);

export async function hit(env, bucket, slot) {
  const row = await env.DB.prepare(
    "INSERT INTO rate(bucket, slot, n) VALUES(?,?,1) ON CONFLICT(bucket, slot) DO UPDATE SET n=n+1 RETURNING n",
  ).bind(bucket, slot).first();
  if (row.n === 1) await env.DB.prepare("DELETE FROM rate WHERE slot < ?").bind(slot - 2).run();
  return row.n;
}

/* --------------------------------------------------------- create / join */

export async function create(env, me, profile, body, now, newId, hash) {
  const tz = Number.isFinite(body.tz) ? Math.max(-720, Math.min(840, Math.trunc(body.tz))) : 0;
  const nonce = typeof body.nonce === "string" && /^[A-Za-z0-9-]{8,64}$/.test(body.nonce) ? body.nonce : null;
  const createRef = nonce ? await hash(`${me.uid}:${me.keyHash}:${nonce}`) : null;
  const findEarlier = () => createRef
    ? env.DB.prepare("SELECT id FROM blends WHERE create_ref=?").bind(createRef).first()
    : null;

  for (let attempt = 0; attempt < TRIES; attempt++) {
    const earlier = await findEarlier();
    if (earlier) return earlier.id; // the app is retrying a create that already worked
    const id = newId();
    try {
      await env.DB.batch([
        env.DB.prepare("INSERT INTO blends(id, created_at, tz_min, create_ref) VALUES(?,?,?,?)")
          .bind(id, now, tz, createRef),
        env.DB.prepare("INSERT INTO members(blend_id, uid, key_hash, name, avatar, joined_at) VALUES(?,?,?,?,?,?)")
          .bind(id, me.uid, me.keyHash, profile.name, profile.avatar, now),
      ]);
      return id;
    } catch (e) {
      if (!String(e).includes("UNIQUE")) throw e; // id clash or double tap: try again
    }
  }
  throw new HttpError(500, "Could not make a Blend. Try again");
}

/** Safe to repeat. The member limit is checked by the insert itself, so it cannot be raced. */
export async function join(env, id, me, profile, now) {
  const db = env.DB;
  await db.batch([
    db.prepare(
      `INSERT INTO members(blend_id, uid, key_hash, name, avatar, joined_at)
       SELECT ?,?,?,?,?,?
       WHERE EXISTS(SELECT 1 FROM blends WHERE id=? AND locked=0)
         AND NOT EXISTS(SELECT 1 FROM removed WHERE blend_id=? AND uid=?)
         AND (SELECT COUNT(*) FROM members WHERE blend_id=?) < ?
       ON CONFLICT(blend_id, uid) DO NOTHING`,
    ).bind(id, me.uid, me.keyHash, profile.name, profile.avatar, now, id, id, me.uid, id, MAX_MEMBERS),
    db.prepare(
      "UPDATE blends SET rev=rev+1 WHERE id=? AND EXISTS(SELECT 1 FROM members WHERE blend_id=? AND uid=? AND joined_at=?)",
    ).bind(id, id, me.uid, now),
  ]);

  const [blend, member, removed] = await db.batch([
    db.prepare("SELECT locked FROM blends WHERE id=?").bind(id),
    db.prepare("SELECT key_hash FROM members WHERE blend_id=? AND uid=?").bind(id, me.uid),
    db.prepare("SELECT uid FROM removed WHERE blend_id=? AND uid=?").bind(id, me.uid),
  ]);
  if (member.results[0]) {
    if (!safeEqual(member.results[0].key_hash, me.keyHash)) throw new HttpError(403, "Not allowed");
    return;
  }
  if (!blend.results[0]) throw gone();
  if (removed.results[0]) throw new HttpError(403, "You were removed from this Blend");
  if (blend.results[0].locked) throw new HttpError(403, "This Blend is closed to new people");
  throw new HttpError(409, "This Blend is full");
}

/* ----------------------------------------------------------------- taste */

export async function putTaste(env, id, me, profile, taste, now) {
  const db = env.DB;
  const basis = tasteBasis(taste);
  for (let attempt = 0; attempt < TRIES; attempt++) {
    const row = await requireMember(env, id, me);
    let before = null;
    try { before = row.taste_basis ? JSON.parse(row.taste_basis) : null; } catch {}
    const matters = isMeaningfulChange(before, basis);
    const guard = "EXISTS(SELECT 1 FROM members WHERE blend_id=? AND uid=? AND taste_ver=?)";
    const steps = [];
    if (matters) {
      steps.push(db.prepare(`UPDATE blends SET rev=rev+1 WHERE id=? AND ${guard}`).bind(id, id, me.uid, row.taste_ver));
    }
    steps.push(db.prepare(
      `UPDATE members SET name=?, avatar=?, taste=?, taste_at=?, taste_ver=taste_ver+1,
         taste_basis=COALESCE(?, taste_basis)
       WHERE blend_id=? AND uid=? AND key_hash=? AND taste_ver=?`,
    ).bind(profile.name, profile.avatar, JSON.stringify(taste), now,
      matters ? JSON.stringify(basis) : null, id, me.uid, me.keyHash, row.taste_ver));
    const done = await db.batch(steps);
    if (done[done.length - 1].meta.changes === 1) return;
    // Another upload from this person landed first. Compare against that one.
  }
  throw new HttpError(409, "Blend is busy. Try again");
}

/* ------------------------------------------------- leave / remove / lock */

// Runs after members are deleted, inside the same transaction.
const afterDeparture = (db, id) => [
  db.prepare("UPDATE blends SET rev=rev+1 WHERE id=?").bind(id),
  // Their songs must not stay in stored playlists. Song ids stay for freshness.
  db.prepare("UPDATE daily_mix SET payload='' WHERE blend_id=?").bind(id),
  ...["daily_mix", "removed"].map((table) =>
    db.prepare(`DELETE FROM ${table} WHERE blend_id=? AND NOT EXISTS(SELECT 1 FROM members WHERE blend_id=?)`).bind(id, id)),
  db.prepare("DELETE FROM blends WHERE id=? AND NOT EXISTS(SELECT 1 FROM members WHERE blend_id=?)").bind(id, id),
];

export async function leave(env, id, me) {
  await requireMember(env, id, me);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM members WHERE blend_id=? AND uid=? AND key_hash=?").bind(id, me.uid, me.keyHash),
    ...afterDeparture(env.DB, id),
  ]);
}

async function requireOwner(env, id, me) {
  await requireMember(env, id, me);
  const row = await env.DB.prepare(`SELECT ${OWNER} AS uid`).bind(id).first();
  if (row.uid !== me.uid) throw new HttpError(403, "Only the Blend owner can do this");
}

export async function removeMember(env, id, me, ref, now) {
  await requireOwner(env, id, me);
  const { results } = await env.DB.prepare("SELECT uid FROM members WHERE blend_id=?").bind(id).all();
  let target = null;
  for (const r of results) if ((await memberRef(id, r.uid)) === ref) target = r.uid;
  if (!target) return; // already gone
  if (target === me.uid) throw new HttpError(400, "Use Leave to remove yourself");
  const db = env.DB;
  await db.batch([
    db.prepare(
      `INSERT OR REPLACE INTO removed(blend_id, uid, removed_at) SELECT ?,?,? WHERE ${OWNER} = ?`,
    ).bind(id, target, now, id, me.uid),
    db.prepare(`DELETE FROM members WHERE blend_id=? AND uid=? AND ${OWNER} = ?`).bind(id, target, id, me.uid),
    ...afterDeparture(db, id),
  ]);
}

export async function setLocked(env, id, me, locked) {
  await requireOwner(env, id, me);
  await env.DB.prepare(`UPDATE blends SET locked=? WHERE id=? AND ${OWNER} = ?`)
    .bind(locked ? 1 : 0, id, id, me.uid).run();
}

/* ------------------------------------------------------------------ view */

function readTaste(text) {
  try {
    const t = text ? JSON.parse(text) : null;
    if (t && Array.isArray(t.songs) && Array.isArray(t.artists)) return t;
  } catch {}
  return { songs: [], artists: [] };
}

const people = (blendId, rows) => Promise.all(rows.map(async (r) => ({
  ...r, ref: await memberRef(blendId, r.uid), parsed: readTaste(r.taste),
})));

/** Looks up genres still missing for this Blend. The caller's own artists go first. */
export async function enrich(env, id, now, firstUid) {
  if (!env.LASTFM_API_KEY) return 0;
  try {
    const { results } = await env.DB.prepare(MEMBERS).bind(id).all();
    results.sort((a, b) => (b.uid === firstUid) - (a.uid === firstUid));
    const members = results.map((r, i) => ({ ref: String(i), taste: readTaste(r.taste) }));
    return await enrichGenres(env, genreWanted(members), now);
  } catch (e) {
    console.error("enrich:", e?.message || String(e));
    return 0;
  }
}

export async function view(env, id, me, now) {
  const db = env.DB;
  for (let attempt = 0; attempt < TRIES; attempt++) {
    const head = await db.prepare("SELECT tz_min FROM blends WHERE id=?").bind(id).first();
    if (!head) throw gone();
    await requireMember(env, id, me);
    const day = Math.floor((now + head.tz_min * 60000) / DAY_MS);

    // One transaction, so revision, members and history belong together.
    const [blendQ, memberQ, todayQ, recentQ, weekQ] = await db.batch([
      db.prepare("SELECT rev, locked FROM blends WHERE id=?").bind(id),
      db.prepare(MEMBERS).bind(id),
      db.prepare("SELECT * FROM daily_mix WHERE blend_id=? AND day=?").bind(id, day),
      db.prepare("SELECT day, ids FROM daily_mix WHERE blend_id=? AND day>=? AND day<? ORDER BY day DESC").bind(id, day - 3, day),
      db.prepare("SELECT score FROM daily_mix WHERE blend_id=? AND day<=? AND score IS NOT NULL ORDER BY day DESC LIMIT 1").bind(id, day - 7),
    ]);
    const blend = blendQ.results[0];
    if (!blend) throw gone();
    const members = await people(id, memberQ.results);
    if (!members.some((m) => m.uid === me.uid)) throw stranger();

    const wanted = genreWanted(members.map((m) => ({ ref: m.ref, taste: m.parsed })));
    const genres = await readGenres(db, wanted.map((w) => w.key));
    let gat = 0;
    for (const g of genres.values()) gat = Math.max(gat, g.at);

    let row = todayQ.results[0];
    const usable = row && row.payload && row.rev === blend.rev && row.algo >= ALGO && row.gat >= gat;
    if (!usable) {
      const recentlyShown = new Map();
      for (const r of recentQ.results) {
        for (const songId of JSON.parse(r.ids)) {
          if (!recentlyShown.has(songId)) recentlyShown.set(songId, day - r.day);
        }
      }
      const mix = buildMix({
        blendId: id,
        day,
        members: members.map((m) => ({ ref: m.ref, taste: m.parsed })),
        genres,
        genresEnabled: Boolean(env.LASTFM_API_KEY),
        recentlyShown,
        scoreBefore: weekQ.results[0]?.score ?? null,
      });
      const saved = await db.batch([
        db.prepare(
          `INSERT INTO daily_mix(blend_id, day, rev, algo, gat, score, ids, payload, built_at)
           SELECT ?,?,?,?,?,?,?,?,? WHERE EXISTS(SELECT 1 FROM blends WHERE id=? AND rev=?)
           ON CONFLICT(blend_id, day) DO UPDATE SET
             rev=excluded.rev, algo=excluded.algo, gat=excluded.gat, score=excluded.score,
             ids=excluded.ids, payload=excluded.payload, built_at=excluded.built_at
           WHERE excluded.rev > daily_mix.rev
              OR daily_mix.payload = ''
              OR (excluded.rev = daily_mix.rev AND (excluded.algo > daily_mix.algo OR excluded.gat > daily_mix.gat))`,
        ).bind(id, day, blend.rev, ALGO, gat, mix.score, JSON.stringify(mix.songs.map((s) => s.id)),
          JSON.stringify(mix), now, id, blend.rev),
        db.prepare("DELETE FROM daily_mix WHERE blend_id=? AND day<?").bind(id, day - KEEP_DAYS),
        // Old days only need their song ids and score.
        db.prepare("UPDATE daily_mix SET payload='' WHERE blend_id=? AND day<? AND payload<>''").bind(id, day),
        db.prepare("SELECT * FROM daily_mix WHERE blend_id=? AND day=?").bind(id, day),
      ]);
      row = saved[3].results[0];
      // Someone changed the Blend while we were building: start again from the new state.
      if (!row || !row.payload || row.rev !== blend.rev) continue;
    }
    return shape(env, id, day, blend, members, me, JSON.parse(row.payload));
  }
  throw new HttpError(409, "Blend is busy. Try again");
}

/** Stored mix (member refs) -> what the app gets (member positions, as in v1). */
function shape(env, id, day, blend, members, me, mix) {
  const index = new Map(members.map((m, i) => [m.ref, i]));
  const at = (ref) => index.get(ref);
  const list = (refs) => refs.map(at).filter((i) => i !== undefined);
  const song = (s) => ({ ...s, by: list(s.by) });
  const story = (s) => {
    const out = { ...s };
    if (s.members) out.members = list(s.members);
    if (s.song) out.song = song(s.song);
    if (s.items) out.items = s.items.map((x) => ({ ...x, member: at(x.member) }));
    return out;
  };
  return {
    id,
    day,
    algo: ALGO,
    locked: Boolean(blend.locked),
    max: MAX_MEMBERS,
    members: members.map((m, i) => ({
      ref: m.ref,
      name: m.name,
      avatar: allowedAvatar(env, m.key_hash, m.avatar),
      me: m.uid === me.uid,
      owner: i === 0,
      songs: m.parsed.songs.length,
      tasteAt: m.taste_at || 0,
    })),
    score: mix.score,
    change: mix.change,
    early: mix.early,
    genresInScore: mix.genresInScore,
    pairs: mix.pairs.map((p) => ({ ...p, a: at(p.a), b: at(p.b) })),
    sharedArtists: mix.sharedArtists,
    genres: {
      ...mix.genres,
      shared: mix.genres.shared.map((g) => ({ ...g, members: list(g.members) })),
      members: mix.genres.members.map((g) => ({ ...g, member: at(g.member) })),
    },
    stories: mix.stories.map(story),
    songs: mix.songs.map(song),
  };
}
