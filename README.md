# RubyDung-Mod

RubyDung-Mod is the gameplay-modification project for the original RubyDung / `rd-132211` prototype, built as a mod running on **Vintage**. The original game JAR is treated as an input and is never modified or replaced.

## Architecture and Vintage Integration

`src/main/resources/pack.mcmeta` declares the `rubydung` mod (`rubydung.mod.RubyDungMod`) and requests the `events`, `world`, `content`, `graphics`, `graphics.opengl`, `assets`, `input`, `ui`, and `storage` capabilities.

- **`RubyDungMod.java`**: Vintage entry point (`VintageMod`). Registers RubyDung blocks (`stone #1`, `grass #2`, `dirt #3`, `cobblestone #4`, `planks #5`, `sapling #6`, and the new custom **`ruby_block #7`**) and items (`pickaxe`, `shovel`), suppresses the prototype's inverted legacy `Mouse.next()` click handler, registers keybinds (`ESC` menu, `E` inventory, `F5` save, `[`/`]` & `1`–`9` & mouse wheel hotbar selection), opens the title screen on `game.initialized`, renders custom 3D blocks on `world.render.3d`, renders the crosshair and 9-slot hotbar on `hud.render`, and persists world + inventory data on `world.save.before` / `world.unloaded`.
- **`RubyDungInventory.java`**: Validated 36-slot inventory data model (slots `0..8` hotbar, `9..35` main storage) supporting item IDs, max stack sizes (blocks `64`, tools `1`), add/remove/contains/canAdd, move/combine/swap/split/single-item transfers, starter kit (including 16 `Ruby Block`s in slot 7), and magic/versioned binary serialization.
- **`RubyDungInventoryScreen.java`**: `VintageScreen`-based inventory GUI (`pausesGame() == true`) using `VintageGraphics`. Left-click selects/moves/combines/swaps; right-click splits half or places 1 item; `1`–`9` selects held hotbar slot; `E`/`ESC` closes.
- **`RubyDungBlockRenderer.java`**: Lightweight packed-coordinate-cached 3D renderer for custom blocks (`Ruby Block #7`, `Cobblestone #4`, `Wood Planks #5`, `Sapling #6`). `Ruby Block #7` sets `usesCustomRenderer = true` so Vintage skips drawing the prototype grass quad there with zero z-fighting.
- **`RubyDungScreenHost.java`**: Implements `VintageScreen` and `RubyDungTitleScreen.Host` using `VintageGraphics` and `VintageInput`. Hosts the title screen, saved-world list (load, rename, delete), world customization, options/keybinds view, and in-game pause menu.
- **`RubyDungTitleScreen.java`**: Title-screen state machine and `WorldSettings` / `WorldType` (`CLASSIC`, `DEFAULT`, `FLAT`).
- **`RubyDungWorldGenerator.java`**: Generates `CLASSIC`, `DEFAULT` (seed-based value noise), and `FLAT` (custom `flatLayers`) terrain into the prototype's `Level` via `VintageWorldAccess`, places a 3-block **Ruby Block** showcase near spawn in `CLASSIC`/`DEFAULT` worlds, and converts live `Level` + `Player` state to and from `RubyDungWorldStore.WorldData`.
- **`RubyDungInteraction.java`**: Raycast targeting (5-block reach), inventory-connected breaking (adds item to inventory only if `setBlockId` succeeds) and placing (uses held hotbar block and consumes 1 only if `setBlockId` succeeds; blocks empty-hand/tool placement), Vintage `blockInteract` dispatch, bounds protection, and HUD crosshair rendering.
- **`RubyDungBedrockWorldStore.java` & `RubyDungWorldStore.java`**: LevelDB-backed (`org.iq80.leveldb`) and binary save stores under `saves/`. Stores world data under `rubydung:world:data` and inventory under `rubydung:world:inventory` in an atomic `WriteBatch` (missing inventory keys remain backwards-compatible). **Note:** LevelDB is the storage engine; saves are RubyDung-Mod's own format and are **not** compatible with Minecraft Bedrock save files.

## Build and Integration Test

RubyDung-Mod compiles against Vintage's **private Maven dependency**. It does not check out Vintage's source repository, build a second copy of the loader, or bundle Vintage classes into the mod.

Maven coordinates: `dev.afcreeper:vintage-loader:1.0.0` from `https://maven.pkg.github.com/afcreeper/vintage`. The dependency uses `provided` scope because Vintage supplies these classes at runtime.

To build locally, first make sure your GitHub account has access to the private Vintage package, then configure Maven credentials in `~/.m2/settings.xml` (use a token with `read:packages`; do not commit the token):

```xml
<settings>
  <servers>
    <server>
      <id>github</id>
      <username>YOUR_GITHUB_USERNAME</username>
      <password>YOUR_READ_PACKAGES_TOKEN</password>
    </server>
  </servers>
</settings>
```

Then run:

```sh
mvn -B clean test-compile package
java -Drubydung.mod.jar=target/rubydung-mod-0.1.0.jar \
     -Dvintage.game.hook.jar=../vintage/build/vintage-game-hook.jar \
     -cp target/test-classes:target/rubydung-mod-0.1.0.jar:../vintage/build/vintage.jar \
     rubydung.mod.RubyDungIntegrationTest
```

The GitHub Actions workflow uses the repository's `GITHUB_TOKEN` with `packages: read`. The private Vintage package must grant the `afcreeper/RubyDung-Mod` repository access in its **Package settings → Manage Actions access**. Vintage publishes its compiled loader package from a version tag such as `v1.0.0`; the Vintage source repository remains private.

`maven-shade-plugin` bundles `org.iq80.leveldb` into the mod JAR while excluding `dev.afcreeper:vintage-loader`. The workflow artifact contains only `RubyDung-Mod.jar` at its root.

## Installation and Launch

1. Install Vintage using `vintage-installer-desktop.jar` (or `java -jar vintage.jar`) against your original unmodified `rd-132211` JAR.
2. Copy `target/rubydung-mod-0.1.0.jar` to `<gameDir>/mods/Vintage/RubyDung-Mod.jar` (do **not** place `vintage.jar` inside `mods/Vintage/`).
3. Grant required permissions in `<gameDir>/config/vintage-permissions.properties`:
   ```properties
   rubydung=events,world,content,graphics,graphics.opengl,assets,input,ui,storage
   ```
4. Launch the `Vintage` profile (or via CLI):
   ```sh
   java -cp "<gameDir>/libraries/vintage/vintage-loader/1.0.0/vintage-loader-1.0.0.jar:<lwjgl-jars>" \
     vintage.loader.VintageBootstrap \
     --game-jar "<path-to-rd-132211.jar>" \
     --game-dir "<gameDir>" \
     --main-class com.mojang.rubydung.RubyDung
   ```

## Testing Status & Limitations

- **Implemented and tested (headless):**
  - JAR packaging (`META-INF/vintage.mod`, shaded `org.iq80.leveldb`, no bundled `vintage/` classes).
  - Discovery and loading from `<gameDir>/mods/Vintage/RubyDung-Mod.jar` via `VintageBootstrap` against `vintage-game-hook.jar` (including original `Level.class` bytecode).
  - New **Ruby Block (`#7`)** registration, uniqueness, custom renderer tracking, `CLASSIC`/`DEFAULT` spawn showcase, and placement/breaking/persistence.
  - Full 36-slot `RubyDungInventory` data model, validation, stack ops, split/combine, hotbar cycling, and binary serialization.
  - `RubyDungInventoryScreen` pause and click/split/single-move logic.
  - `RubyDungBedrockWorldStore` atomic LevelDB world + inventory persistence, legacy save compatibility, rename/delete, and corrupted-save handling.
- **Implemented, NOT live-tested in this environment:**
  - Live LWJGL 2 OpenGL rendering (title screen, custom 3D Ruby Block rendering, crosshair, 9-slot hotbar, inventory GUI, 5×7 bitmap font) and interactive mouse/keyboard/wheel gameplay.
- **Prototype Limitations:**
  - `rd-132211` uses a fixed-size `Level` byte array rather than dynamic infinite chunks, so `CLASSIC`, `DEFAULT`, and `FLAT` populate the active `Level` dimensions.
  - Custom blocks use `world.render.3d` procedural shaded geometry rather than stitching PNGs into the prototype's `terrain.png` atlas.
