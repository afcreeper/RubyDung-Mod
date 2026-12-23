package rubydung.mod;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * Versioned, file-based world storage for RubyDung-Mod.
 *
 * Game integration converts its live level to/from WorldData. This class does
 * not assume or reflect into private fields of the original prototype.
 */
public final class RubyDungWorldStore {
    private static final int MAGIC = 0x52445744; // RDWD
    private static final int FORMAT_VERSION = 1;
    private static final int MAX_BLOCKS = 4_000_000;
    private static final int MAX_STRING_BYTES = 16_384;

    private final Path savesDirectory;

    public RubyDungWorldStore(Path gameDirectory) throws IOException {
        if (gameDirectory == null) throw new IllegalArgumentException("gameDirectory cannot be null");
        this.savesDirectory = gameDirectory.resolve("saves").toAbsolutePath().normalize();
        Files.createDirectories(this.savesDirectory);
    }

    public static final class WorldInfo {
        public final String id;
        public final String name;
        public final RubyDungTitleScreen.WorldType type;
        public final long seed;
        public final long lastPlayed;

        private WorldInfo(String id, String name, RubyDungTitleScreen.WorldType type,
                          long seed, long lastPlayed) {
            this.id = id;
            this.name = name;
            this.type = type;
            this.seed = seed;
            this.lastPlayed = lastPlayed;
        }
    }

    public static final class Block {
        public final int x, y, z, id;
        public Block(int x, int y, int z, int id) {
            if (id < 0) throw new IllegalArgumentException("Block id cannot be negative");
            this.x = x; this.y = y; this.z = z; this.id = id;
        }
    }

    /** Snapshot supplied by a game adapter; coordinates and block IDs are game-defined. */
    public static final class WorldData {
        public final List<Block> blocks;
        public final double playerX, playerY, playerZ;
        public final float playerYaw, playerPitch;

        public WorldData(List<Block> blocks, double playerX, double playerY, double playerZ,
                         float playerYaw, float playerPitch) {
            if (blocks == null) throw new IllegalArgumentException("blocks cannot be null");
            if (blocks.size() > MAX_BLOCKS) throw new IllegalArgumentException("Too many blocks");
            this.blocks = Collections.unmodifiableList(new ArrayList<Block>(blocks));
            this.playerX = playerX; this.playerY = playerY; this.playerZ = playerZ;
            this.playerYaw = playerYaw; this.playerPitch = playerPitch;
        }
    }

    /** Creates a unique save folder and writes its initial snapshot. Returns its stable ID. */
    public synchronized String create(RubyDungTitleScreen.WorldSettings settings,
                                      WorldData data) throws IOException {
        validateSettings(settings);
        String id = UUID.randomUUID().toString();
        Path folder = worldFolder(id);
        Files.createDirectory(folder);
        try {
            writeMetadata(folder, settings, System.currentTimeMillis());
            saveData(folder, data);
        } catch (IOException e) {
            deleteTree(folder);
            throw e;
        }
        return id;
    }

    public synchronized List<WorldInfo> list() throws IOException {
        List<WorldInfo> result = new ArrayList<WorldInfo>();
        try (java.nio.file.DirectoryStream<Path> dirs = Files.newDirectoryStream(savesDirectory)) {
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir)) continue;
                try {
                    Properties p = readProperties(dir.resolve("world.properties"));
                    String id = p.getProperty("id");
                    String name = p.getProperty("name");
                    RubyDungTitleScreen.WorldType type =
                            RubyDungTitleScreen.WorldType.valueOf(p.getProperty("type"));
                    long seed = Long.parseLong(p.getProperty("seed"));
                    long played = Long.parseLong(p.getProperty("lastPlayed", "0"));
                    if (id != null && id.equals(dir.getFileName().toString()) && name != null) {
                        result.add(new WorldInfo(id, name, type, seed, played));
                    }
                } catch (Exception ignored) {
                    // A malformed save is omitted from the menu, not allowed to break listing.
                }
            }
        }
        Collections.sort(result, new java.util.Comparator<WorldInfo>() {
            public int compare(WorldInfo a, WorldInfo b) {
                return Long.compare(b.lastPlayed, a.lastPlayed);
            }
        });
        return Collections.unmodifiableList(result);
    }

    public synchronized WorldInfo getInfo(String id) throws IOException {
        Path folder = worldFolder(id);
        Properties p = readProperties(folder.resolve("world.properties"));
        if (!id.equals(p.getProperty("id"))) throw new IOException("Save ID mismatch");
        try {
            return new WorldInfo(id, p.getProperty("name"),
                    RubyDungTitleScreen.WorldType.valueOf(p.getProperty("type")),
                    Long.parseLong(p.getProperty("seed")),
                    Long.parseLong(p.getProperty("lastPlayed", "0")));
        } catch (RuntimeException e) {
            throw new IOException("Invalid world metadata", e);
        }
    }

    public synchronized WorldData load(String id) throws IOException {
        Path folder = worldFolder(id);
        getInfo(id); // Validate metadata and identity before reading world data.
        try (DataInputStream in = new DataInputStream(
                new BufferedInputStream(Files.newInputStream(folder.resolve("world.dat"))))) {
            if (in.readInt() != MAGIC) throw new IOException("Not a RubyDung world save");
            int version = in.readInt();
            if (version != FORMAT_VERSION) throw new IOException("Unsupported save version: " + version);
            int count = in.readInt();
            if (count < 0 || count > MAX_BLOCKS) throw new IOException("Invalid block count");
            List<Block> blocks = new ArrayList<Block>(count);
            for (int i = 0; i < count; i++) blocks.add(new Block(in.readInt(), in.readInt(), in.readInt(), in.readInt()));
            double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
            float yaw = in.readFloat(), pitch = in.readFloat();
            if (in.read() != -1) throw new IOException("Unexpected trailing save data");
            return new WorldData(blocks, x, y, z, yaw, pitch);
        } catch (java.io.EOFException e) {
            throw new IOException("World save is incomplete or corrupted", e);
        }
    }

    public synchronized void save(String id, WorldData data) throws IOException {
        Path folder = worldFolder(id);
        getInfo(id);
        saveData(folder, data);
        Properties p = readProperties(folder.resolve("world.properties"));
        p.setProperty("lastPlayed", Long.toString(System.currentTimeMillis()));
        writeProperties(folder, p);
    }

    public synchronized void rename(String id, String newName) throws IOException {
        String name = validateName(newName);
        Path folder = worldFolder(id);
        getInfo(id);
        Properties p = readProperties(folder.resolve("world.properties"));
        p.setProperty("name", name);
        writeProperties(folder, p);
    }

    public synchronized void delete(String id) throws IOException {
        deleteTree(worldFolder(id));
    }

    private void saveData(Path folder, WorldData data) throws IOException {
        if (data == null || data.blocks.size() > MAX_BLOCKS) throw new IllegalArgumentException("Invalid world data");
        Path target = folder.resolve("world.dat");
        Path temp = folder.resolve("world.dat.tmp");
        try (DataOutputStream out = new DataOutputStream(
                new BufferedOutputStream(Files.newOutputStream(temp)))) {
            out.writeInt(MAGIC); out.writeInt(FORMAT_VERSION); out.writeInt(data.blocks.size());
            for (Block b : data.blocks) {
                out.writeInt(b.x); out.writeInt(b.y); out.writeInt(b.z); out.writeInt(b.id);
            }
            out.writeDouble(data.playerX); out.writeDouble(data.playerY); out.writeDouble(data.playerZ);
            out.writeFloat(data.playerYaw); out.writeFloat(data.playerPitch);
        }
        moveReplace(temp, target);
    }

    private void writeMetadata(Path folder, RubyDungTitleScreen.WorldSettings settings,
                               long lastPlayed) throws IOException {
        Properties p = new Properties();
        p.setProperty("id", folder.getFileName().toString());
        p.setProperty("name", validateName(settings.name));
        p.setProperty("type", settings.type.name());
        p.setProperty("seed", Long.toString(settings.seed));
        p.setProperty("randomSeed", Boolean.toString(settings.randomSeed));
        p.setProperty("flatLayers", Integer.toString(settings.flatLayers));
        p.setProperty("lastPlayed", Long.toString(lastPlayed));
        writeProperties(folder, p);
    }

    private void writeProperties(Path folder, Properties p) throws IOException {
        Path temp = folder.resolve("world.properties.tmp");
        try (java.io.OutputStream out = Files.newOutputStream(temp)) {
            p.store(out, "RubyDung world metadata; format " + FORMAT_VERSION);
        }
        moveReplace(temp, folder.resolve("world.properties"));
    }

    private Properties readProperties(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("World metadata is missing");
        Properties p = new Properties();
        try (java.io.InputStream in = Files.newInputStream(file)) { p.load(in); }
        return p;
    }

    private Path worldFolder(String id) throws IOException {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}")) throw new IOException("Invalid world ID");
        Path folder = savesDirectory.resolve(id).normalize();
        if (!folder.getParent().equals(savesDirectory)) throw new IOException("Invalid save path");
        if (!Files.isDirectory(folder)) throw new IOException("World not found: " + id);
        return folder;
    }

    private static String validateName(String name) {
        if (name == null) throw new IllegalArgumentException("World name cannot be null");
        String clean = name.trim();
        if (clean.length() == 0 || clean.length() > 64) throw new IllegalArgumentException("World name must be 1-64 characters");
        return clean;
    }

    private static void validateSettings(RubyDungTitleScreen.WorldSettings settings) {
        if (settings == null || settings.type == null) throw new IllegalArgumentException("Invalid world settings");
        validateName(settings.name);
        if (settings.flatLayers < 1 || settings.flatLayers > 64) throw new IllegalArgumentException("Flat layers must be 1-64");
    }

    private static void moveReplace(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void deleteTree(Path root) throws IOException {
        if (!Files.exists(root)) return;
        try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
            Path[] all = paths.sorted(java.util.Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path path : all) Files.deleteIfExists(path);
        }
    }
}
