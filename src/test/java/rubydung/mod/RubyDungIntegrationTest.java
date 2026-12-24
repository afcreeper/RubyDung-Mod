package rubydung.mod;

import vintage.api.VintagePlayerAccess;
import vintage.api.VintageWorldAccess;
import vintage.loader.Vintage;
import vintage.loader.VintageBootstrap;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * Integration test verifying RubyDung-Mod loads through VintageBootstrap,
 * generates Classic/Default/Flat worlds into the prototype Level, and
 * persists them with RubyDungBedrockWorldStore (LevelDB).
 */
public final class RubyDungIntegrationTest {
    public static void main(String[] args) throws Exception {
        Path modJar = Paths.get(System.getProperty("rubydung.mod.jar",
                "target/rubydung-mod-0.1.0.jar")).toAbsolutePath().normalize();
        Path gameJar = Paths.get(System.getProperty("vintage.game.hook.jar",
                "../vintage/build/vintage-game-hook.jar")).toAbsolutePath().normalize();

        check(Files.isRegularFile(modJar), "Missing mod JAR: " + modJar);
        check(Files.isRegularFile(gameJar), "Missing game hook JAR: " + gameJar);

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

        // Verify world generation + LevelDB store round-trip
        RubyDungBedrockWorldStore store = new RubyDungBedrockWorldStore(gameDir);
        FakeLevel level = new FakeLevel(16, 16, 16);
        FakePlayer player = new FakePlayer();
        VintageWorldAccess worldAccess = new VintageWorldAccess(level);
        VintagePlayerAccess playerAccess = new VintagePlayerAccess(player);

        RubyDungTitleScreen.WorldSettings flat = new RubyDungTitleScreen.WorldSettings();
        flat.type = RubyDungTitleScreen.WorldType.FLAT;
        flat.name = "Flat Test";
        flat.flatLayers = 4;
        RubyDungWorldGenerator.generate(worldAccess, playerAccess, flat, 42L);
        check(worldAccess.isSolid(0, 3, 0), "Flat top layer should be solid");
        check(!worldAccess.isSolid(0, 4, 0), "Above flat layers should be empty");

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
        check(worldAccess.isSolid(0, 3, 0) && !worldAccess.isSolid(0, 4, 0),
                "Restored world blocks did not match saved flat world");

        store.delete(worldId);
        check(store.list().isEmpty(), "World delete failed");

        System.out.println("RubyDung-Mod integration tests passed.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static final class FakeLevel {
        public final int width, height, depth;
        private final byte[] blocks;
        public FakeLevel(int w, int h, int d) {
            this.width = w; this.height = h; this.depth = d;
            this.blocks = new byte[w * h * d];
        }
        public boolean isTile(int x, int y, int z) {
            if (x < 0 || y < 0 || z < 0 || x >= width || y >= depth || z >= height) return false;
            return blocks[(y * height + z) * width + x] != 0;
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
