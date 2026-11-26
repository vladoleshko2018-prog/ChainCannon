# Chain Cannon

A Fabric mod for Minecraft 1.21.1: a handheld cannon that fires a grappling hook on a chain. In **grapple** mode the chain reels you to the hook;
in **chain line** mode two shots stretch a lasting chain between two blocks that anyone can hang on and climb along, hand over hand. Vanilla look
(iron, oak, a bit of copper, 16x16 pixel art), no dependencies beyond Fabric API.

## Features

- **Grapple**: the hook bites into a block and the chain reels you to it; no fall damage while pulled.
- **Chain line**: two shots string a lasting chain between two blocks (ghost preview), saved with the world.
- **Climb and slide** along chain lines hand over hand, up to 4 players per chain, with animations everyone sees.
- **Chain Extender** upgrades: +16 blocks of range each, up to 80.
- Chain sounds, sparks, an optional FOV and camera effect, four advancements.
- Server-authoritative, rate-limited, a gamerule, a clamped config and protection tags. English, Ukrainian, Russian.

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) 0.16 or newer for Minecraft 1.21.1, and [Fabric API](https://modrinth.com/mod/fabric-api) for 1.21.1.
2. Put `chain-cannon-1.3.0.jar` into your `mods` folder (the plain jar, not `-sources`). The same jar works on clients and dedicated servers;
   players joining a server need it too. Worlds, items and recipes from 1.0.0 keep working (old cannons are level 0, grapple mode).

## How to play

| Recipe | |
|---|---|
| **Chain Cannon** | ` C I` / `N I I` / `P  ` (C copper ingot, I iron ingot, N chain, P oak planks) |
| **Grappling Hook** x2 | `I I` / ` C ` / ` N ` |
| **Chain Extender** | `N I N` / `I C I` / `N I N` |

All three are in the recipe book (unlocked once you carry chain and copper) and in the Tools & Utilities creative tab.

**Range.** A cannon reaches 32 blocks. Hold a Chain Extender in the off hand and use the cannon to fit it: +16 blocks each, up to 3 (80 blocks).
The level shows in the tooltip (hold Left Alt) and next to the crosshair.

**Modes.** Sneak + use switches between grapple and chain line (a click, a spark, the mode in the action bar, tooltip and HUD).

**Grapple.** Use fires a hook (one Grappling Hook) in an arc. When it bites, the chain reels you in, speeding up, until you are about 1.5 blocks
from it. Use again or jump to let go (jumping gives a small boost along the pull). A block in the way stops you; if the pull cannot go on for
1.5 seconds it ends. No fall damage while pulled and for 2 seconds after. The hook comes back unless the chain snaps (the hooked block broken,
moved by a piston or unloaded, the chain blocked for 2 seconds). Any of these lets go: death, logout, dimension change, teleport, a vehicle,
a screen, putting the cannon away.

**Chain line.** The first shot sets anchor A (a ghost line then follows your crosshair: pale when the chain would fit, red when not); the second
sets anchor B and the chain is made, costing one Grappling Hook. A pending A times out after 30 seconds and is dropped on death, logout, mode
switch or putting the cannon away. With `singleShotLine` one shot makes the chain from the block you stand on (or beside) to the block hit.
Chains stay after restarts and chunk unloads. If an anchor block is broken, replaced or pushed away, the chain removes itself and drops its hook.
Cut a chain with shears or any tool (right-click it): the hook comes back to you. Limits: 8 chains per player, 4 per chunk, at least 3 blocks
long, no chain through blocks, none near a block in `#chaincannon:no_use`, none while `chainCannonEnabled` is false.

**Hanging on a chain line.** Stand near a chain (hands within about a block) and hold Use (or the Grab key): you hang on it. Forward climbs
towards the far anchor, back towards the near one, slower uphill, on level, sloping and vertical chains. Sneak holds still, jump lets go with a
small push, releasing the key drops you. Up to 4 players per chain, kept a block apart. No fall damage while hanging. Elytra, ladders, vehicles,
screens, teleports, death and logout let go. While hanging, grapple shots are ignored; while a grapple shot is out, you cannot grab a chain.

**Sliding.** Hold sneak + back (or bind the Slide key; set `slideKey` to `back_only` to slide with back alone) to slide downhill: faster on
steeper chains, up to 12 blocks a second. Let go of the key to brake back to climbing speed; press forward or sneak to brake hard. The
slide slows down on its own before the end of the chain and behind other riders; jumping off keeps most of its speed.

**Pulling up.** At the top of a chain (the upper anchor, or the top of a vertical chain) keep climbing and you pull yourself up over the
edge onto a free spot nearby (`mantleMode` can make it the jump key, or switch it off). With no room up there you stay hanging. A grapple
pull that ends just under a ledge pulls you up the same way. Shots that hit just under a free top anchor on its upper edge.

Keys (Options > Controls > Chain Cannon): Climb up, Climb down, Hang still, Let go, Grab are unbound by default and then follow Forward, Back,
Sneak, Jump and Use (with Use, the cannon does not fire while a chain is in reach); bind them to use other keys. "Show item details" is Left Alt.

## Server settings

`/gamerule chainCannonEnabled false` switches every cannon off and drops everyone from their chains. Blocks in `#chaincannon:no_use` (which
includes `#chaincannon:disables_cannon` from 1.0; both empty by default, fill them with a data pack) stop firing, placing and grabbing within
`disableRadius` blocks. `#chaincannon:chain_cutters` lists the items that cut chain lines (shears, axes, pickaxes, shovels, hoes, swords).

`config/chaincannon.json` (written on first start, new keys added to an old file automatically; every value is clamped to the range shown):

| Key | Default | Range | |
|---|---|---|---|
| `maxLength` | 32 | 8..64 | base range of a cannon |
| `extenderBlocks` | 16 | 4..32 | range added per chain extender |
| `maxExtenderLevel` | 3 | 0..5 | extenders per cannon |
| `rangeHardCap` | 80 | 16..128 | no cannon reaches further |
| `hookSpeed` | 2.0 | 0.5..5 | blocks per tick |
| `hookGravity` | 0.03 | 0..0.2 | arc of the flying hook |
| `maxChainsPerPlayer` | 1 | 1..4 | grapple chains out at once |
| `cooldownTicks` | 20 | 0..200 | between shots (grapple never below 10) |
| `hookEntities` | false | | grapple hooks may grab mobs and reel them in |
| `pullStrength` | 0.35 | 0..1.5 | how hard a hooked mob is pulled |
| `pullSpeed` | 0.9 | 0.2..2 | top reel-in speed, blocks per tick |
| `pullAcceleration` | 0.15 | 0.02..1 | reel-in speed gained per tick |
| `pullArriveDistance` | 1.5 | 1..4 | the pull ends this close to the hook |
| `pullStallTicks` | 30 | 10..200 | a pull held back this long ends |
| `fallGraceTicks` | 40 | 0..200 | no fall damage this long after a pull |
| `releaseLaunch` | 0.6 | 0..1.5 | boost when jumping off a pull |
| `hungerPerBlock` | 0 | 0..0.5 | exhaustion per block pulled (0 = free) |
| `lineOfSightBreakTicks` | 40 | 10..200 | a grapple chain blocked this long snaps |
| `pendingAnchorTimeoutTicks` | 600 | 100..6000 | how long anchor A waits for B |
| `singleShotLine` | false | | one shot makes a chain line |
| `maxLinesPerPlayer` | 8 | 1..64 | |
| `maxLinesPerChunk` | 4 | 1..32 | counted at both anchors |
| `minAnchorDistance` | 3 | 2..16 | |
| `ammoPerLine` | 1 | 0..16 | grappling hooks a chain line costs |
| `lineSag` | 0.04 | 0..0.15 | sag per block of span |
| `lineRemoval` | owner | owner, anyone | who may cut a chain line (operators always can) |
| `lineGrabDistance` | 1.2 | 0.5..2 | reach to grab a chain line |
| `requireEmptyHands` | false | | grabbing needs empty hands |
| `lineClimbSpeed` | 0.15 | 0.05..0.5 | blocks per tick along a chain line |
| `uphillSlowdown` | 0.5 | 0..0.9 | speed lost climbing straight up |
| `maxRidersPerLine` | 4 | 1..8 | |
| `riderSpacing` | 1.0 | 0.6..3 | |
| `gripStamina` | false | | grip drains while hanging, forced release at zero |
| `gripStaminaTicks` | 300 | 40..2400 | how long a full grip lasts |
| `lineReleasePush` | 0.4 | 0..1.5 | push when jumping off a chain line |
| `disableRadius` | 6 | 0..16 | reach of `#chaincannon:no_use` blocks |
| `maxPacketsPerSecond` | 20 | 5..100 | climb, grab, cut and release packets per player |
| `climbAcceleration` | 0.05 | 0.01..0.5 | blocks/tick² to reach climbing speed |
| `slideAcceleration` | 0.04 | 0..0.2 | slide acceleration on a vertical chain (x slope) |
| `slideFriction` | 0.004 | 0..0.05 | subtracted from the slide acceleration each tick |
| `slideMaxSpeed` | 0.6 | 0.1..1.0 | blocks/tick (0.6 = 12 blocks/s; 1.0 is the hard cap) |
| `slideBrake` | 0.03 | 0.005..0.3 | braking after releasing the slide key |
| `hardBrake` | 0.08 | 0.02..0.5 | braking with forward or sneak, and at the anchor |
| `autoBrakeDistance` | 2.5 | 1..5 | soft stop zone before the end of a chain |
| `jumpMomentum` | 0.8 | 0..1 | share of slide speed kept when jumping off |
| `slideKey` | sneak_back | sneak_back, back_only | slide key when unbound (client) |
| `chainVolume` | 1.0 | 0..1 | master volume of chain sounds (client) |
| `chainLoops` | true | | looping chain sounds (client) |
| `speedFov` | true | | slight FOV widening at speed (client) |
| `cameraShake` | true | | camera tremble at speed (client) |
| `speedHud` | false | | slide speed next to the crosshair (client) |
| `mantleMode` | auto | auto, jump_key, off | pull-up over the edge at the top of a chain: by climbing on, by jump, or never |
| `mantleTicks` | 8 | 6..10 | how long a pull-up takes (ticks) |
| `mantleReach` | 1.2 | 0.8..2 | hands this close to the top anchor for a pull-up |
| `ledgeAssist` | true | | a shot just under a free top anchors on the top edge |
| `ledgeAssistDistance` | 1.0 | 0..1.5 | how far below the top edge the assist still applies |
| `mantleEffects` | true | | pull-up sound and dust (client) |
| `mantleVolume` | 1.0 | 0..1 | pull-up sound volume (client) |
| `anchorPreview` | true | | aimed anchor line and marker in chain line mode (client) |
| `keyHints` | true | | one-time key hints (client) |
| `showHud` | true | | read-out next to the crosshair (client) |
| `lineRenderBudget` | 8000 | 1000..50000 | chain links drawn in detail per frame (client) |

`climbSpeed` and `pendulumSwing` from 1.0 are still read but no longer used (grapple chains pull instead of being climbed). The server sends its
config to clients on join, so they predict pulls and climbing exactly as it does.

## Replacing the art

All textures are plain PNGs; drop your own files over them (same names and sizes) or override them with a resource pack:

```
assets/chaincannon/textures/
  item/chain_cannon_icon.png      16x16  inventory / dropped / item frame icon of the cannon
  item/grappling_hook_icon.png    16x16  inventory icon of the hook
  item/chain_extender.png         16x16  chain extender
  item/cannon/barrel.png          16x16  barrel iron        (3D cannon model, held in hand)
  item/cannon/chamber.png         16x16  dark iron chamber
  item/cannon/copper.png          16x16  copper bands, handle, trigger guard
  item/cannon/grip.png            16x16  dark oak grip
  item/cannon/chain_wrap.png      16x16  chain wound round the chamber
  item/hook/hook_iron.png         16x16  hook iron         (3D hook: in the muzzle, in hand, on the chain)
  item/hook/hook_copper.png       16x16  hook collar
  entity/chain_link.png           16x16  chain links, also chain lines (left half: side bars, right half: end bars)
  particle/spark_0.png, spark_1.png 8x8  impact sparks
assets/chaincannon/icon.png       128x128 mod icon
assets/chaincannon/sounds/*.ogg   mono OGG Vorbis (fire, impact, bounce, rattle, release, break, reload, anchor, creak)
```

Models are in `assets/chaincannon/models/item/`. The generators that made everything are in `tools/`.

## Building

Needs a Java 21 JDK.

```
./gradlew clean build          # the mod: build/libs/chain-cannon-1.3.0.jar
./gradlew runGametest          # 76 in-world tests on a headless dedicated server
./gradlew runShowcase          # real client: scripted scenes, screenshots in build/showcase/screenshots/
./gradlew prodServer           # the release jar on a production dedicated server (prodServerCompat: + Lithium)
./gradlew prodClient           # the release jar on a production client (prodClientCompat: + Mod Menu, Sodium, Iris, Lithium)
./gradlew publishMod -PdryRun  # release check without uploading; see RELEASING.md
./gradlew runListing           # scripted listing screenshots and GIF frames at 1920x1080: build/listing/
java tools/FramesToGif.java build/listing/frames/slide release/media/slide.gif 720 2   # frames to a GIF
java tools/AssetGen.java       # regenerate textures, models, the icon and the listing icons in release/
python tools/gen_sounds.py     # regenerate the 1.0/1.1 sounds (pip install soundfile numpy)
python tools/audio/process-chain-sounds.py   # license check, clean and slice reference/audio/ into tools/audio/slices/
python tools/audio/build-chain-sounds.py     # build the 16 chain events from the slices, with loudness and click checks
```

## Links

- Modrinth: TODO (add after creating the project)
- CurseForge: TODO
- Source and issues: TODO (no public repository yet)

Release materials (descriptions, icon, listing fields, screenshot list) are in `release/`; the upload steps are in [RELEASING.md](RELEASING.md).

## License

By LindIce. Code, textures and models: MIT, see [LICENSE](LICENSE). Sounds: every source and its license is listed in
[CREDITS.md](CREDITS.md), which also holds the AI disclosure (the mod was made with AI assistance).
