# RexLauncher / Rex Client 2.0.0

## Launcher

- New interface: sidebar with every instance, instance pages, project pages, quick search (Ctrl K), redesigned themes.
- Every modpack, mod, resource pack and shader has a page where you pick the exact version to install.
- One-click Install prefers finished releases over alphas and betas.
- Import `.mrpack` and CurseForge `.zip` packs from a file or by dropping them on the window. CurseForge modpacks can be searched too.
- Work is queued, shows progress and speed, and can be cancelled. A failed or cancelled modpack leaves nothing behind.
- Instance pages: content with icons and per-mod updates, worlds and backups, screenshots, a colored log, fixing tools, and settings for name, cover, memory, loader version, Java arguments and server.
- The instance's server is added to the game's multiplayer list on Play.
- File lists are read in the background and cached. The old interface read the mods folder on every frame.
- Rex Client is built into the launcher, so it installs without a releases repo. With one, the newest release is still used.

## Rex Client mod

- New menu that sizes itself to the screen instead of following Minecraft's GUI scale.
- Every HUD item can be moved, resized and given a background on its own. Items snap to the screen and each other.
- The compass bar marks your waypoint and last death. Warnings stack instead of overlapping.
- Settings, profiles and moved items from 1.x carry over. The "Testing" profile is replaced by "Minimal".
- Fixed: the 1.3.0 source did not compile (missing imports in WaypointManager).
