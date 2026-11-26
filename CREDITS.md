# Credits

Chain Cannon by LindIce. Code, textures, models and the icon: MIT (see LICENSE). Sounds: see below.

## Code

Written for Chain Cannon with the help of Claude (Anthropic), an AI assistant, under the author's direction. MIT.

Runtime dependency (not bundled): [Fabric API](https://github.com/FabricMC/fabric) (Apache-2.0), on Fabric Loader (Apache-2.0)
and Minecraft. Nothing else is bundled or shaded into the jar.

## Textures, models, icon

All original 16x16 pixel art and item models, drawn by the generator program `tools/AssetGen.java` (written with Claude), not
copied or traced from Minecraft or any other mod. MIT. Files: `textures/item/*`, `textures/item/cannon/*`, `textures/item/hook/*`,
`textures/entity/chain_link.png`, `textures/particle/spark_*.png`, `models/item/*`, `icon.png`.

## Sounds

### Chain sounds (`sounds/chain/`, the chain events)

Built by `tools/audio/build-chain-sounds.py` from slices that `tools/audio/process-chain-sounds.py` cut from the recordings
below. This list is generated from `reference/audio/SOURCES.csv` and names every recording actually used; only recordings with
CC0, CC BY or an explicitly game-use-allowed license are used.

| Recordings | Author | Source | License | Used in |
|---|---|---|---|---|
| `raw/air/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | cannon_fire, chain_jump_off, chain_mantle |
| `raw/cannon/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | cannon_fire, chain_grab, chain_mantle, chain_snap, hook_impact_generic, hook_impact_metal, hook_impact_stone, hook_impact_wood |
| `raw/cannon/impact_iron/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | hook_impact_metal |
| `raw/cannon/impact_stone/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | hook_impact_generic, hook_impact_stone |
| `raw/cannon/impact_wood/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | hook_impact_generic, hook_impact_wood |
| `raw/grab/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_grab_hand, chain_hang_idle |
| `raw/grab/grab_attach/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_grab, chain_mantle |
| `raw/release/` (6 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | cannon_fire, chain_release, chain_snap, chain_stress |
| `raw/release/jump_off/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_jump_off |
| `raw/slide/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_slide, grapple_pull_loop |
| `raw/snap/` (4 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_snap |
| `raw/tension/` (3 files) | LindIce (generated with ElevenLabs Sound Effects) | https://elevenlabs.io/sound-effects | ElevenLabs paid plan output: commercial and game use allowed | chain_stress, chain_tension, grapple_pull_loop, grip_warning |

**Attribution (CC BY):** none of the recordings used needs attribution.

**Made from another role's recordings:** chain_hang_idle: grip clinks (grab), lowered and darkened; grip_warning: tension creak, bent upwards; chain_stress: tension creak, bent downwards, with release rattle; hook_impact_generic: stone and wood impacts, muffled, with a cannon thump; grapple_pull_loop: slide rattle slowed, over the tension creak.

**Placeholders:** none; every chain event is built from recordings.

### 1.0 and 1.1 sounds (`sounds/*.ogg`)

`fire*`, `impact*`, `bounce*`, `rattle`, `release*`, `break*`, `reload*`, `anchor*`, `creak`: synthesised by
`tools/gen_sounds.py` (numpy: inharmonic metal partials, filtered noise, thumps; written with Claude). Original, MIT.

To rebuild the chain sounds: `python tools/audio/process-chain-sounds.py`, then `python tools/audio/build-chain-sounds.py`
(`pip install numpy scipy soundfile`).

## AI disclosure

Chain Cannon was made with AI assistance. The code, the generator that draws the textures, models and icon, and the synthesiser of
the 1.0 sounds were written with Claude, an AI assistant by Anthropic, under the author's direction; the author designed, tested and
reviewed the mod. The chain sounds are built from sound effects the author generated with ElevenLabs Sound Effects (paid plan,
commercial use allowed), then cleaned, sliced and mixed by the scripts in `tools/audio/`. No assets are taken from Minecraft, other
mods or stock sound sites.
