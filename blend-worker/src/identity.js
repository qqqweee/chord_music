/**
 * Who is a song, and who is an artist.
 *
 * A song's identity is its provider id (the YouTube video id). Two different ids are only
 * treated as the same recording when title AND the full artist set match exactly after light
 * clean-up. Version words (Live, Remix, Acoustic, Slowed...) are kept, so those stay apart.
 */

const DURATION_SLACK_SEC = 3;

/** Lowercase letters, marks and digits. Marks stay, so Indic vowel signs are not lost. */
export function normText(s) {
  return String(s ?? "")
    .normalize("NFKC")
    .replace(/\p{Cf}+/gu, "")
    .toLowerCase()
    .replace(/[^\p{L}\p{M}\p{N}]+/gu, " ")
    .trim();
}

// Only labels that say "official" are noise. Everything else may name a different version.
const TITLE_NOISE = /[([]\s*official\s+(?:(?:music|lyric|lyrics|hd|4k)\s+)?(?:video|audio|visuali[sz]er)\s*[)\]]/giu;

export function titleKey(title) {
  return normText(String(title ?? "").replace(TITLE_NOISE, " "));
}

const META = /^(?:song|video|single|album|ep|\d+:\d{2}(?::\d{2})?|[\d.,]+\s*[kmb]?\s*(?:views|plays))$/i;

/** Display names, first one is the primary artist. */
export function splitArtists(raw) {
  const segment = String(raw ?? "")
    .split(/[•·]/)
    .map((p) => p.trim())
    .find((p) => p && !META.test(p));
  if (!segment) return [];
  const clean = segment.replace(/\s+-\s+topic$/i, "");
  // "A, B & C" is a list. A lone "A & B" may be one band name, so it stays whole.
  const splitter = clean.includes(",")
    ? /\s*(?:,|&|\bfeat\.\s|\bft\.\s|\bfeaturing\s)\s*/i
    : /\s*(?:\bfeat\.\s|\bft\.\s|\bfeaturing\s)\s*/i;
  const seen = new Set();
  const out = [];
  for (const part of clean.split(splitter)) {
    const name = part.replace(/^[([\s]+|[)\]\s]+$/g, "");
    const key = normText(name);
    if (key && !seen.has(key)) {
      seen.add(key);
      out.push(name);
    }
  }
  return out;
}

/** Fallback identity. null when there is not enough to be sure. */
export function recordingKey(title, artistNames) {
  const t = titleKey(title);
  const a = artistNames.map(normText).filter(Boolean).sort();
  return t && a.length ? `${t}|${a.join("+")}` : null;
}

export function durationsAgree(a, b) {
  return !(a > 0 && b > 0) || Math.abs(a - b) <= DURATION_SLACK_SEC;
}

/**
 * Groups every member's songs into recordings.
 * Input: [{ songs: [{id,t,a,th,d,aff,counts}] }]. Output: list of
 * { id, ids, t, a, th, d, artists, artistKeys, rk, match, owners: Map(memberIndex -> song) }.
 */
export function clusterSongs(members) {
  const byId = new Map();
  members.forEach((m, i) => {
    for (const s of m.songs) {
      let c = byId.get(s.id);
      if (!c) byId.set(s.id, (c = { ids: [s.id], owners: new Map(), copies: [] }));
      if (!c.owners.has(i)) c.owners.set(i, s);
      c.copies.push(s);
    }
  });

  const total = (c) => [...c.owners.values()].reduce((n, s) => n + s.aff, 0);
  const ordered = [...byId.values()]
    .map((c) => ({ ...c, weight: total(c) }))
    .sort((x, y) => y.owners.size - x.owners.size || y.weight - x.weight || cmp(x.ids[0], y.ids[0]));

  const out = [];
  const byName = new Map(); // recordingKey -> clusters
  for (const c of ordered) {
    const lead = c.copies.reduce((best, s) => (s.aff > best.aff ? s : best));
    const artists = splitArtists(lead.a);
    const rk = recordingKey(lead.t, artists);
    const candidates = rk ? byName.get(rk) || [] : [];
    // Never join two ids that one person has both of: for them these are two different entries.
    const home = candidates.find(
      (h) => durationsAgree(h.d, lead.d) && ![...c.owners.keys()].some((i) => h.owners.has(i)),
    );
    if (home) {
      home.ids.push(c.ids[0]);
      for (const [i, s] of c.owners) home.owners.set(i, s);
      home.match = "name";
      if (!home.th) home.th = lead.th;
      if (!home.d) home.d = lead.d;
      continue;
    }
    const cluster = {
      id: c.ids[0],
      ids: [c.ids[0]],
      t: lead.t,
      a: lead.a,
      th: lead.th,
      d: lead.d,
      artists,
      artistKeys: artists.map(normText),
      rk,
      match: "id",
      owners: c.owners,
    };
    out.push(cluster);
    if (rk) byName.set(rk, [...candidates, cluster]);
  }
  return out;
}

export const cmp = (a, b) => (a < b ? -1 : a > b ? 1 : 0);
