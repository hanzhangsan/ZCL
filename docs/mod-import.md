# Server mod manifest

Use **下载 → 云端导入** and enter a manifest URL. The field starts empty and
remembers the last validated URL. The hosted manifest is
http://134.175.186.87:66/zcl/mods.json. The old port 80 endpoint still serves
its original manifest for older clients. nginx uses mods-66.json for the new
listener and serves the same mod directory on both ports.

Schema 1 requires game, loader and mods. loaderVersion is optional. Accepted
loaders are vanilla, fabric, forge and neoforge. A vanilla manifest must have
an empty mods list. Each mod has file, url, optional sha1, and optional size.
Relative URLs resolve against the manifest. Custom hosts require HTTPS.

ZCL validates the game and loader before creating an isolated instance, then
downloads the game, loader and mod files in that order. Retrying the same
manifest URL and version combination reuses the target instance. The game
catalog starts with Minecraft 26.3, which is the version supported by the
bundled Android runtime.

Game files and loaders prefer BMCLAPI where a mapping exists and fall back to
the official source. During a game download, mirror throttling opens a shared
cooldown for the remaining files. The displayed transfer rate uses bytes
received from the network across all active files and slices. Large files supporting Range use the same segmented
downloader as cloud mods. A single connection pool serves each install. SHA-1
and file length are checked before publishing. Known identical SHA-1 and
length permit resuming across mirrors. Without a SHA-1, resumed ranges stay
bound to the original URL and validator. Verified downloads use the expected
SHA-1 and length without an If-Range condition. When an origin stops honoring
Range, a separately staged full response is verified before replacing the file.

## Current contents (24 jars)

- Fabric API, Sodium, Traveler's Backpack, Forge Config API Port
- StackUpgrades, Xaero's Minimap, Better Loading Screen, Cloth Config
- FerriteCore, BetterNether, Lootr, Ecologics, BCLib, World Weaver
- Dungeons and Taverns, Farming for Blockheads, Balm, AppleSkin, Untitled Duck, GeckoLib
- BetterEnd, Leaf Culling
- Iron Chests (Refabricated), Universal Elytra Chestplates

StackUpgrades, Iron Chests (Refabricated) and Universal Elytra Chestplates are
the three server-hosted jars; the other 21 use Modrinth's CDN.

TPA Mod is intentionally absent: its mcmod page marks it as server-side only,
and the 26.3 jar is available only behind the mcmod download captcha. A client
does not need it.

## Updating the manifest

1. Edit `/var/www/html/zcl/mods-66.json` on the server (keep `schema: 1`). Manage
   `/var/www/html/zcl/mods.json` separately for port 80 clients.
2. For a new server-hosted jar, put it in `/var/www/html/zcl/mods/` and point
   its `url` at `http://134.175.186.87:66/zcl/mods/<file>`.
3. Set the SHA-1 of the exact file. `sha1sum <file>` on Linux, or
   `Get-FileHash <file> -Algorithm SHA1` on Windows.
4. Keep the `file` names stable so re-imports skip unchanged jars.

Run the loopback HTTP regression with `pwsh -File scripts/test-download.ps1`.
