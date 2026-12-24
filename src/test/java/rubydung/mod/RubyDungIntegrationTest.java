package rubydung.mod;

import vintage.api.VintageBlockDefinition;
import vintage.api.VintagePlayerAccess;
import vintage.api.VintageWorldAccess;
import vintage.loader.VintageBootstrap;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Comprehensive headless integration test verifying:
 * 1. rubydung-mod-0.1.0.jar packaging (vintage.mod, LevelDB shaded, Vintage loader excluded).
 * 2. Mod discovery and loading from mods/Vintage/RubyDung-Mod.jar via VintageBootstrap.
 * 3. Registered block IDs, custom renderer cache, and spawn showcase; Sun/day-night cycle.
 * 4. Real 36-slot RubyDungInventory data model, validation, stack ops, split/combine, and serialization.
 * 5. Inventory-connected block breaking/placing (no dupes, no empty-hand placement, bounds protection).
 * 6. InventoryScreen pause/click/split logic.
 * 7. LevelDB world + inventory persistence, legacy-world backwards compatibility, and corrupted-save handling.
 */
public final class RubyDungIntegrationTest {
    public static void main(String[] args) throws Exception {
        Path modJar = Paths.get(System.getProperty("rubydung.mod.jar",
                "target/rubydung-mod-0.1.0.jar")).toAbsolutePath().normalize();
        Path gameJar = Paths.get(System.getProperty("vintage.game.hook.jar",
                "../vintage/build/vintage-game-hook.jar")).toAbsolutePath().normalize();

        check(Files.isRegularFile(modJar), "Missing mod JAR: " + modJar);
        check(Files.isRegularFile(gameJar), "Missing game hook JAR: " + gameJar);

        verifyPackaging(modJar);
        testInventoryDataModel();
        testBlockRegistry();
        testSunCycle();
        testDroppedItemEntities();

        Path gameDir = Files.createTempDirectory("rubydung-integration-test");
        Path modsDir = gameDir.resolve("mods").resolve("Vintage");
        Files.createDirectories(modsDir);
        Files.createDirectories(gameDir.resolve("config"));
        try (OutputStream out = Files.newOutputStream(
                gameDir.resolve("config/vintage-permissions.properties"))) {
            out.write(("rubydung=events,world,content,graphics,graphics.opengl,assets,input,ui,storage\n")
                    .getBytes("UTF-8"));
        }
        // Install at the canonical .minecraft/mods/Vintage/RubyDung-Mod.jar path
        Files.copy(modJar, modsDir.resolve("RubyDung-Mod.jar"));

        // Run VintageBootstrap against the instrumented prototype Level + test fixture
        VintageBootstrap.main(new String[] {
                "--game-jar", gameJar.toString(),
                "--game-dir", gameDir.toString()
        });

        // Test world generation (CLASSIC, DEFAULT, FLAT) + Ruby Block #7 showcase + renderer cache
        PrototypeLevelFixture level = new PrototypeLevelFixture(16, 16, 16);
        FakePlayer player = new FakePlayer();
        VintageWorldAccess worldAccess = new VintageWorldAccess(level);
        VintagePlayerAccess playerAccess = new VintagePlayerAccess(player);
        RubyDungBlockRenderer renderer = new RubyDungBlockRenderer();

        RubyDungTitleScreen.WorldSettings classic = new RubyDungTitleScreen.WorldSettings();
        classic.type = RubyDungTitleScreen.WorldType.CLASSIC;
        classic.name = "Classic Test";
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, classic, 1L);
        renderer.rebuildIndex(worldAccess);
        check(renderer.trackedCount() >= 3, "CLASSIC world should showcase Ruby Block #7 near spawn");

        RubyDungTitleScreen.WorldSettings flat = new RubyDungTitleScreen.WorldSettings();
        flat.type = RubyDungTitleScreen.WorldType.FLAT;
        flat.name = "Flat Test";
        flat.flatLayers = 4;
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, flat, 42L);
        renderer.rebuildIndex(worldAccess);
        check(worldAccess.getBlockId(0, 3, 0) == 2, "Flat top layer should be grass (ID 2)");
        check(worldAccess.getBlockId(0, 2, 0) == 3, "Flat subsurface should be dirt (ID 3)");
        check(worldAccess.getBlockId(0, 0, 0) == RubyDungBlockRenderer.ID_BEDROCK,
                "Flat bottom layer should be unbreakable bedrock (ID 8)");
        check(worldAccess.getBlockId(0, 4, 0) == 0, "Above flat layers should be empty (ID 0)");
        check(worldAccess.getBlockId(0, 1, 0) == 3, "Layer above bedrock should remain dirt");
        check(!RubyDungInteraction.breakBlockAt(worldAccess, playerAccess, 0, 0, 0, 1, inv, renderer),
                "Bedrock must not be breakable");
        check(renderer.trackedCount() == 0, "FLAT world should have no custom blocks initially");

        // Test block placement & breaking integrated with RubyDungInventory & Ruby Block #7
        RubyDungInventory inv = new RubyDungInventory();
        inv.giveStarterItems();
        inv.selectHotbarSlot(6); // Ruby Block #7 x16
        int initialRuby = inv.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK);
        check(initialRuby == 16, "Starter inventory should grant 16 Ruby Blocks");

        // Invalid out-of-bounds placement must fail without consuming inventory
        check(!RubyDungInteraction.placeBlockAt(worldAccess, playerAccess, -1, 5, 0, 1, inv, renderer),
                "Out-of-bounds placement must fail");
        check(inv.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 16,
                "Failed placement must not consume items");

        // Valid Ruby Block placement must write ID 7, track in renderer, and consume 1 item
        check(RubyDungInteraction.placeBlockAt(worldAccess, playerAccess, 2, 4, 2, 1, inv, renderer),
                "Ruby Block placement should succeed");
        check(worldAccess.getBlockId(2, 4, 2) == RubyDungBlockRenderer.ID_RUBY_BLOCK,
                "World must store Ruby Block ID 7");
        check(inv.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 15,
                "Placing Ruby Block must consume 1 item");
        check(renderer.trackedCount() == 1, "Renderer cache must track placed Ruby Block");

        // Tool slot (Pickaxe #101) cannot be placed as a block
        inv.selectHotbarSlot(7);
        check(!RubyDungInteraction.placeBlockAt(worldAccess, playerAccess, 3, 4, 2, 1, inv, renderer),
                "Non-block tool must not be placeable");

        // Empty slot cannot place a block
        inv.clearSlot(8);
        inv.selectHotbarSlot(8);
        check(!RubyDungInteraction.placeBlockAt(worldAccess, playerAccess, 3, 4, 2, 1, inv, renderer),
                "Empty hand must not place blocks");

        // Breaking Ruby Block must remove ID 7, drop back into inventory, and untrack in renderer
        check(RubyDungInteraction.breakBlockAt(worldAccess, playerAccess, 2, 4, 2, 1, inv, renderer),
                "Breaking Ruby Block should succeed");
        check(worldAccess.getBlockId(2, 4, 2) == 0, "Broken block must become air");
        check(inv.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 16,
                "Breaking Ruby Block must return 1 item to inventory");
        check(renderer.trackedCount() == 0, "Renderer cache must remove broken Ruby Block");

        // Place Ruby Block again so we verify ID 7 persists in LevelDB world save AND inventory
        inv.selectHotbarSlot(6);
        check(RubyDungInteraction.placeBlockAt(worldAccess, playerAccess, 4, 4, 4, 1, inv, renderer),
                "Should place Ruby Block before saving");
        check(inv.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 15, "Should have 15 Ruby Blocks left");

        // Test inventory screen click/split/pause logic
        RubyDungInventoryScreen invScreen = new RubyDungInventoryScreen(null, inv, new RubyDungMod());
        check(invScreen.pausesGame(), "Inventory screen must pause gameplay");
        invScreen.handleLeftClickSlot(6); // select slot 6 (15 Ruby Blocks)
        invScreen.handleRightClickSlot(9); // split half (8) into empty slot 9
        check(inv.getSlot(9).itemId == 7 && inv.getSlot(9).count == 8
                && inv.getSlot(6).count == 7, "Right-click split failed in InventoryScreen");

        // LevelDB persistence: world + inventory saved atomically
        RubyDungBedrockWorldStore store = new RubyDungBedrockWorldStore(gameDir);
        RubyDungWorldStore.WorldData captured = RubyDungWorldGenerator.captureWorldData(worldAccess, playerAccess);
        String worldId = store.create(flat, captured, inv.encode());
        List<RubyDungBedrockWorldStore.WorldInfo> listed = store.list();
        check(listed.size() == 1 && "Flat Test".equals(listed.get(0).name), "World was not listed in LevelDB store");

        store.rename(worldId, "Renamed Flat");
        check("Renamed Flat".equals(store.list().get(0).name), "World rename failed");

        // Generate a different DEFAULT world in memory, then restore flat world + inventory
        RubyDungTitleScreen.WorldSettings def = new RubyDungTitleScreen.WorldSettings();
        def.type = RubyDungTitleScreen.WorldType.DEFAULT;
        def.name = "Seeded Test";
        def.randomSeed = false;
        def.seed = 12345L;
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, def, 12345L);
        check(player.y > 0f, "Player was not positioned above generated terrain");

        RubyDungWorldStore.WorldData loaded = store.load(worldId);
        RubyDungWorldGenerator.applyWorldData(worldAccess, playerAccess, loaded);
        check(worldAccess.getBlockId(0, 3, 0) == 2 && worldAccess.getBlockId(0, 4, 0) == 0,
                "Restored world blocks did not match saved flat world");
        check(worldAccess.getBlockId(4, 4, 4) == RubyDungBlockRenderer.ID_RUBY_BLOCK,
                "Ruby Block ID 7 did not persist across LevelDB save/load");

        RubyDungInventory restoredInv = new RubyDungInventory();
        byte[] savedInvBytes = store.loadInventory(worldId);
        check(savedInvBytes != null && restoredInv.decode(savedInvBytes),
                "Saved inventory did not decode from LevelDB");
        check(restoredInv.getSlot(6).count == 7 && restoredInv.getSlot(9).count == 8
                && restoredInv.getSelectedSlot() == 6,
                "Restored inventory slots did not match saved state");

        // Legacy world without inventory key must return null safely
        String legacyId = store.create(flat, captured);
        check(store.loadInventory(legacyId) == null, "Legacy save without inventory should return null");
        store.delete(legacyId);

        // Incomplete/corrupted save directory without db/ must be ignored by list()
        Path brokenDir = gameDir.resolve("saves").resolve("00000000-0000-0000-0000-000000000000");
        Files.createDirectories(brokenDir);
        check(store.list().size() == 1, "Broken save directory should not appear in list()");

        RubyDungInteraction.reset();
        store.delete(worldId);
        check(store.list().isEmpty(), "World delete failed");

        System.out.println("RubyDung-Mod integration tests passed.");
    }

    private static void testBlockRegistry() {
        RubyDungBlockRegistry registry = new RubyDungBlockRegistry();
        check(RubyDungBlockRegistry.AIR_ID.equals("0000000")
                && registry.getStorageId("0000000") == 0
                && "0000000".equals(registry.getLogicalId(0)),
                "Air must use logical ID 0000000 and storage ID 0");

        VintageBlockDefinition bedrock = new VintageBlockDefinition(
                "test:bedrock", "Bedrock", -1.0f, "textures/bedrock.png", true, true);
        registry.registerBlock("0000001", 8, bedrock);
        check(registry.getStorageId("0000001") == 8
                && "0000001".equals(registry.getLogicalId(8)),
                "Bedrock logical ID must map to its byte-sized storage slot");

        VintageBlockDefinition modBlock = new VintageBlockDefinition(
                "test:long_id", "Long ID Block", 1.0f, "textures/test.png");
        int allocated = registry.registerBlock("123456789", modBlock);
        check(allocated >= 1 && allocated <= 255
                && "123456789".equals(registry.getLogicalId(allocated)),
                "Modders must be able to register logical IDs longer than seven digits");

        expectIllegal(() -> registry.registerBlock("0000001", 9,
                new VintageBlockDefinition("test:duplicate", "Duplicate", 1.0f, "test.png")));
        expectIllegal(() -> registry.registerBlock("0000002", 8,
                new VintageBlockDefinition("test:duplicate_slot", "Duplicate Slot", 1.0f, "test.png")));
        expectIllegal(() -> registry.registerBlock("12x4567",
                new VintageBlockDefinition("test:bad", "Bad", 1.0f, "test.png")));
    }

    private static void testSunCycle() {
        RubyDungSunRenderer sun = new RubyDungSunRenderer();
        check(sun.getWorldTime() == 0L, "Sun cycle must start at tick zero");
        check(Math.abs(sun.getDaylightFactor() - 0.12f) < 0.001f,
                "Sunrise boundary should begin at ambient night brightness");
        for (int i = 0; i < RubyDungSunRenderer.TICKS_PER_DAY / 4; i++) sun.tick();
        check(!sun.isNight(), "The Sun should be above the horizon at midday");
        check(Math.abs(sun.getDaylightFactor() - 1.0f) < 0.001f,
                "Midday should have full daylight");
        for (int i = 0; i < RubyDungSunRenderer.TICKS_PER_DAY / 2; i++) sun.tick();
        check(sun.isNight(), "The Sun should be below the horizon at midnight");
        check(sun.getDaylightFactor() < 0.13f,
                "Midnight should use ambient night brightness");
        sun.setWorldTime(RubyDungSunRenderer.TICKS_PER_DAY + 123L);
        check(sun.getWorldTime() == 123L, "World time should wrap into one day");
    }

    private static void testDroppedItemEntities() throws IOException {
        PrototypeLevelFixture level = new PrototypeLevelFixture(12, 12, 12);
        level.setTile(4, 3, 4, 1);
        level.setTile(4, 4, 4, RubyDungBlockRenderer.ID_RUBY_BLOCK);
        VintageWorldAccess world = new VintageWorldAccess(level);
        FakePlayer fake = new FakePlayer();
        fake.x = 4.5f; fake.y = 4.0f; fake.z = 4.5f;
        VintagePlayerAccess player = new VintagePlayerAccess(fake);
        RubyDungInventory inventory = new RubyDungInventory();
        for (int slot = 0; slot < RubyDungInventory.TOTAL_SLOTS; slot++) {
            inventory.setSlot(slot, 1, 64);
        }
        RubyDungDroppedItemManager drops = new RubyDungDroppedItemManager();
        check(RubyDungInteraction.breakBlockAt(world, player, 4, 4, 4, 1,
                inventory, new RubyDungBlockRenderer(), drops), "breaking block with full inventory should succeed");
        check(world.getBlockId(4, 4, 4) == 0, "broken block should be removed");
        check(drops.size() == 1, "overflow block should become a dropped item entity");
        check(inventory.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 0,
                "breaking a block must spawn an entity instead of adding it directly to inventory");

        byte[] encoded = drops.encode();
        RubyDungDroppedItemManager restored = new RubyDungDroppedItemManager();
        check(restored.decode(encoded, inventory) && restored.size() == 1,
                "dropped item entity should survive serialization");
        check(!restored.decode(new byte[] { 1, 2, 3 }, inventory),
                "corrupted dropped-item data should be rejected");

        // A full inventory must leave the dropped item in the world.
        restored.tick(world, player, inventory);
        check(restored.size() == 1, "full inventory must not consume the dropped item");
        // Once room is available, the nearby player should collect it.
        inventory.clear();
        restored.tick(world, player, inventory);
        check(restored.size() == 0 && inventory.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 1,
                "nearby player should pick up dropped item when inventory has room");

        // Items despawn after five minutes of loaded simulation time (6000 ticks at 20 TPS).
        RubyDungDroppedItemManager aging = new RubyDungDroppedItemManager();
        aging.spawn(RubyDungBlockRenderer.ID_RUBY_BLOCK, 1, 8.5, 8.25, 8.5);
        FakePlayer farFake = new FakePlayer();
        farFake.x = 1.0f; farFake.y = 1.0f; farFake.z = 1.0f;
        VintagePlayerAccess farPlayer = new VintagePlayerAccess(farFake);
        for (int i = 0; i < RubyDungDroppedItemManager.DESPAWN_TICKS - 1; i++) {
            aging.tick(world, farPlayer, inventory);
        }
        check(aging.size() == 1, "dropped item must remain before the five-minute loaded-time limit");
        aging.tick(world, farPlayer, inventory);
        check(aging.size() == 0, "dropped item must despawn at 6000 loaded ticks");
    }

    private static void testInventoryDataModel() throws IOException {
        RubyDungInventory inv = new RubyDungInventory();
        inv.clear();
        // Add & combine stacks
        check(inv.add(1, 50) == 0, "add 50 stone");
        check(inv.add(1, 30) == 0, "add 30 more stone should split into 64 + 16");
        check(inv.getSlot(0).count == 64 && inv.getSlot(1).count == 16, "stack combining mismatch");
        check(inv.countOf(1) == 80 && inv.contains(1, 80) && !inv.contains(1, 81), "countOf/contains mismatch");

        // Move / combine / swap / split / single
        check(inv.splitSlot(0, 2), "split 64 -> 32 + 32");
        check(inv.getSlot(0).count == 32 && inv.getSlot(2).count == 32, "split result mismatch");
        check(inv.moveSingle(0, 2), "moveSingle 32 -> 31 + 33");
        check(inv.getSlot(0).count == 31 && inv.getSlot(2).count == 33, "moveSingle result mismatch");
        check(inv.moveSlot(0, 2), "combine 31 + 33 -> 64");
        check(inv.getSlot(0) == null && inv.getSlot(2).count == 64, "combine result mismatch");

        // Remove atomic
        check(!inv.remove(1, 999), "cannot remove more than present");
        check(inv.countOf(1) == 80, "failed remove must not mutate inventory");
        check(inv.remove(1, 20) && inv.countOf(1) == 60, "remove 20 failed");

        // Tool max stack = 1
        check(inv.add(101, 2) == 0, "should add 2 pickaxes in separate slots");
        check(inv.getMaxStack(101) == 1, "pickaxe max stack must be 1");

        // Invalid item IDs & negative counts rejected
        expectIllegal(() -> inv.add(-5, 1));
        expectIllegal(() -> inv.add(99999, 1));
        expectIllegal(() -> inv.add(1, -1));
        expectIllegal(() -> inv.setSlot(0, 1, 65));
        expectIllegal(() -> inv.selectHotbarSlot(9));

        // Hotbar cycling wrap-around
        inv.selectHotbarSlot(0);
        inv.cycleHotbarSlot(-1);
        check(inv.getSelectedSlot() == 8, "cycleHotbarSlot(-1) should wrap to 8");
        inv.cycleHotbarSlot(1);
        check(inv.getSelectedSlot() == 0, "cycleHotbarSlot(+1) should wrap to 0");

        // Full inventory overflow returns leftover
        inv.clear();
        for (int i = 0; i < RubyDungInventory.TOTAL_SLOTS; i++) {
            inv.setSlot(i, 1, 64);
        }
        check(!inv.canAdd(1, 1), "full inventory should report cannot add");
        check(inv.add(1, 5) == 5, "full inventory should return leftover 5");

        // Corrupted bytes safely rejected
        RubyDungInventory target = new RubyDungInventory();
        target.giveStarterItems();
        check(!target.decode(new byte[] { 1, 2, 3 }), "corrupted inventory bytes must be rejected");
        check(target.countOf(RubyDungBlockRenderer.ID_RUBY_BLOCK) == 16,
                "failed decode must not overwrite existing inventory");

        // Valid encode/decode round-trip
        byte[] encoded = target.encode();
        RubyDungInventory copy = new RubyDungInventory();
        check(copy.decode(encoded) && copy.countOf(7) == 16 && copy.getSelectedSlot() == 6,
                "inventory encode/decode round-trip failed");
    }

    private static void verifyPackaging(Path modJar) throws IOException {
        boolean hasDescriptor = false;
        boolean hasModMain = false;
        boolean hasInventory = false;
        boolean hasInventoryScreen = false;
        boolean hasBlockRenderer = false;
        boolean hasBlockRegistry = false;
        boolean hasDroppedItems = false;
        boolean hasLevelDb = false;
        boolean hasVintageClasses = false;
        try (JarFile jar = new JarFile(modJar.toFile())) {
            java.util.Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if ("META-INF/vintage.mod".equals(name)) hasDescriptor = true;
                if ("rubydung/mod/RubyDungMod.class".equals(name)) hasModMain = true;
                if ("rubydung/mod/RubyDungInventory.class".equals(name)) hasInventory = true;
                if ("rubydung/mod/RubyDungInventoryScreen.class".equals(name)) hasInventoryScreen = true;
                if ("rubydung/mod/RubyDungBlockRenderer.class".equals(name)) hasBlockRenderer = true;
                if ("rubydung/mod/RubyDungBlockRegistry.class".equals(name)) hasBlockRegistry = true;
                if ("rubydung/mod/RubyDungDroppedItemManager.class".equals(name)) hasDroppedItems = true;
                if (name.startsWith("org/iq80/leveldb/")) hasLevelDb = true;
                if (name.startsWith("vintage/")) hasVintageClasses = true;
            }
        }
        check(hasDescriptor, "JAR is missing META-INF/vintage.mod");
        check(hasModMain, "JAR is missing rubydung/mod/RubyDungMod.class");
        check(hasInventory, "JAR is missing RubyDungInventory.class");
        check(hasInventoryScreen, "JAR is missing RubyDungInventoryScreen.class");
        check(hasBlockRenderer, "JAR is missing RubyDungBlockRenderer.class");
        check(hasBlockRegistry, "JAR is missing RubyDungBlockRegistry.class");
        check(hasDroppedItems, "JAR is missing RubyDungDroppedItemManager.class");
        check(hasLevelDb, "JAR is missing shaded org/iq80/leveldb classes");
        check(!hasVintageClasses, "JAR must NOT bundle vintage/ loader or API classes");
    }

    private static void expectIllegal(Runnable r) {
        try {
            r.run();
        } catch (IllegalArgumentException expected) {
            return;
        }
        throw new AssertionError("Expected IllegalArgumentException");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static final class PrototypeLevelFixture {
        public final int width, height, depth;
        private final byte[] blocks;
        public PrototypeLevelFixture(int w, int h, int d) {
            this.width = w; this.height = h; this.depth = d;
            this.blocks = new byte[w * h * d];
        }
        public boolean isTile(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= depth || z >= height) return false;
            return blocks[(y * height + z) * width + x] == 1;
        }
        public void setTile(int x, int y, int z, int id) {
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= depth || z >= height) return;
            blocks[(y * height + z) * width + x] = (byte) id;
        }
        public void calcLightDepths(int x0, int z0, int w, int d) {}
    }

    public static final class FakePlayer {
        public float x, y, z, xo, yo, zo, xd, yd, zd, yRot, xRot;
        public boolean onGround;
    }
}
