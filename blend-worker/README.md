# Chord Blend server (v2)

One Cloudflare Worker and one D1 database.

## Before you deploy

The worker is still called `chord-blend`, so deploying **replaces your live server**.
Pick one database:

| Choice | What happens to existing Blends |
|---|---|
| **New database** (default below) | Old codes stop working. The new app removes those Blends and keeps their songs as ordinary playlists. |
| **Existing database** | Blends and members are kept. Migrations only add tables and columns. |

## Deploy with a new database

Run these inside `blend-worker/`.

```bash
npx wrangler login
npx wrangler d1 create chord-blend-v2        # prints database_id
# paste that id into wrangler.toml, then:
npm run migrate
npx wrangler secret put LASTFM_API_KEY       # paste your Last.fm API key
npm run deploy
```

Open the printed address. It should answer `chord-blend ok`.
That address must match `BASE_URL` in `data/blend/BlendApi.kt`.

## Deploy on your existing database

1. In `wrangler.toml`, set `database_name` and `database_id` to the existing database.
2. In `package.json`, put the same name in the `migrate` script.
3. Back it up first:
   `npx wrangler d1 export <name> --remote --output backup.sql`
4. Run `npm run migrate`, set the secret, then `npm run deploy`.

## Genres

Genres come from Last.fm artist tags. Only tags on the allowlist in `src/genres.js` count.

- Without `LASTFM_API_KEY`, genres are off and the app hides them. Everything else works.
- Each request looks up at most 12 artists, so genres fill in over a few refreshes.
- Results are cached: 30 days when found, 7 days when not.
- Last.fm's [API terms](https://www.last.fm/api/tos) require credit and a link back.
  The app shows both on the Blend page. Commercial use needs their permission.

Keep the key as a Worker secret. Do not put it in any file.

## How the Blend works

- Up to 8 members. The longest-standing member is the owner and can remove people or close the Blend.
- Songs are matched by provider id first. Title plus full artist name is only a careful fallback.
- Taste Match uses artists (45%), songs (25%), recent listening (10%) and genres (20%).
  A part without data is left out. Under 5 songs there is no score; under 15 it is marked early.
- The playlist has one version per day. It is rebuilt when someone joins or leaves,
  someone's taste changes in a meaningful way, or new genre data arrives.
- Every song comes from a member's own listening. Nothing is recommended or made up.

## API

Requests carry `X-Uid` and `X-Key`. Only a hash of the key is stored.

| Method and path | Use |
|---|---|
| `POST /blend` | Create. A repeated `nonce` returns the same Blend. |
| `POST /blend/:id/join` | Join |
| `PUT /blend/:id/taste` | Upload taste, get the Blend |
| `GET /blend/:id` | Get the Blend |
| `DELETE /blend/:id/me` | Leave |
| `DELETE /blend/:id/members/:ref` | Owner: remove a member |
| `POST /blend/:id/lock` | Owner: close or open the Blend |
| `GET /j/:id` | Invite page |

Errors are `{error, reason}`. `reason: "gone"` means the Blend no longer exists for that user.

Creating is limited to 10 per hour per network, joining to 30.
