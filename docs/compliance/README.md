# ZCL beta — license and compliance notes

ZCL is a clean-room Android client for **Minecraft: Java Edition 26.3**. It is
not affiliated with Mojang or Microsoft.

> NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG
> OR MICROSOFT.

## What the APK contains

- The launcher (original code, Ore-inspired visuals only; no Bedrock/Ore UI
  assets, fonts or code).
- A bundled OpenJDK 25 runtime (currently the bootstrap build; the self-built
  `openjdk/mobile` JRE is a tracked caveat).
- Original ARM64 builds of LWJGL core/SDL/OpenAL/VMA and an SDL3 shared library.
- Fabric Loader 0.20.1 with its sponge-mixin and ASM libraries, bundled under
  `assets/fabric-loader/` (Apache-2.0 / MIT / BSD-3-Clause) because the Fabric
  Maven CDN is unreliable on mobile networks. No Minecraft classes, assets or
  mod jars are bundled.
- A small input bridge jar (`assets/game-bridge.jar`) built from this repository.
- The original pixel-art touch button icons in `assets/gamepad/`.
- **No Minecraft client jar, libraries, assets or saves.** Those are downloaded
  at runtime with the user's own Microsoft account or from Mojang's public
  version manifest into the app's private storage.

## Components and licenses

| Component | License | Source / offer |
|---|---|---|
| OpenJDK 25 (JRE) | GPLv2 + Classpath Exception | https://openjdk.org/ (source); build scripts in `runtime/` |
| LWJGL 3.4 | BSD-3-Clause | https://www.lwjgl.org/ |
| SDL3 | zlib | https://libsdl.org/ |
| FreeType 2.15.0 | FreeType License | https://freetype.org/ · Android build in scripts/build-freetype.ps1 |
| OpenAL Soft | LGPL-2.1 (dynamically linked) | https://openal-soft.org/ |
| Sodium | PolyForm Shield 1.0.0 | downloaded from Modrinth at runtime; not bundled |
| Fabric Loader / ASM / sponge-mixin | Apache-2.0 / BSD-3-Clause / MIT | Fabric Loader 0.20.1 is bundled in `assets/fabric-loader/`; sources at https://fabricmc.net/ and https://asm.ow2.io/ |
| Fabric API | Apache-2.0 | downloaded from Modrinth at runtime |
| Traveler's Backpack | MIT | downloaded from Modrinth at runtime (https://modrinth.com/mod/travelersbackpack) |
| Forge Config API Port | see upstream | downloaded from Modrinth at runtime (required by Traveler's Backpack) |
| Traveler's Backpack StackUpgrades | MIT | downloaded from CurseForge at runtime (optional addon; https://www.curseforge.com/minecraft/mc-mods/travelersbackpack-stackupgrades) |
| AndroidX / Compose | Apache-2.0 | Google Maven |

OpenJDK is provided under GPLv2+CE; the corresponding source is available from
the OpenJDK project and this repository's `runtime/` scripts and patches. The
bundled JRE may be replaced by the user at any time by placing a compatible
JRE in the app's private `jre25` directory.

## Account and privacy

- Microsoft sign-in uses the OAuth device-code flow; tokens are encrypted with
  an AES-256-GCM key stored in AndroidKeyStore. SharedPreferences only holds
  the IV and ciphertext.
- Signing out deletes the ciphertext and the Keystore key.
- The launcher does not upload logs, tokens or device identifiers. Logs remain
  in the app's private storage and are only shared manually by the tester.
- The game connects directly to Mojang/Microsoft endpoints using the user's
  account; no proxy or third-party service is involved.

## Runtime downloads

The installer verifies SHA-1 hashes from Mojang's manifest (client, libraries,
asset index/objects) and from Modrinth/Maven metadata (Fabric loader, API,
Sodium). Partial downloads resume with HTTP Range and are written as `.part`
before an atomic rename.

## Beta handling

- The release APK is signed with a private keystore; keep the keystore and its
  passwords safe (losing them prevents in-place updates).
- Do not redistribute the APK publicly. Testers must own Minecraft: Java
  Edition and sign in with their own account.
- Report issues with: device model, Android version, `latest.log`, and the
  newest crash report from the Logs page.
