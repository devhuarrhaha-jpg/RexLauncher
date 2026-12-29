# Rex Launcher

A Minecraft launcher for Windows with modpacks from Modrinth and CurseForge built in, plus **Rex Client**, a Fabric mod with a movable HUD,
an FPS boost and a phone you can use in game.

**NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.**

Download `RexLauncher.exe` from Releases and open it. There is nothing to install. You need Minecraft: Java Edition and the official launcher,
because Rex uses it to sign in and start the game. Rex never sees your password.

**Remove it:** delete the exe and the `RexLauncher` folder in `%APPDATA%`. That folder holds your instances and worlds, so copy out what you want to keep.

**What it connects to:** Modrinth, CurseForge, Mojang, the mod loader sites and GitHub (for updates). It has no analytics.
The mod's AI chat only sends messages when you write one, to the service you picked.

**Rex Friends** is off until you turn it on in the phone. Then the mod connects to the Rex server, which stores your Minecraft name and id,
your friends and blocks, what your character wears, when you were last online, and your chats for 30 days. Your friends see whether you're
online and which server you're on, unless you hide it. If you report someone, the last messages between you are kept for up to 90 days so
they can be looked at. "Delete everything about me" in the app's settings removes everything
except reports about you and the fact that someone blocked you.

## Releasing

Push a tag such as `v2.1.0`. GitHub builds the mod and the launcher and publishes both. Launchers from an earlier release update themselves.

## Build the desktop launcher locally

Install Go 1.26 or newer, open PowerShell in the project root and run:

```powershell
$env:GOOS = "windows"
$env:GOARCH = "amd64"
$env:CGO_ENABLED = "0"
go build -mod=vendor -trimpath -ldflags "-s -w -H windowsgui" -o RexLauncher.exe .
```

The executable is written to the project root. The dependencies are vendored; the Go toolchain itself must still be installed.

The icon and version info come from `rsrc_windows_amd64.syso`, built from `assets/icon/rex.rc` with `windres`.
`assets/client/RexClient.jar` is the mod that ships inside the launcher. Replace it after building a new mod.

Tests: `go test -mod=vendor -tags "demo novulkan" .` (uses a fake web service, no internet needed).

## The Rex server

`server/` is a Cloudflare Worker with one Durable Object. `npm install && npm test` runs it locally with pretend players, and
`npx wrangler deploy` puts it online. The people who can read reports and ban are listed under `ADMINS` in `wrangler.jsonc`.

## Rex Client Fabric mod

`mod/` is a client-only Fabric mod for Minecraft 1.21.11 (Java 21+). Open it with **Right Shift**.
Run `mod\BUILD.bat` on Windows to build it. The jar lands in `mod\build\libs`.

| Key | Action |
|---|---|
| Right Shift | Open or close the menu |
| C (hold) | Zoom |
| J | Copy coordinates |
| U | Send coordinates to chat |
| K | Save this spot, or stop guiding |
| H | Start or stop the stopwatch |
| N | Toggle sneak (needs the module on) |
| O | Open the Rex Phone |

The phone's AI chat uses [Ollama](https://ollama.com) on your own PC, which is free. For Claude or ChatGPT it needs your own API key.
The key goes into `.rexclient/ai.properties` in your user folder, never into an instance, so sharing a pack can't leak it.

Fonts: Onest (OFL) and Lucide icons (ISC). Licenses are in `assets/fonts` and `mod/src/main/resources/licenses`.

## License

GPL-3.0, see `LICENSE`. The fonts, icons and everything in `vendor/` keep their own licenses.
