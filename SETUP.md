# Chord: Backup, Profile and Blend. Setup guide

Everything here is free. No card needed for Cloudflare's free plan as far as I know (check at signup).

## What was added

| Feature | Where in the app |
|---|---|
| Backup and restore (survives uninstall) | Settings > Backup |
| Profile name + avatar (Discord style picker) | Home avatar menu > Profile, or Settings > Profile & Blend |
| Blend (invite friend, match %, mixed playlist, story card) | Home avatar menu > Blend |

## Part 1. Backup (no server, no setup)

Just build and run. Then on your phone:

1. Settings > Backup > **Auto backup folder** > Choose. Pick a folder such as Documents/ChordBackup.
   Chord saves there every day and right now. The folder is outside the app, so uninstalling does not touch it.
2. After a reinstall: Settings > Backup > **Restore from a file** > pick `chord-backup.chordbak`. Chord restarts with everything back.

Also there: **Save a backup file** (one-off copy, you choose where, e.g. Drive).

Saved: playlists, favourites, history, stats, settings, profile, Blend links.
Not saved: YouTube Music sign-in, Last.fm session, downloaded audio files. Sign in again after restore.

Safety built in: the file is checked before it is written, an empty fresh install never overwrites a good backup, a bad file is rejected before anything changes.

## Part 2. Blend server (one time, about 10 minutes)

You need Node.js 18 or newer on your computer.

1. Make a free account at https://dash.cloudflare.com/sign-up
2. Open a terminal in the `blend-worker` folder of this project.
3. `npx wrangler login` (a browser opens, click Allow)
4. `npx wrangler d1 create chord-blend`
   It prints a `database_id`. Paste it into `blend-worker/wrangler.toml` replacing `PASTE-YOUR-DATABASE-ID-HERE`.
5. `npx wrangler d1 execute chord-blend --remote --file=schema.sql`
6. `npx wrangler deploy`
   It prints your address, like `https://chord-blend.YOURNAME.workers.dev`.
7. Open that address in a browser. You should see `chord-blend ok`.
8. Open `app/src/main/java/com/example/chord/data/blend/BlendApi.kt` and set `BASE_URL` to your address (no trailing slash).
   Your Last.fm signer already uses a `chordmusic` workers.dev name, so yours may already be `https://chord-blend.chordmusic.workers.dev`. Use whatever step 6 printed.
9. Build the app and install it on two phones.

## Test it

1. Phone A: Home avatar menu > Profile. Pick a name and avatar. Save.
2. Phone A: Blend > Start a Blend > **Invite**. Send the link to phone B.
3. Phone B: also make a profile. Tap the link, press **Open in Chord** (or Blend > Join with code and type the code).
4. Both phones need some listening history (play a few songs, or add favourites) before the match score and playlist appear. Tap **Refresh**.
5. The Blend shows as a normal playlist in Library, and refreshes by itself once a day.

## Free tier limits (Cloudflare, checked Nov 2026)

- Workers: 100,000 requests per day.
- D1: 5 million row reads and 100,000 row writes per day, 5 GB storage.
- If you ever go over, requests fail until midnight UTC. No bill on the free plan. Stored data stays safe.
- Chord sends about 3 requests per Blend per day per person. You are nowhere near the limits.

## What the server knows

Per member: display name, avatar id, sha256 of a secret key, and a snapshot of top ~80 songs and ~30 artists with weights.
It never sees your YouTube login, Last.fm login or full history. The secret key never leaves your phone except in a header to the server, and the server only keeps its hash.

## Files changed or added

New:
- `data/backup/BackupManager.kt`, `data/backup/AutoBackup.kt`, `ui/settings/BackupSection.kt`
- `data/profile/ProfileStore.kt`, `ui/profile/Avatar.kt`, `ui/profile/ProfileScreen.kt`
- `data/blend/BlendApi.kt`, `BlendStore.kt`, `TasteBuilder.kt`, `BlendStory.kt`, `ui/blend/BlendScreen.kt`, `ui/AppOverlays.kt`
- `blend-worker/` (server)

Edited:
- `MainActivity.kt` (init stores, invite link, overlay screens)
- `ui/home/HomeHeader.kt` (avatar and menu items)
- `ui/settings/SettingsScreen.kt` (two new sections)
- `AndroidManifest.xml` (invite link filter `chord://blend`)
- `res/xml/backup_rules.xml`, `res/xml/data_extraction_rules.xml` (only user data goes to Google backup now, no login tokens)

## Known limits, honest list

- I could not compile or run this here (no Android SDK or network). If Android Studio shows an error, send me the text and I fix it.
- Restore replaces data on the phone. It does not merge.
- Avatars are preset characters and colours. No photo upload (keeps the server free and tiny).
- No rate limiting on the server. Fine for friends. Add Cloudflare rate limit rules if you publish the app widely.
- Max 8 people per Blend.
- The match score formula is mine (artist overlap 60%, shared songs 40%, softened curve). Tune it in `pairScore()` in `blend-worker/src/index.js`.
