# Releasing Chain Cannon

Uploads go to Modrinth (Minotaur) and CurseForge (CurseForgeGradle) from `build.gradle`. Tokens and project ids come only from
environment variables; never write them into `gradle.properties`, a script or any file in the project.

## One-time setup

1. Create the projects by hand on Modrinth and CurseForge (texts, icon, categories: see `release/listing.md`).
2. Note the ids:
   - `MODRINTH_PROJECT_ID`: the project's slug or id (Modrinth project page > Settings, or the URL slug).
   - `CURSEFORGE_PROJECT_ID`: the numeric "Project ID" in the "About Project" box on the CurseForge project page.
3. Create tokens:
   - Modrinth: Settings > Personal access tokens, with the "Create versions" scope (nothing else is needed).
   - CurseForge: the API token page of your author account (legacy.curseforge.com/account/api-tokens).
   Keep them in a password manager. If one ever leaks, revoke it on the site and create a new one.

## Release steps

1. **Bump the version** in `gradle.properties`: `mod_version` (patch for fixes, minor for features; never reuse a published number), and
   `release_type` (`alpha`, `beta` or `release`).
2. **Write the changelog**: `release/changelog.md` is what both sites show for this version; also add the entry to `CHANGES.md`, and
   update the jar name in `README.md` and `release/modrinth-description.md` if they mention it.
3. **Test**:
   ```
   ./gradlew clean build runGametest
   ./gradlew prodServer          # production server with the release jar; then prodClient / prodClientCompat to join it
   ```
   (`prodClient -PprodUser=Alice "-PprodArgs=--quickPlayMultiplayer localhost:25565"` joins a running `prodServer`.)
4. **Dry run** (builds, runs the gametests, checks the jar, prints what would be uploaded, sends nothing):
   ```
   ./gradlew publishMod -PdryRun
   ```
   With `CURSEFORGE_TOKEN` set, the dry run also checks the CurseForge versions against its API.
5. **Upload**, in PowerShell (the variables live only in this window):
   ```
   $env:MODRINTH_TOKEN = "<token>"; $env:MODRINTH_PROJECT_ID = "<slug or id>"
   $env:CURSEFORGE_TOKEN = "<token>"; $env:CURSEFORGE_PROJECT_ID = "<number>"
   ./gradlew publishMod
   ```
   Modrinth goes first, then CurseForge. If CurseForge fails after Modrinth succeeded, fix the cause and run `./gradlew publishCurseForge`
   alone (running `publishMod` again would try to upload the same Modrinth version twice and fail).
6. Check both pages (file, changelog, game version, loader, Fabric API dependency); CurseForge files wait for moderation first.

Missing variables, a wrong `release_type`, an empty changelog or a snapshot version stop the upload before anything is built or sent.

## Rolling back

- **Modrinth**: on the version's page, delete it (or set it to archived/unlisted so launchers stop offering it). A deleted version number
  cannot be uploaded again; publish a fixed version with the next patch number.
- **CurseForge**: on the project's Files tab, archive the file (it disappears from launchers and searches). Files cannot be replaced; if
  one must be removed entirely, contact CurseForge support. Then publish a fixed version with the next patch number.
- **Locally**: nothing to undo; the jar is rebuilt from the sources. If you bumped the version but did not upload, just set it back.
- Tell players in the next changelog what was wrong and that the old version was withdrawn.
