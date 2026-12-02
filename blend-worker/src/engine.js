/**
 * The Blend itself. Pure functions: same input, same output. No database, no network.
 *
 * Every song in the playlist comes from at least one member's taste. Nothing is invented here.
 */

import { clusterSongs, cmp, durationsAgree, normText, splitArtists } from "./identity.js";

export const ALGO = 2;
export const PLAYLIST_SIZE = 60;
const MAX_SHARED_FIRST = 20;
const SOLO_CAP_AFTER_RUNOUT = 25; // nobody takes over when a friend has little music
const ARTIST_CAP = 3;
const MIN_QUALIFIED = 20;
const MIN_SONGS_FOR_SCORE = 5;
const EARLY_BELOW = 15;
const COVERAGE_NEEDED = 0.5; // share of a person's listening that has genre data
const GENRE_ARTISTS_NEEDED = 3;
const GENRE_IS_YOURS = 0.1;
const FRESH_PENALTY = { 1: 0.7, 2: 0.45, 3: 0.25 };
const WEIGHTS = { artists: 0.45, songs: 0.25, recent: 0.1, genres: 0.2 };

/* --------------------------------------------------------------- members */

function normalise(map) {
  let sum = 0;
  for (const v of map.values()) sum += v;
  if (sum <= 0) return new Map();
  return new Map([...map].map(([k, v]) => [k, v / sum]));
}

const add = (map, k, v) => map.set(k, (map.get(k) || 0) + v);

export function prepareMember(ref, taste) {
  const ordered = [...(taste?.songs || [])].sort((x, y) => y.w - x.w);
  const maxW = ordered.length ? ordered[0].w : 0;
  const qualified = ordered.filter((s) => s.f === 1 || s.p === undefined || s.p >= 2).length;
  const songs = ordered.map((s, i) => ({
    ...s,
    // Half "how much", half "how high in your list", so one obsession does not drown the rest.
    aff: 0.5 * (maxW > 0 ? s.w / maxW : 0) + 0.5 * (1 - i / ordered.length),
    // A single play is not really "yours", unless there is not much else to go on.
    counts: qualified < MIN_QUALIFIED || s.f === 1 || s.p === undefined || s.p >= 2,
  }));

  const names = new Map();
  const fromList = new Map();
  for (const a of taste?.artists || []) {
    const parts = splitArtists(a.n);
    for (const name of parts) {
      const key = normText(name);
      if (!names.has(key)) names.set(key, name);
      add(fromList, key, a.w / parts.length);
    }
  }
  const fromSongs = new Map();
  const recent = new Map();
  for (const s of songs) {
    const parts = splitArtists(s.a);
    parts.forEach((name, i) => {
      const key = normText(name);
      if (!names.has(key)) names.set(key, name);
      add(fromSongs, key, i === 0 ? s.aff : s.aff / 2);
      if (s.r > 0 && i === 0) add(recent, key, s.r);
    });
  }
  let artists = normalise(fromList);
  if (!artists.size) artists = normalise(fromSongs);
  return { ref, songs, artists, recent: normalise(recent), names, genres: null };
}

/** Genre mix of one person, or null when too little of their music has genre data. */
export function genreProfile(artists, genreRows) {
  const mix = new Map();
  let covered = 0, count = 0;
  for (const [key, p] of artists) {
    const list = genreRows.get(key)?.genres;
    if (!list?.length) continue;
    const total = list.reduce((n, [, c]) => n + c, 0);
    for (const [g, c] of list) add(mix, g, (p * c) / total);
    covered += p;
    count++;
  }
  if (covered < COVERAGE_NEEDED - 1e-9 || count < GENRE_ARTISTS_NEEDED) return null;
  return { mix: normalise(mix), coverage: Math.min(1, covered) };
}

/* ----------------------------------------------------------------- match */

/** Overlap of two distributions, 0 (nothing in common) to 1 (identical). */
export function overlap(p, q) {
  let sum = 0;
  for (const [k, v] of p) {
    const w = q.get(k);
    if (w) sum += Math.sqrt(v * w);
  }
  return Math.min(1, sum);
}

export function pairMatch(i, j, members, clusters) {
  const a = members[i], b = members[j];
  if (a.songs.length < MIN_SONGS_FOR_SCORE || b.songs.length < MIN_SONGS_FOR_SCORE) return null;
  let both = 0, sumA = 0, sumB = 0;
  for (const c of clusters) {
    const x = c.owners.get(i), y = c.owners.get(j);
    if (x) sumA += x.aff;
    if (y) sumB += y.aff;
    if (x && y) both += Math.min(x.aff, y.aff);
  }
  const parts = {
    artists: overlap(a.artists, b.artists),
    songs: Math.min(1, both / Math.min(sumA, sumB)),
  };
  if (a.recent.size && b.recent.size) parts.recent = overlap(a.recent, b.recent);
  if (a.genres && b.genres) parts.genres = overlap(a.genres.mix, b.genres.mix);
  let x = 0, weight = 0;
  for (const [name, value] of Object.entries(parts)) {
    x += WEIGHTS[name] * value;
    weight += WEIGHTS[name];
  }
  return {
    score: Math.round(100 * Math.pow(Math.min(1, x / weight), 0.6)),
    early: Math.min(a.songs.length, b.songs.length) < EARLY_BELOW,
    basis: Object.keys(parts),
  };
}

/* -------------------------------------------------------------- playlist */

/** Small stable hash -> [0,1). */
export function rand01(str) {
  let h = 2166136261;
  for (let i = 0; i < str.length; i++) {
    h ^= str.charCodeAt(i);
    h = Math.imul(h, 16777619);
  }
  h ^= h >>> 15;
  h = Math.imul(h, 2246822519);
  h ^= h >>> 13;
  return (h >>> 0) / 4294967296;
}

export function selectPlaylist({ blendId, day, members, clusters, recentlyShown = new Map() }) {
  const topShare = members.map((m) => Math.max(0, ...m.artists.values()));
  const penalty = (c) => Math.max(0, ...c.ids.map((id) => FRESH_PENALTY[recentlyShown.get(id)] || 0));
  const jitter = (c) => rand01(`${blendId}:${day}:${c.id}`);

  const shared = [];
  const solo = members.map(() => []);
  for (const c of clusters) {
    const by = [...c.owners].filter(([, s]) => s.counts).map(([i]) => i).sort((x, y) => x - y);
    if (by.length >= 2) {
      const harmonic = by.length / by.reduce((n, i) => n + 1 / Math.max(0.01, c.owners.get(i).aff), 0);
      shared.push({ c, by, value: harmonic - 0.5 * penalty(c) + 0.1 * jitter(c) });
    } else if (by.length === 1) {
      const i = by[0];
      const artist = c.artistKeys[0];
      // Small lift for songs likely to land with the others too.
      let bridge = 0, fit = 0;
      members.forEach((other, j) => {
        if (j === i) return;
        if (artist && topShare[j]) bridge = Math.max(bridge, (other.artists.get(artist) || 0) / topShare[j]);
        const own = members[i].artistGenres?.get(artist);
        if (own && other.genres) fit = Math.max(fit, overlap(own, other.genres.mix));
      });
      solo[i].push({
        c, by,
        value: c.owners.get(i).aff + 0.15 * bridge + 0.1 * fit - penalty(c) + 0.2 * jitter(c),
      });
    }
  }
  const byValue = (x, y) => y.by.length - x.by.length || y.value - x.value || cmp(x.c.id, y.c.id);
  shared.sort(byValue);
  solo.forEach((list) => list.sort((x, y) => y.value - x.value || cmp(x.c.id, y.c.id)));

  const picked = [];
  const picks = members.map(() => 0);
  const soloPicks = members.map(() => 0);
  const artistCount = new Map();
  const recordings = new Map();
  const isRepeat = (c) => c.rk && (recordings.get(c.rk) || []).some((d) => durationsAgree(d, c.d));
  const take = (item) => {
    picked.push(item);
    for (const i of item.by) picks[i]++;
    if (item.by.length === 1) soloPicks[item.by[0]]++;
    const artist = item.c.artistKeys[0];
    if (artist) add(artistCount, artist, 1);
    if (item.c.rk) recordings.set(item.c.rk, [...(recordings.get(item.c.rk) || []), item.c.d]);
  };

  const spare = [];
  for (const item of shared) {
    if (picked.length < MAX_SHARED_FIRST && !isRepeat(item.c)) take(item);
    else spare.push(item);
  }

  const turnOrder = members.map((m) => rand01(`${blendId}:${day}:turn:${m.ref}`));
  const active = members.map((m, i) => i).filter((i) => members[i].songs.length > 0);
  while (picked.length < PLAYLIST_SIZE) {
    for (const i of active) solo[i] = solo[i].filter((x) => !isRepeat(x.c));
    const someoneRanOut = active.some((i) => solo[i].length === 0);
    const next = active
      .filter((i) => solo[i].length && !(someoneRanOut && soloPicks[i] >= SOLO_CAP_AFTER_RUNOUT))
      .sort((x, y) => picks[x] - picks[y] || turnOrder[x] - turnOrder[y])[0];
    if (next === undefined) break;
    const list = solo[next];
    const used = (x) => artistCount.get(x.c.artistKeys[0]) || 0;
    let at = list.findIndex((x) => used(x) < ARTIST_CAP);
    if (at < 0) {
      // Not enough variety left: take the least repeated artist.
      at = 0;
      for (let k = 1; k < list.length; k++) if (used(list[k]) < used(list[at])) at = k;
    }
    take(list.splice(at, 1)[0]);
  }

  // Very similar people: fill the rest with more of what they share.
  for (const item of spare) {
    if (picked.length >= PLAYLIST_SIZE) break;
    if (!isRepeat(item.c)) take(item);
  }
  return arrange(picked);
}

/** Spreads shared songs out, avoids one artist twice in a row and long runs of one person. */
function arrange(picked) {
  const shared = picked.filter((x) => x.by.length > 1);
  const solo = picked.filter((x) => x.by.length === 1);
  const n = picked.length;
  const slots = new Set(shared.map((_, i) => Math.floor(((i + 0.5) * n) / shared.length)));
  const out = [];
  const fits = (x) => {
    const prev = out[out.length - 1], before = out[out.length - 2];
    if (prev && x.c.artistKeys[0] && prev.c.artistKeys[0] === x.c.artistKeys[0]) return false;
    if (before && x.by.length === 1 && prev.by.length === 1 && before.by.length === 1 &&
      prev.by[0] === x.by[0] && before.by[0] === x.by[0]) return false;
    return true;
  };
  while (out.length < n) {
    const [first, second] = slots.has(out.length) ? [shared, solo] : [solo, shared];
    let list = first, at = first.findIndex(fits);
    if (at < 0) {
      list = second;
      at = second.findIndex(fits);
    }
    if (at < 0) {
      list = first.length ? first : second;
      at = 0;
    }
    out.push(list.splice(at, 1)[0]);
  }
  return out;
}

/* ------------------------------------------------------------- summaries */

function genreSummary(members, enabled) {
  const withTaste = members.filter((m) => m.songs.length);
  const known = withTaste.filter((m) => m.genres);
  const status = known.length === 0 ? (enabled ? "unavailable" : "off")
    : known.length < withTaste.length ? "partial" : "ready";
  const tally = new Map();
  for (const m of known) {
    for (const [g, share] of m.genres.mix) {
      if (share < GENRE_IS_YOURS) continue;
      const e = tally.get(g) || { name: g, members: [], low: 1, sum: 0 };
      e.members.push(m.ref);
      e.low = Math.min(e.low, share);
      e.sum += share;
      tally.set(g, e);
    }
  }
  const shared = [...tally.values()]
    .filter((e) => e.members.length >= 2)
    .sort((a, b) => b.members.length - a.members.length || b.low - a.low || b.sum - a.sum || cmp(a.name, b.name))
    .slice(0, 5)
    .map((e) => ({ name: e.name, members: e.members }));
  return {
    status,
    source: "Last.fm",
    shared,
    members: known.map((m) => ({
      member: m.ref,
      coverage: Math.round(m.genres.coverage * 100),
      top: [...m.genres.mix].sort((a, b) => b[1] - a[1] || cmp(a[0], b[0])).slice(0, 3)
        .map(([name, share]) => ({ name, share: Math.round(share * 100) })),
    })),
  };
}

function artistSummary(members, clusters) {
  const tally = new Map();
  for (const m of members) {
    for (const [key, p] of m.artists) {
      if (p < 0.02) continue;
      const e = tally.get(key) || { key, name: m.names.get(key) || key, members: [], low: 1, sum: 0 };
      e.members.push(m.ref);
      e.low = Math.min(e.low, p);
      e.sum += p;
      tally.set(key, e);
    }
  }
  const thumb = (key) => clusters.find((c) => c.artistKeys[0] === key && c.th)?.th || "";
  return [...tally.values()]
    .filter((e) => e.members.length >= 2)
    .sort((a, b) => b.members.length - a.members.length || b.low - a.low || b.sum - a.sum || cmp(a.key, b.key))
    .slice(0, 6)
    .map((e) => ({ name: e.name, members: e.members, th: thumb(e.key) }));
}

/** For each person, the artist that is most theirs compared with everyone else. */
function differences(members, clusters) {
  const active = members.filter((m) => m.songs.length >= MIN_SONGS_FOR_SCORE);
  if (active.length < 2) return [];
  return active.flatMap((m) => {
    let best = null, gap = 0.05;
    for (const [key, p] of m.artists) {
      const others = Math.max(0, ...active.filter((o) => o !== m).map((o) => o.artists.get(key) || 0));
      if (p - others > gap) {
        gap = p - others;
        best = key;
      }
    }
    if (!best) return [];
    const genre = m.genres
      ? [...m.genres.mix]
        .filter(([g, share]) => share >= GENRE_IS_YOURS &&
          active.every((o) => o === m || (o.genres && (o.genres.mix.get(g) || 0) < GENRE_IS_YOURS)))
        .sort((a, b) => b[1] - a[1])[0]?.[0] || null
      : null;
    return [{
      member: m.ref,
      artist: m.names.get(best) || best,
      th: clusters.find((c) => c.artistKeys[0] === best && c.th)?.th || "",
      genre,
    }];
  });
}

const publicSong = (item, members) => ({
  id: item.c.id,
  t: item.c.t,
  a: item.c.a,
  th: item.c.th || "",
  by: item.by.map((i) => members[i].ref),
  m: item.c.match,
});

/* ----------------------------------------------------------------- build */

/**
 * input: { blendId, day, members: [{ref, taste}], genres: Map(artistKey -> {genres}),
 *          genresEnabled, recentlyShown: Map(songId -> daysAgo), scoreBefore }
 * Members are referred to by `ref` in the result.
 */
export function buildMix({
  blendId, day, members: raw, genres = new Map(), genresEnabled = false,
  recentlyShown = new Map(), scoreBefore = null,
}) {
  const members = raw.map((m) => prepareMember(m.ref, m.taste));
  for (const m of members) {
    m.genres = genreProfile(m.artists, genres);
    // Per artist genre mix, used to find songs that suit the others. Only for known profiles.
    if (m.genres) {
      m.artistGenres = new Map();
      for (const key of m.artists.keys()) {
        const list = genres.get(key)?.genres;
        if (!list?.length) continue;
        m.artistGenres.set(key, normalise(new Map(list)));
      }
    }
  }
  const clusters = clusterSongs(members);

  const pairs = [];
  for (let i = 0; i < members.length; i++) {
    for (let j = i + 1; j < members.length; j++) {
      const p = pairMatch(i, j, members, clusters);
      if (p) pairs.push({ a: members[i].ref, b: members[j].ref, ...p });
    }
  }
  const score = pairs.length ? Math.round(pairs.reduce((n, p) => n + p.score, 0) / pairs.length) : null;
  const withGenres = pairs.filter((p) => p.basis.includes("genres")).length;

  const playlist = selectPlaylist({ blendId, day, members, clusters, recentlyShown });
  const songs = playlist.map((item) => publicSong(item, members));

  const summary = genreSummary(members, genresEnabled);
  const artists = artistSummary(members, clusters);

  const together = clusters
    .map((c) => {
      const by = [...c.owners].filter(([, s]) => s.counts).map(([i]) => i);
      const harmonic = by.length / by.reduce((n, i) => n + 1 / Math.max(0.01, c.owners.get(i).aff), 0);
      return { c, by, harmonic };
    })
    .filter((x) => x.by.length >= 2)
    .sort((a, b) => b.by.length - a.by.length || b.harmonic - a.harmonic || cmp(a.c.id, b.c.id))[0];

  const stories = [];
  const change = score !== null && scoreBefore !== null ? score - scoreBefore : null;
  if (score !== null) {
    stories.push({ type: "match", score, change, early: pairs.every((p) => p.early) });
  }
  if (together) stories.push({ type: "song", song: publicSong(together, members) });
  if (artists.length) stories.push({ type: "artist", ...artists[0] });
  if (summary.shared.length) stories.push({ type: "genre", ...summary.shared[0], of: summary.members.length });
  const differ = differences(members, clusters);
  if (differ.length) stories.push({ type: "differ", items: differ });
  if (songs.length && members.filter((m) => m.songs.length).length >= 2) {
    stories.push({
      type: "added",
      total: songs.length,
      items: members.map((m) => ({ member: m.ref, count: songs.filter((s) => s.by.includes(m.ref)).length })),
    });
  }

  return {
    score,
    change,
    early: pairs.length > 0 && pairs.every((p) => p.early),
    genresInScore: withGenres === 0 ? "none" : withGenres === pairs.length ? "all" : "some",
    pairs,
    sharedArtists: artists.map((a) => a.name),
    genres: summary,
    stories,
    songs,
  };
}

/** The artists whose genres are worth looking up, most important first, fair across people. */
export function genreWanted(rawMembers, perMember = 20) {
  const lists = rawMembers.map((m) => {
    const p = prepareMember(m.ref, m.taste);
    return [...p.artists]
      .sort((a, b) => b[1] - a[1] || cmp(a[0], b[0]))
      .slice(0, perMember)
      .map(([key]) => ({ key, name: p.names.get(key) || key }));
  });
  const out = new Map();
  for (let i = 0; i < perMember; i++) {
    for (const list of lists) if (list[i] && !out.has(list[i].key)) out.set(list[i].key, list[i]);
  }
  return [...out.values()];
}

/* ------------------------------------------------- when is a change real? */

/** Compact picture of a taste, kept to decide whether a later upload matters. */
export function tasteBasis(taste) {
  const m = prepareMember("", taste);
  const total = m.songs.reduce((n, s) => n + s.aff, 0) || 1;
  return {
    s: m.songs.map((s) => [s.id, round4(s.aff / total)]),
    a: [...m.artists].map(([k, v]) => [k, round4(v)]),
    f: m.songs.filter((s) => s.f === 1).map((s) => s.id),
  };
}

const round4 = (n) => Math.round(n * 10000) / 10000;

/** Half the summed difference of two distributions: 0 = same, 1 = nothing in common. */
function distance(x, y) {
  const a = new Map(x), b = new Map(y);
  let sum = 0;
  for (const k of new Set([...a.keys(), ...b.keys()])) sum += Math.abs((a.get(k) || 0) - (b.get(k) || 0));
  return sum / 2;
}

export function isMeaningfulChange(before, after) {
  if (!before) return true;
  if ((before.s.length === 0) !== (after.s.length === 0)) return true;
  const known = new Set(before.s.map(([id]) => id));
  const newNearTop = after.s.slice(0, 20).filter(([id]) => !known.has(id)).length;
  const favs = new Set(before.f);
  const newFavs = after.f.filter((id) => !favs.has(id)).length;
  return newNearTop >= 3 || newFavs >= 3 || distance(before.s, after.s) >= 0.12 || distance(before.a, after.a) >= 0.1;
}
