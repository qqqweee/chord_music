/** Everything that comes from outside is checked and trimmed here. */

import { HttpError } from "./http.js";

export const MAX_MEMBERS = 8;
export const MAX_SONGS = 80;
export const MAX_ARTISTS = 30;
export const MAX_BODY = 64 * 1024;
export const ID_RE = /^[A-Z2-9]{8}$/;
const ID_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"; // no 0/O/1/I/L
const AVATAR_RE = /^\d{1,2}\.\d{1,2}$/;
const VIDEO_RE = /^[A-Za-z0-9_-]{6,20}$/;
// Cover images load on friends' phones, so only the music service's own image hosts are allowed.
const THUMB_HOSTS = [".ytimg.com", ".ggpht.com", ".googleusercontent.com"];

export async function identity(request) {
  const uid = request.headers.get("X-Uid") || "";
  const key = request.headers.get("X-Key") || "";
  if (!/^[a-f0-9]{8,64}$/.test(uid) || !/^[a-f0-9]{16,128}$/.test(key)) {
    throw new HttpError(401, "Missing identity");
  }
  return { uid, keyHash: await sha256(key) };
}

export async function sha256(s) {
  const buf = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export function safeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return diff === 0;
}

export function newId() {
  // 31 letters: drop bytes that would make some letters more likely.
  let out = "";
  while (out.length < 8) {
    for (const b of crypto.getRandomValues(new Uint8Array(16))) {
      if (b < 248 && out.length < 8) out += ID_ALPHABET[b % 31];
    }
  }
  return out;
}

export async function readJson(request) {
  const raw = await request.text();
  if (raw.length > MAX_BODY) throw new HttpError(413, "Too big");
  try {
    const v = JSON.parse(raw || "{}");
    if (v === null || typeof v !== "object") throw new Error("not object");
    return v;
  } catch {
    throw new HttpError(400, "Bad JSON");
  }
}

export function cleanText(v, max) {
  const s = String(v ?? "")
    .replace(/[\u0000-\u001f\u007f‪-‮⁦-⁩]/g, "")
    .replace(/\s+/g, " ")
    .trim();
  // Cut by whole characters, so an emoji is never split in half.
  return [...s].slice(0, max).join("");
}

export function cleanProfile(body) {
  const name = cleanText(body.name, 20) || "Friend";
  const avatar = AVATAR_RE.test(String(body.avatar)) ? String(body.avatar) : "0.0";
  return { name, avatar };
}

// Anubis belongs to the admin. 35 is its picture number in the app (Ranks.kt).
const ADMIN_AVATAR = 35;

/**
 * The avatar friends get to see. Only the admin may show Anubis; anyone else gets the first sticker.
 * Admins = Worker secret ADMIN_KEY_HASHES: sha256 of their Blend key, comma separated.
 * No secret set means nobody is admin.
 */
export function allowedAvatar(env, keyHash, avatar) {
  if (Number(String(avatar).split(".")[0]) !== ADMIN_AVATAR) return avatar;
  const admins = String(env.ADMIN_KEY_HASHES || "").toLowerCase().split(/[\s,]+/);
  return admins.includes(keyHash) ? avatar : "0.0";
}

export function cleanThumb(v) {
  if (typeof v !== "string" || v.length > 300) return "";
  try {
    const u = new URL(v);
    const ok = u.protocol === "https:" && !u.username && !u.port && THUMB_HOSTS.some((h) => u.hostname.endsWith(h));
    return ok ? v : "";
  } catch {
    return "";
  }
}

export function cleanTaste(body) {
  const songs = [];
  const seen = new Set();
  for (const s of Array.isArray(body.songs) ? body.songs : []) {
    if (songs.length >= MAX_SONGS) break;
    if (!s || typeof s.id !== "string" || !VIDEO_RE.test(s.id) || seen.has(s.id)) continue;
    seen.add(s.id);
    const song = {
      id: s.id,
      t: cleanText(s.t, 120),
      a: cleanText(s.a, 80),
      th: cleanThumb(s.th),
      w: clamp(Number(s.w), 0, 100),
    };
    // Optional v2 signals. Left out (not zero) when a v1 app does not send them.
    if (Number.isFinite(s.p)) song.p = Math.floor(clamp(s.p, 0, 1e6)); // lifetime plays
    if (Number.isFinite(s.r)) song.r = Math.floor(clamp(s.r, 0, 1e6)); // plays in the last 30 days
    if (s.f === 1 || s.f === true) song.f = 1; // favourite
    if (Number.isFinite(s.d) && s.d > 0) song.d = Math.floor(clamp(s.d, 0, 86400)); // seconds
    songs.push(song);
  }
  const artists = [];
  for (const a of Array.isArray(body.artists) ? body.artists : []) {
    if (artists.length >= MAX_ARTISTS) break;
    const n = cleanText(a && a.n, 80);
    if (!n) continue;
    artists.push({ n, w: clamp(Number(a.w), 0, 100) });
  }
  return { songs, artists };
}

function clamp(n, lo, hi) {
  return Number.isFinite(n) ? Math.min(hi, Math.max(lo, n)) : lo;
}
