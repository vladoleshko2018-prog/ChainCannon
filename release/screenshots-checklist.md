# Screenshots and GIFs

Captured automatically by `./gradlew runListing` (1920x1080, GUI scale 2, 4 for menus; a scripted scene of two cliffs in a flat world) into
`build/listing/screenshots/` and `build/listing/frames/`; the picked results are in `release/media/`. GIFs are made with
`java tools/FramesToGif.java build/listing/frames/<name> release/media/<name>.gif 720 2` (720x405, 10 fps, all under 4 MB).

| # | Shot | File(s) in release/media | Status |
|---|---|---|---|
| hero | Hanging from the chain between the cliffs at sunset | `00_hero_sunset_back.png`, `00_hero_sunset_three_quarter.png` | done; a wider hand-framed shot in a real landscape would be stronger |
| 1 | Grapple pull up a cliff, ending in a pull-up over the edge | `grapple.gif`, `01_grapple_pull.png`, `01_grapple_mantle.png` | done |
| 2 | Chain line between two cliffs: anchor A, ghost line, anchor B | `chain_line.gif`, `02_ghost_preview.png`, `02_chain_line_made.png` | done |
| 3 | Hand-over-hand climb, third and first person | `climb_third_person.gif`, `climb_first_person.gif`, `03_climb_*.png` | done (one player) |
| 4 | Slide down a steep chain | `slide.gif`, `04_slide.png` | done |
| 5 | Recipes | `05_recipe_chain_cannon.png`, `05_recipe_grappling_hook.png`, `05_recipe_chain_extender.png` | done |
| 6 | Config file next to the game | none | **by hand**: a desktop screenshot of `config/chaincannon.json` in an editor (there is no in-game config screen) |
| 7 | Gamerule switching cannons off | `07_gamerule_off.png` | done |
| 8 | Chain Extender: range read-out and tooltip | `08_extender_range_hud.png`, `08_extender_tooltip.png` | done; the long tooltip needs Left Alt physically held, so a **by hand** shot if you want it |
| 9 | Mode switch | `09_mode_switch_chain_line.png`, `09_mode_switch_grapple.png` | done |
| 10 | Advancements | `10_advancements.png` | done (Zip Line hovered) |
| 11 | Pull-up over the edge at the top of a chain (1.3) | `mantle_third_person.gif`, `mantle_first_person.gif`, `13_mantle_third_person.png`, `13_mantle_first_person.png` | done |
| 12 | Anchor preview: valid (snapped to the top edge), too far, unhookable (1.3) | `14_preview_valid.png`, `14_preview_too_far.png`, `14_preview_unhookable.png` | done |
| 13 | One-time key hint (1.3) | `12_key_hint_climb.png` | done |

Suggested gallery order: hero, grapple.gif, mantle_third_person.gif, chain_line.gif, climb_third_person.gif, slide.gif, 14_preview_valid, recipes, 08, 09, 07, 10.
Modrinth: upload the GIFs and PNGs to the gallery and set the hero as featured. CurseForge: images go under Images; GIFs can also be
embedded in the description.
