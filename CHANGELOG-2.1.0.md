# RexLauncher / Rex Client 2.1.0

## Ultra Boost

- "Install FPS mods" is gone. Every instance has an Ultra Boost button next to Play instead.
- New engine fixes in Rex Client (Fabric 1.21.11). Measured on a Ryzen 7 5700X and Arc B580, 32 chunks, about 90 mods:
  roughly 260 to 465 FPS, and 200 to 495 FPS with F3 open.
  - One GPU fence per frame instead of a new one for every buffer. This is the big one.
  - Sodium's animated texture scan runs once per game tick instead of every frame.
  - The HUD and F3 screen are rebuilt 60 and 30 times a second and reused in between.
  - Small things far away (dropped items, item frames, particles) are skipped.
- It also adds missing performance mods, sets the game options that cost the most, and adds Java flags. Render distance is not touched.
- Turning it off puts the old options back.
- In game: Modules, Ultra Boost, Options has a test that compares off and on.

## Fun

- Rex Phone (O): CreepTV, a remote for your music player, AI chat (Ollama on your PC, or Claude or ChatGPT with your own key),
  DoomScroll, Snake, Ghast Hop, Stonks, and switches for everything below. A show can be pinned while you play.
- 16 screen effects that stack, and Chaos mode, which picks a new one every few seconds.
- Fake FPS. Works on the HUD, the graph and F3.
- Brainrot mode, Montage mode, Popup ads, Desk duck, Bouncing logo, Surprise villager.
- Profiles leave Ultra Boost and Fun modules alone.
