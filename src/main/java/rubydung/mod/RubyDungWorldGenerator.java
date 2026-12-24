package rubydung.mod;

import vintage.api.VintagePlayerAccess;
import vintage.api.VintageWorldAccess;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

/**
 * Populates the prototype Level with Classic, Default (seed-based), or Flat
 * terrain, and converts live Level/Player state to and from WorldData snapshots.
 */
public final class RubyDungWorldGenerator {
    private RubyDungWorldGenerator() {}

    public static long resolveSeed(RubyDungTitleScreen.WorldSettings settings) {
        if (settings != null && !settings.randomSeed) return settings.seed;
        return new Random().nextLong();
    }

    public static void generate(VintageWorldAccess world, VintagePlayerAccess player,
                                RubyDungTitleScreen.WorldSettings settings, long seed) {
        if (world == null) throw new IllegalArgumentException("Active world is required");
        int w = world.getWidth();
        int h = world.getHeight();
        int d = world.getDepth();
        if (w <= 0 || h <= 0 || d <= 0) {
            throw new IllegalStateException("Prototype world dimensions are unavailable");
        }

        byte[] blocks = new byte[w * h * d];
        RubyDungTitleScreen.WorldType type = settings != null ? settings.type : RubyDungTitleScreen.WorldType.CLASSIC;

        if (type == RubyDungTitleScreen.WorldType.FLAT) {
            int layers = settings != null ? Math.max(1, Math.min(d - 2, settings.flatLayers)) : 4;
            for (int y = 0; y < layers; y++) {
                byte tile = (byte) (y == layers - 1 ? 2 : (y >= layers - 3 ? 3 : 1));
                for (int z = 0; z < h; z++) {
                    for (int x = 0; x < w; x++) {
                        blocks[(y * h + z) * w + x] = tile;
                    }
                }
            }
        } else if (type == RubyDungTitleScreen.WorldType.DEFAULT) {
            generateSeededTerrain(blocks, w, h, d, seed);
        } else {
            // CLASSIC: original RubyDung-style flat/gentle-hill terrain up to ~half depth
            int surface = Math.max(4, Math.min(d - 4, d / 2));
            for (int z = 0; z < h; z++) {
                for (int x = 0; x < w; x++) {
                    int hill = (int) Math.round(Math.sin(x * 0.08) * 1.5 + Math.cos(z * 0.08) * 1.5);
                    int topY = Math.max(1, Math.min(d - 2, surface + hill));
                    for (int y = 0; y <= topY; y++) {
                        byte tile = (byte) (y == topY ? 2 : (y >= topY - 2 ? 3 : 1));
                        blocks[(y * h + z) * w + x] = tile;
                    }
                }
            }
        }

        // Bedrock forms the unbreakable bottom layer in every generated world type.
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                blocks[z * w + x] = (byte) RubyDungBlockRenderer.ID_BEDROCK;
            }
        }

        world.setBlocks(blocks);
        int spawnX = w / 2;
        int spawnZ = h / 2;
        if (type != RubyDungTitleScreen.WorldType.FLAT && w >= 8 && h >= 8 && d >= 6) {
            placeRubyShowcase(world, spawnX + 3, spawnZ, w, h, d);
        }
        if (player != null) {
            int spawnY = findTopSolidY(world, spawnX, spawnZ, d) + 2;
            player.setPosition(spawnX + 0.5, spawnY, spawnZ + 0.5);
            player.setVelocity(0f, 0f, 0f);
        }
    }

    /** Places a small marker of custom Ruby Blocks near spawn so players spot it immediately. */
    private static void placeRubyShowcase(VintageWorldAccess world, int cx, int cz, int w, int h, int d) {
        if (cx < 0 || cz < 0 || cx >= w || cz >= h) return;
        int ground = findTopSolidY(world, cx, cz, d);
        if (ground + 2 < d) {
            world.setBlockId(cx, ground + 1, cz, RubyDungBlockRenderer.ID_RUBY_BLOCK);
            if (cx + 1 < w) {
                world.setBlockId(cx + 1, ground + 1, cz, RubyDungBlockRenderer.ID_RUBY_BLOCK);
            }
            world.setBlockId(cx, ground + 2, cz, RubyDungBlockRenderer.ID_RUBY_BLOCK);
        }
    }

    private static void generateSeededTerrain(byte[] blocks, int w, int h, int d, long seed) {
        Random rng = new Random(seed);
        double offX1 = rng.nextDouble() * 1024.0;
        double offZ1 = rng.nextDouble() * 1024.0;
        double offX2 = rng.nextDouble() * 1024.0;
        double offZ2 = rng.nextDouble() * 1024.0;

        int baseHeight = Math.max(6, d / 2);
        for (int z = 0; z < h; z++) {
            for (int x = 0; x < w; x++) {
                double n1 = valueNoise((x + offX1) * 0.04, (z + offZ1) * 0.04, seed);
                double n2 = valueNoise((x + offX2) * 0.11, (z + offZ2) * 0.11, seed ^ 0x9E3779B97F4A7C15L);
                int topY = (int) Math.round(baseHeight + (n1 - 0.5) * (d * 0.32) + (n2 - 0.5) * 4.0);
                topY = Math.max(2, Math.min(d - 2, topY));
                for (int y = 0; y <= topY; y++) {
                    byte tile = (byte) (y == topY ? 2 : (y >= topY - 3 ? 3 : 1));
                    blocks[(y * h + z) * w + x] = tile;
                }
            }
        }
    }

    private static double valueNoise(double x, double z, long seed) {
        int xi = (int) Math.floor(x);
        int zi = (int) Math.floor(z);
        double fx = x - xi;
        double fz = z - zi;
        double ux = fx * fx * (3.0 - 2.0 * fx);
        double uz = fz * fz * (3.0 - 2.0 * fz);
        double v00 = hash2D(xi, zi, seed);
        double v10 = hash2D(xi + 1, zi, seed);
        double v01 = hash2D(xi, zi + 1, seed);
        double v11 = hash2D(xi + 1, zi + 1, seed);
        double i1 = v00 + (v10 - v00) * ux;
        double i2 = v01 + (v11 - v01) * ux;
        return i1 + (i2 - i1) * uz;
    }

    private static double hash2D(int x, int z, long seed) {
        long n = seed ^ (x * 341873128712L) ^ (z * 132897987541L);
        n = (n ^ (n >>> 30)) * 0xBF58476D1CE4E5B9L;
        n = (n ^ (n >>> 27)) * 0x94D049BB133111EBL;
        n = n ^ (n >>> 31);
        return ((n >>> 11) & 0x1FFFFFL) / (double) (1L << 21);
    }

    private static int findTopSolidY(VintageWorldAccess world, int x, int z, int d) {
        for (int y = d - 1; y >= 0; y--) {
            if (world.isSolid(x, y, z)) return y;
        }
        return d / 2;
    }

    public static RubyDungWorldStore.WorldData captureWorldData(
            VintageWorldAccess world, VintagePlayerAccess player) {
        int w = world.getWidth();
        int h = world.getHeight();
        int d = world.getDepth();
        byte[] raw = world.getBlocksCopy();
        List<RubyDungWorldStore.Block> blocks = new ArrayList<RubyDungWorldStore.Block>();
        if (raw != null && w > 0 && h > 0 && d > 0) {
            for (int y = 0; y < d; y++) {
                for (int z = 0; z < h; z++) {
                    for (int x = 0; x < w; x++) {
                        int id = raw[(y * h + z) * w + x] & 0xFF;
                        if (id != 0) {
                            blocks.add(new RubyDungWorldStore.Block(x, y, z, id));
                        }
                    }
                }
            }
        }
        double px = player != null ? player.getX() : w / 2.0;
        double py = player != null ? player.getY() : d / 2.0 + 2.0;
        double pz = player != null ? player.getZ() : h / 2.0;
        float yaw = player != null ? player.getYaw() : 0f;
        float pitch = player != null ? player.getPitch() : 0f;
        return new RubyDungWorldStore.WorldData(blocks, px, py, pz, yaw, pitch);
    }

    public static void applyWorldData(VintageWorldAccess world, VintagePlayerAccess player,
                                      RubyDungWorldStore.WorldData data) {
        int w = world.getWidth();
        int h = world.getHeight();
        int d = world.getDepth();
        byte[] raw = new byte[w * h * d];
        Arrays.fill(raw, (byte) 0);
        for (RubyDungWorldStore.Block b : data.blocks) {
            if (b.x >= 0 && b.x < w && b.y >= 0 && b.y < d && b.z >= 0 && b.z < h) {
                raw[(b.y * h + b.z) * w + b.x] = (byte) b.id;
            }
        }
        world.setBlocks(raw);
        if (player != null) {
            player.setPosition(data.playerX, data.playerY, data.playerZ);
            player.setRotation(data.playerYaw, data.playerPitch);
            player.setVelocity(0f, 0f, 0f);
        }
    }
}
