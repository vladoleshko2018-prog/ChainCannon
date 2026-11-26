# Changes

## 1.3.0 (2026-11-25)

- Pull-ups over the edge (mantling): at the top end of a chain line (or a vertical chain's top), climbing on pulls the player up onto a
  free standing spot within 2 blocks around and above the anchor; the server checks the spot (solid ground, room for the body, no liquid,
  no hazard from `#chaincannon:mantle_hazards`, nobody standing there) and the way there, moves the player along it in `mantleTicks`
  (0.4 s), and cancels fall damage. No room: the player keeps hanging and gets a "No room to climb up" hint. Grapple pulls that arrive under a
  ledge end the same way. Ends safely on death, logout, dimension change, teleport or the chain going away; another player in the spot means
  the nearest other spot. New pose (hands to the edge, knee over, standing), first-person arms, effort sound (`chain_mantle`, from the
  recordings) and dust at the edge.
- Config: `mantleMode` (auto, jump_key, off), `mantleTicks`, `mantleReach`, `mantleEffects` and `mantleVolume` (client).
- Anchor aim assist: a shot at the side of a block whose top is free and at most `ledgeAssistDistance` (1 block) above anchors on the top
  edge instead (`ledgeAssist`, on). In chain line mode a thin preview line and marker show where the anchor would go, coloured valid, too far,
  blocked or unhookable (`anchorPreview`, client). One-time hints for the climb, slide and pull-up keys (`keyHints`, client).
- Holding Use after a pull-up or after jumping off a chain no longer fires the cannon; the anchor preview colours are clearly distinct.
- Fix: with the cannon in the off hand the chain came out of the empty main hand. The chain, the hook's launch point, the muzzle sparks and
  the fire sound now all start at the muzzle of the hand that holds the cannon (Main Hand left or right, main or off hand): in first person
  from the drawn cannon, in third person and for other players from the arm's pose (walk, swing, sneak). Swapping hands mid-chain keeps
  the chain and moves it to the other hand; with no cannon held it starts at the chest.
- 19 new gametests (80 in all).

## 1.2.1 (2026-11-25)

- Chain sounds rebuilt from recordings: the 16 chain events (same ids, triggers, distances, limits and config) now use 52 files cut from
  49 licensed recordings (the author's own ElevenLabs generations, game use allowed) instead of synthesis; no placeholders left. One-shots
  have 3 to 5 variants; slide (4.5 s), tension (5 s) and grapple pull (4 s) are seamless loops crossfaded from several segments.
- Loudness-matched per event (fire, snap and impacts loudest; grips quieter; loops under the one-shots), variants within 1.5 LU, peaks under
  -1 dBFS, mono 48 kHz. Fire, impacts, snap and release are 4 to 8 dB louder than in 1.2.0, the loops 4 to 6 dB quieter.
- New tools: `tools/audio/process-chain-sounds.py` (license gate from `reference/audio/SOURCES.csv`, cleaning, onset slicing, rejection of
  clipped/voice/music/bump/low-SNR slices, per-role matching EQ and loudness, contact sheet) and `tools/audio/build-chain-sounds.py`
  (layering, loops, loudness table, and checks that fail the build: every event resolves, variant spread, peaks, clicks and loop seams).
  `CREDITS.md` is generated from `SOURCES.csv` for the recordings actually used.

## 1.2.0 (2026-11-24)

- Chain lines: speed is now a velocity along the chain, integrated in 0.2-block sub-steps against blocks. Slide (sneak + back, or the Slide
  key; config `slideKey` can make it back alone) accelerates downhill by slope, with friction, up to 12 blocks/s (hard cap 20); releasing
  brakes smoothly, forward or sneak brakes hard; auto-brake before the anchor; slows behind riders ahead; jumping off keeps 80 % of the
  slide speed along the chain. No height can be gained by sliding; the server validates keys, speed and position.
- Slide pose (hands together overhead, body stretched, legs straight) blended with climb and hang in third and first person; sparks at the
  hands, dust at the anchors; optional FOV widening, camera tremble and speed HUD; a broken anchor now creaks and drops dust for half a
  second before the chain snaps (grapple chains warn before a line-of-sight snap too).
- New chain sound system: 16 events (hand grips on the animation phase, slide/tension/pull loops, idle, grab, release, jump off, grip
  warning, cannon fire, hook impacts by material, snap, stress), 33 original files from `tools/audio/gen-chain-sounds.py`, no repeated
  variants, 5-10 % pitch jitter, per-player and global limits, clean loop start and stop. Master chain volume and loop switch in config.
  Sources and licenses in CREDITS.md.
- Advancements "Down the Line" (first slide) and "Zip Line" (50+ blocks in one slide); a one-time hint on the first shot.
- 61 gametests.

## 1.1.0 (2026-11-24)

- Chain Extender item (recipe in the recipe book): fitted from the off hand, +16 blocks of range per level, up to 3 (80 blocks, hard cap in
  config). Level and mode are item data components; cannons from 1.0 read as level 0, grapple mode.
- Two firing modes, switched with sneak + use. **Grapple** now reels the player to the hook (server-owned pull speed and acceleration, speed
  cap, stall detection, jump release with a boost, fall-damage grace) instead of hanging from it. **Chain line** places persistent chains:
  two shots (or one with `singleShotLine`), ghost preview, pending-anchor timeout, every placement limit, saved per dimension, synced to
  players in view range only on change, removed with a dropped hook when an anchor breaks, cut with shears or a tool (owner only by default).
- Hand-over-hand riding on chain lines: hold Use or the Grab key; server-authoritative movement along the chain, slower uphill, stops at
  walls, riders spaced, optional grip stamina; same animation in first and third person; elytra, ladders, screens, teleports and the rest
  let go cleanly.
- New tags `#chaincannon:no_use` (includes `#chaincannon:disables_cannon`) and `#chaincannon:chain_cutters`; fire packet rate limit; flight
  watchdog for hooks in chunks that stop ticking.
- Sounds (anchor twang, chain creak), HUD mode/range/pending anchor/stamina, "Spanning the Gap" advancement, en_us / uk_ua / ru_ru.
- 49 gametests (24 new, including a 1.0 save-compatibility check and a 50-chain cost check).

## 1.0.0 (2026-11-24)

First release.

- Chain Cannon and Grappling Hook items with recipes, recipe book unlocks, Tools tab entries, durability (384, iron repair, Unbreaking and Mending).
- Grapple hook entity (one per chain, never saved) with server-held state FLYING / ATTACHED / RETRACTING / BROKEN; chain drawn as interlocking
  links with slack sag, impact wobble, a link cap and a distance level of detail.
- Climbing: server-owned chain length, client prediction with the same rule, rope constraint with collisions, pendulum swing, jump-off launch,
  no fall damage on the chain; ladders, scaffolding and elytra take priority.
- Hand-over-hand animation (player model mixin, first-person arms), body faces the chain, held items hidden while hanging.
- Failure handling: block broken/moved/unloaded, line of sight, death, logout, dimension change, teleport, vehicle, screens, item switch,
  server restart, gamerule `chainCannonEnabled`, block tag `#chaincannon:disables_cannon`, packet rate limit.
- Sounds, spark particles, HUD read-out, Alt tooltips, keybind category, "Hand over Hand" advancement, en_us / uk_ua / ru_ru.
- 25 gametests; a client showcase run for screenshots.
