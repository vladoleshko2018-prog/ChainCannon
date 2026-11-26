# Chain Cannon

**A handheld cannon that fires a grappling hook on a chain. Reel yourself up a cliff, or string a lasting chain between two blocks and
climb or slide along it, hand over hand.**

Everything is made to look like it belongs in vanilla: iron, oak and a little copper in 16x16 pixel art, and real chain links that sag,
shiver and dip under whoever hangs on them.

<!-- SCREENSHOT PLACEHOLDER 1: hero shot, a player hanging from a chain line between two cliffs at sunset (release/screenshots-checklist.md #2) -->

## Two firing modes

Sneak + use switches modes (a click, a spark, and the mode in the action bar, the tooltip and next to the crosshair).

- **Grapple.** The hook flies in an arc and bites into the block it hits; the chain then reels you to it, speeding up, until you are about
  1.5 blocks away. Use again or jump to let go (jumping gives a little boost). No fall damage while pulled and for 2 seconds after.
- **Chain line.** The first shot sets anchor A; a ghost line follows your crosshair (pale when the chain would fit, red when not). The
  second shot sets anchor B and the chain is made, for one Grappling Hook. Chains stay after restarts. Break an anchor and the chain creaks,
  drops dust, then falls; cut it with shears or a tool to get the hook back.

<!-- GIF PLACEHOLDER 1: grapple pull up a cliff (checklist #1) -->
<!-- GIF PLACEHOLDER 2: placing a chain line between two cliffs, ghost line visible (checklist #2) -->

## Climbing and sliding

Stand under a chain line and hold use (or the Grab key) to hang on it. Forward climbs along, back climbs back, slower uphill; sneak hangs
still, jump lets go. Up to 4 players per chain, kept a block apart, and everyone sees everyone's hand-over-hand animation.

**Slide** with sneak + back (or the Slide key): faster on steeper chains, up to 12 blocks a second, with sparks at your hands, a light FOV
widening and camera tremble (both can be turned off). Let go of the key to brake, press forward or sneak to brake hard; the slide eases to
a stop before the end of the chain and behind other riders, and jumping off keeps most of your speed.

At the top, keep climbing and you **pull yourself up over the edge** onto a free spot (or use jump, or switch it off). With no room up
there you stay hanging. A grapple pull that ends under a ledge pulls you up too, and shots just under a free top anchor on its edge, with a
preview line and marker showing where the anchor will go.

<!-- GIF PLACEHOLDER 3: hand-over-hand climb, third person (checklist #3) -->
<!-- GIF PLACEHOLDER 4: a long slide down a steep chain (checklist #4) -->

## Upgrades

A cannon reaches 32 blocks. Hold a **Chain Extender** in your off hand and use the cannon to fit it: +16 blocks each, up to 3 (80 blocks).
The level shows in the tooltip (hold Left Alt) and next to the crosshair.

## Crafting

All three are in the recipe book once you carry chain and copper, and in the Tools & Utilities creative tab.

| Item | Recipe (shaped, 3x3) |
|---|---|
| Chain Cannon | ` C I` / `N I I` / `P  ` (C copper ingot, I iron ingot, N chain, P oak planks) |
| Grappling Hook x2 | `I I` / ` C ` / ` N ` |
| Chain Extender | `N I N` / `I C I` / `N I N` |

<!-- SCREENSHOT PLACEHOLDER 2: the three recipes in the crafting table (checklist #5) -->

## Controls

| Action | Default |
|---|---|
| Fire / let go of a pull | Use (right click) |
| Switch mode | Sneak + Use |
| Fit a chain extender | Use, with the extender in the off hand |
| Grab a chain line | Hold Use near it |
| Climb along / back | Forward / Back |
| Slide | Sneak + Back |
| Hang still | Sneak |
| Let go | Jump (or release Use) |
| Cut a chain line | Right-click it with shears or a tool |

Every climbing key can be rebound under Options > Controls > Chain Cannon.

## Server settings

- `/gamerule chainCannonEnabled false` switches every cannon off and drops everyone from their chains.
- `config/chaincannon.json` is written on first start; every value has a safe range and is clamped (range, speeds, cooldowns, limits per
  player and per chunk, who may cut chains, grip stamina, sounds, FOV and camera effects, ...). The server sends its settings to players
  when they join. There is no in-game config screen.
- Block tags for data packs: `#chaincannon:no_use` (no firing, placing or grabbing near these blocks), `#chaincannon:unhookable` (hooks
  never bite: bedrock, barriers, portals, ...), and the item tag `#chaincannon:chain_cutters`.
- Server-authoritative: the server owns pulls and climbing, checks every position, caps speed, never lets anyone through a block, and
  rate-limits every packet. Death, logout, dimension change, teleports, vehicles, screens, elytra and ladders all let go cleanly.

<!-- SCREENSHOT PLACEHOLDER 3: config/chaincannon.json open next to the game, and the gamerule in chat (checklist #6, #7) -->

## Compatibility

- Minecraft 1.21.1, Fabric Loader 0.16 or newer, Fabric API. **Needed on both the client and the server.**
- Tested loading and joining a dedicated server with Sodium, Iris, Lithium and Mod Menu installed.
- English, Ukrainian and Russian.

## Installation

1. Install Fabric Loader for Minecraft 1.21.1 and put Fabric API in your `mods` folder.
2. Put `chain-cannon-1.3.0.jar` in the `mods` folder of every client and of the server.

## FAQ

- **Does it work on servers?** Yes; install it on the server and on every client.
- **Can I stop players from using it in my spawn?** Put a block from `#chaincannon:no_use` there, or use the gamerule.
- **Is there a config screen?** No; edit `config/chaincannon.json` (Mod Menu lists the mod but has nothing to configure).
- **Forge / NeoForge / Quilt?** Fabric only for now.
- **Other Minecraft versions?** 1.21.1 only for now.

## Credits

By LindIce. Code, textures and models under the MIT license; every sound source and its license is listed in `CREDITS.md`.

## AI disclosure

Chain Cannon was made with AI assistance. The code, the generator that draws the textures, models and icon, and the synthesiser of the
1.0 sounds were written with Claude, an AI assistant by Anthropic, under the author's direction; the author designed, tested and reviewed
the mod. The chain sounds are built from sound effects the author generated with ElevenLabs Sound Effects (paid plan, commercial use
allowed), then cleaned, sliced and mixed by the scripts in the source. No assets are taken from Minecraft, other mods or stock sound sites.
