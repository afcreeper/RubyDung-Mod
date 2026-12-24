package rubydung.mod;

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
 * Integration test verifying:
 * 1. rubydung-mod-0.1.0.jar packaging (vintage.mod, LevelDB shaded, Vintage loader excluded).
 * 2. Mod loading through VintageBootstrap against the prototype Level bytecode fixture.
 * 3. World generation (Classic/Default/Flat) and multi-ID VintageWorldAccess reads/writes.
 * 4. LevelDB persistence (create, list, load, save, rename, delete, corrupted-save handling).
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

        Path gameDir = Files.createTempDirectory("rubydung-integration-test");
        Path modsDir = gameDir.resolve("mods");
        Files.createDirectories(modsDir);
        Files.createDirectories(gameDir.resolve("config"));
        try (OutputStream out = Files.newOutputStream(
                gameDir.resolve("config/vintage-permissions.properties"))) {
            out.write(("rubydung=events,world,content,graphics,graphics.opengl,assets,input,ui,storage\n")
                    .getBytes("UTF-8"));
        }
        Files.copy(modJar, modsDir.resolve("rubydung-mod-0.1.0.jar"));

        // Run VintageBootstrap against the instrumented prototype Level + test fixture
        VintageBootstrap.main(new String[] {
                "--game-jar", gameJar.toString(),
                "--game-dir", gameDir.toString()
        });

        // Verify world generation, multi-ID block access, and LevelDB store round-trip
        RubyDungBedrockWorldStore store = new RubyDungBedrockWorldStore(gameDir);
        PrototypeLevelFixture level = new PrototypeLevelFixture(16, 16, 16);
        FakePlayer player = new FakePlayer();
        VintageWorldAccess worldAccess = new VintageWorldAccess(level);
        VintagePlayerAccess playerAccess = new VintagePlayerAccess(player);

        RubyDungTitleScreen.WorldSettings flat = new RubyDungTitleScreen.WorldSettings();
        flat.type = RubyDungTitleScreen.WorldType.FLAT;
        flat.name = "Flat Test";
        flat.flatLayers = 4;
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, flat, 42L);
        check(worldAccess.getBlockId(0, 3, 0) == 2, "Flat top layer should be grass (ID 2)");
        check(worldAccess.getBlockId(0, 2, 0) == 3, "Flat subsurface should be dirt (ID 3)");
        check(worldAccess.getBlockId(0, 0, 0) == 1, "Flat bottom layer should be stone (ID 1)");
        check(worldAccess.getBlockId(0, 4, 0) == 0, "Above flat layers should be empty (ID 0)");

        RubyDungWorldStore.WorldData captured = RubyDungWorldGenerator.captureWorldData(worldAccess, playerAccess);
        String worldId = store.create(flat, captured);
        List<RubyDungBedrockWorldStore.WorldInfo> listed = store.list();
        check(listed.size() == 1 && "Flat Test".equals(listed.get(0).name), "World was not listed in LevelDB store");

        store.rename(worldId, "Renamed Flat");
        check("Renamed Flat".equals(store.list().get(0).name), "World rename failed");

        RubyDungTitleScreen.WorldSettings def = new RubyDungTitleScreen.WorldSettings();
        def.type = RubyDungTitleScreen.WorldType.DEFAULT;
        def.name = "Seeded Test";
        def.randomSeed = false;
        def.seed = 12345L;
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, def, 12345L);
        check(player.y > 0f, "Player was not positioned above generated terrain");

        // Restore flat world from LevelDB
        RubyDungWorldStore.WorldData loaded = store.load(worldId);
        RubyDungWorldGenerator.applyWorldData(worldAccess, playerAccess, loaded);
        check(worldAccess.getBlockId(0, 3, 0) == 2 && worldAccess.getBlockId(0, 4, 0) == 0,
                "Restored world blocks did not match saved flat world");

        // Verify incomplete/corrupted save directory without db/ is ignored by list()
        Path brokenDir = gameDir.resolve("saves").resolve("00000000-0000-0000-0000-000000000000");
        Files.createDirectories(brokenDir);
        check(store.list().size() == 1, "Broken save directory should not appear in list()");

        RubyDungInteraction.reset();
        store.delete(worldId);
        check(store.list().isEmpty(), "World delete failed");

        System.out.println("RubyDung-Mod integration tests passed.");
    }

    private static void verifyPackaging(Path modJar) throws IOException {
        boolean hasDescriptor = false;
        boolean hasModMain = false;
        boolean hasLevelDb = false;
        boolean hasVintageClasses = false;
        try (JarFile jar = new JarFile(modJar.toFile())) {
            java.util.Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if ("META-INF/vintage.mod".equals(name)) hasDescriptor = true;
                if ("rubydung/mod/RubyDungMod.class".equals(name)) hasModMain = true;
                if (name.startsWith("org/iq80/leveldb/")) hasLevelDb = true;
                if (name.startsWith("vintage/")) hasVintageClasses = true;
            }
        }
        check(hasDescriptor, "JAR is missing META-INF/vintage.mod");
        check(hasModMain, "JAR is missing rubydung/mod/RubyDungMod.class");
        check(hasLevelDb, "JAR is missing shaded org/iq80/leveldb classes");
        check(!hasVintageClasses, "JAR must NOT bundle vintage/ loader or API classes");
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
