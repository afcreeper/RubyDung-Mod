# RubyDung-Mod

RubyDung-Mod is the gameplay-modification project for the original RubyDung / `rd-132211` prototype, built as a mod running on **Vintage**. The original game JAR is treated as an input and is never modified or replaced.

## Architecture and Vintage Integration

`src/main/resources/META-INF/vintage.mod` declares the `rubydung` mod (`rubydung.mod.RubyDungMod`), requesting `events`, `world`, `content`, `graphics`, `graphics.opengl`, `assets`, `input`, `ui`, and `storage`.

- **`RubyDungMod.java`**: Vintage entry point (`VintageMod`). Registers RubyDung blocks (`stone`, `grass`, `dirt`, `cobblestone`, `planks`, `sapling`) and items (`pickaxe`, `shovel`), registers keybinds (`ESC` menu, `F5` save, `Q`/`E` & `1`–`6` hotbar selection), opens the title screen on `game.initialized`, ticks block interaction, renders the crosshair and hotbar on `hud.render`, and hooks `world.save.before` / `world.unloaded`.
- **`RubyDungScreenHost.java`**: Implements `VintageScreen` and `RubyDungTitleScreen.Host` using `VintageGraphics` and `VintageInput`. Hosts the title screen, saved-world list (load, rename, delete), world customization, options/keybinds view, and in-game pause menu.
- **`RubyDungTitleScreen.java`**: Title-screen state machine and `WorldSettings` / `WorldType` (`CLASSIC`, `DEFAULT`, `FLAT`).
- **`RubyDungWorldGenerator.java`**: Generates `CLASSIC`, `DEFAULT` (seed-based value noise), and `FLAT` (custom `flatLayers`) terrain into the prototype's `Level` via `VintageWorldAccess`, and converts live `Level` + `Player` state to and from `RubyDungWorldStore.WorldData`.
- **`RubyDungInteraction.java`**: Raycast targeting (5-block reach), block breaking/placing, Vintage `blockInteract` dispatch, and HUD crosshair rendering.
- **`RubyDungBedrockWorldStore.java` & `RubyDungWorldStore.java`**: LevelDB-backed (`org.iq80.leveldb`) and binary save stores under `saves/`. LevelDB is used as the storage engine; saves are RubyDung-Mod's own format and are not compatible with Minecraft Bedrock save files.

## Build and Integration Test

Build `vintage` first (`./build.sh` in `../vintage`), then build and test `RubyDung-Mod`:

```sh
mvn -B test-compile package
java -Drubydung.mod.jar=target/rubydung-mod-0.1.0.jar \
     -Dvintage.game.hook.jar=../vintage/build/vintage-game-hook.jar \
     -cp target/test-classes:target/rubydung-mod-0.1.0.jar:../vintage/build/vintage.jar \
     rubydung.mod.RubyDungIntegrationTest
```

`maven-shade-plugin` bundles `org.iq80.leveldb` into `target/rubydung-mod-0.1.0.jar` while excluding `vintage:vintage-loader` so the Vintage API is never duplicated inside the mod JAR.

## Prototype Limitations

- `rd-132211` uses a fixed-size `Level` byte array rather than dynamic infinite chunks, so `CLASSIC`, `DEFAULT`, and `FLAT` populate the active `Level` dimensions.
- Custom block textures registered in `VintageRegistry` are not automatically stitched into the prototype's `terrain.png` atlas; the prototype's `Chunk`/`Tile` renderer draws using its built-in tile IDs unless a custom render hook draws additional geometry.
