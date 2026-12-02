/**
 * Artist genres from Last.fm, looked up by the server and cached in D1.
 *
 * Last.fm tags are written by listeners, so most are not genres ("seen live", "female
 * vocalists", country names). Only tags on the list below count, and only when enough
 * listeners used them. No key or no data means no genre claim at all.
 *
 * Needs the Worker secret LASTFM_API_KEY. Last.fm asks for credit and a link back.
 */

import { normText } from "./identity.js";

export const MIN_TAG_STRENGTH = 10; // Last.fm tag count is 0..100
const MAX_GENRES_PER_ARTIST = 4;
const TTL_FOUND = 30 * 86400000;
const TTL_EMPTY = 7 * 86400000;
export const LOOKUPS_PER_REQUEST = 12; // stays well inside the Worker subrequest limit
const PARALLEL = 4;
const TIMEOUT_MS = 2500;
const API = "https://ws.audioscrobbler.com/2.0/";

// canonical name -> other spellings
const GENRES = {
  "Pop": [], "Indie Pop": [], "Synthpop": ["synth pop"], "Dream Pop": [], "Hyperpop": [], "Art Pop": [],
  "K-Pop": ["kpop", "korean pop"], "J-Pop": ["jpop", "japanese pop"], "City Pop": [], "Mandopop": [], "Cantopop": [],
  "OPM": [], "Latin Pop": [], "Britpop": [], "Indian Pop": ["indipop", "indi pop", "hindi pop"],
  "Rock": [], "Indie Rock": [], "Alternative Rock": ["alt rock"], "Hard Rock": [], "Classic Rock": [],
  "Pop Rock": [], "Soft Rock": [], "Progressive Rock": ["prog rock"], "Psychedelic Rock": [], "J-Rock": ["jrock"],
  "Grunge": [], "Shoegaze": [], "Post-Punk": ["postpunk"], "Punk": ["punk rock"], "Pop Punk": [], "Emo": [],
  "Indie": [], "Alternative": [], "Metal": [], "Heavy Metal": [], "Metalcore": [], "Death Metal": [],
  "Black Metal": [], "Nu Metal": [],
  "Hip Hop": ["hiphop", "rap"], "Trap": [], "Drill": [], "Phonk": [], "Desi Hip Hop": ["desi rap", "indian hip hop", "hindi rap"],
  "R&B": ["rnb", "r and b", "r b", "contemporary r b"], "Soul": [], "Neo-Soul": ["neo soul"], "Funk": [], "Disco": [], "Gospel": [],
  "Electronic": ["electronica"], "Dance": [], "EDM": [], "House": [], "Deep House": [], "Techno": [], "Trance": [],
  "Psytrance": ["psy trance", "goa trance"], "Dubstep": [], "Drum and Bass": ["dnb", "drum n bass"], "Ambient": [],
  "Lo-Fi": ["lofi", "lo fi hip hop"], "Chillout": ["chill out"], "Synthwave": ["retrowave"],
  "Folk": [], "Indie Folk": [], "Singer-Songwriter": [], "Country": [], "Blues": [], "Jazz": [],
  "Classical": [], "Reggae": [], "Ska": [], "Reggaeton": [], "Latin": [], "Salsa": [], "Bossa Nova": [],
  "Afrobeats": ["afrobeat"], "Afropop": [], "Amapiano": [],
  "Bollywood": ["filmi", "hindi film music"], "Indian Film": ["kollywood", "tollywood", "indian film music", "tamil film music"],
  "Punjabi": ["punjabi pop"], "Bhangra": [], "Sufi": [], "Ghazal": ["ghazals"], "Qawwali": [], "Devotional": ["bhajan", "bhakti"],
  "Carnatic": [], "Hindustani Classical": ["indian classical"],
  "Anime": [], "Soundtrack": ["ost"],
};

const LOOKUP = new Map();
for (const [name, aliases] of Object.entries(GENRES)) {
  for (const word of [name, ...aliases]) LOOKUP.set(normText(word), name);
}

/** Raw Last.fm tags [{name,count}] -> [[genre, strength]], strongest first. */
export function pickGenres(tags) {
  const best = new Map();
  for (const tag of Array.isArray(tags) ? tags : []) {
    const genre = LOOKUP.get(normText(tag?.name));
    const count = Math.min(100, Number(tag?.count) || 0);
    if (genre && count >= MIN_TAG_STRENGTH) best.set(genre, Math.max(count, best.get(genre) || 0));
  }
  return [...best].sort((a, b) => b[1] - a[1]).slice(0, MAX_GENRES_PER_ARTIST);
}

/** Cached rows for these artists. One query, whatever the list size. */
export async function readGenres(db, keys) {
  if (!keys.length) return new Map();
  const { results } = await db
    .prepare("SELECT artist_key, genres, fetched_at FROM artist_genres WHERE artist_key IN (SELECT value FROM json_each(?))")
    .bind(JSON.stringify(keys))
    .all();
  const out = new Map();
  for (const r of results) {
    let genres = [];
    try { genres = JSON.parse(r.genres); } catch {}
    out.set(r.artist_key, { genres, at: r.fetched_at });
  }
  return out;
}

/**
 * Looks up artists that are missing or old. wanted: [{key,name}] most important first.
 * Never throws. Returns how many rows were saved.
 */
export async function enrichGenres(env, wanted, now) {
  const apiKey = env.LASTFM_API_KEY;
  if (!apiKey || !wanted.length) return 0;
  try {
    const cached = await readGenres(env.DB, wanted.map((w) => w.key));
    const due = wanted
      .filter((w) => {
        const row = cached.get(w.key);
        return !row || now - row.at > (row.genres.length ? TTL_FOUND : TTL_EMPTY);
      })
      .slice(0, LOOKUPS_PER_REQUEST);

    const found = [];
    let stop = false;
    for (let i = 0; i < due.length && !stop; i += PARALLEL) {
      await Promise.all(due.slice(i, i + PARALLEL).map(async (artist) => {
        const res = await lookup(env, apiKey, artist.name);
        if (res.stop) stop = true;
        if (res.genres) found.push([artist.key, JSON.stringify(res.genres)]);
      }));
    }
    if (!found.length) return 0;
    await env.DB.prepare(
      `INSERT INTO artist_genres(artist_key, genres, source, fetched_at)
       SELECT json_extract(value, '$[0]'), json_extract(value, '$[1]'), 'lastfm', ? FROM json_each(?) WHERE 1
       ON CONFLICT(artist_key) DO UPDATE SET genres=excluded.genres, fetched_at=excluded.fetched_at`,
    ).bind(now, JSON.stringify(found)).run();
    return found.length;
  } catch (e) {
    console.error("genres:", e?.message || String(e));
    return 0;
  }
}

/** {genres} = answer worth caching, {} = try again later, {stop} = stop asking for now. */
async function lookup(env, apiKey, name) {
  const url = `${API}?method=artist.gettoptags&autocorrect=1&format=json&artist=${encodeURIComponent(name)}&api_key=${encodeURIComponent(apiKey)}`;
  try {
    const doFetch = env.FETCH || fetch;
    const r = await doFetch(url, {
      headers: { "User-Agent": "ChordBlend/2.0" },
      signal: AbortSignal.timeout(TIMEOUT_MS),
    });
    const body = await r.json();
    if (body.error === 6) return { genres: [] }; // artist unknown to Last.fm
    if (body.error === 29 || body.error === 10 || body.error === 26 || r.status === 429) return { stop: true };
    if (body.error || !r.ok) return {};
    return { genres: pickGenres(body.toptags?.tag) };
  } catch {
    return {};
  }
}
