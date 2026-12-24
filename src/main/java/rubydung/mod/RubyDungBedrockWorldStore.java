package rubydung.mod;

import org.iq80.leveldb.DB;
import org.iq80.leveldb.DBFactory;
import org.iq80.leveldb.Options;
import org.iq80.leveldb.WriteBatch;
import org.iq80.leveldb.impl.Iq80DBFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

/**
 * Compact LevelDB-backed world storage inspired by Minecraft Bedrock's use of
 * LevelDB. The keys and values are RubyDung-Mod's own format, not Bedrock's.
 */
public final class RubyDungBedrockWorldStore {
    private static final byte[] DATA_KEY = bytes("rubydung:world:data");
    private static final byte[] INVENTORY_KEY = bytes("rubydung:world:inventory");
    private static final byte[] DROPPED_ITEMS_KEY = bytes("rubydung:world:dropped_items");
    private static final int DATA_VERSION = 1;
    private static final int MAX_BLOCKS = 4_000_000;

    private final Path savesDirectory;
    private final DBFactory factory = new Iq80DBFactory();

    public RubyDungBedrockWorldStore(Path gameDirectory) throws IOException {
        if (gameDirectory == null) throw new IllegalArgumentException("gameDirectory cannot be null");
        savesDirectory = gameDirectory.resolve("saves").toAbsolutePath().normalize();
        Files.createDirectories(savesDirectory);
    }

    public static final class WorldInfo {
        public final String id, name;
        public final RubyDungTitleScreen.WorldType type;
        public final long seed, lastPlayed;

        private WorldInfo(String id, String name, RubyDungTitleScreen.WorldType type,
                          long seed, long lastPlayed) {
            this.id = id; this.name = name; this.type = type;
            this.seed = seed; this.lastPlayed = lastPlayed;
        }
    }

    public String create(RubyDungTitleScreen.WorldSettings settings,
                         RubyDungWorldStore.WorldData data) throws IOException {
        return create(settings, data, null);
    }

    public String create(RubyDungTitleScreen.WorldSettings settings,
                         RubyDungWorldStore.WorldData data,
                         byte[] inventoryBytes) throws IOException {
        validate(settings, data);
        String id = UUID.randomUUID().toString();
        Path folder = newFolder(id);
        Files.createDirectory(folder);
        try {
            writeMetadata(folder, id, settings, System.currentTimeMillis());
            save(id, data, inventoryBytes);
            return id;
        } catch (IOException | RuntimeException e) {
            deleteDirectory(folder);
            throw e;
        }
    }

    public List<WorldInfo> list() throws IOException {
        List<WorldInfo> worlds = new ArrayList<WorldInfo>();
        try (java.nio.file.DirectoryStream<Path> dirs = Files.newDirectoryStream(savesDirectory)) {
            for (Path dir : dirs) {
                if (!Files.isDirectory(dir)) continue;
                try {
                    if (!Files.isDirectory(dir.resolve("db"))) continue;
                    Properties p = readMetadata(dir);
                    String id = p.getProperty("id");
                    if (!dir.getFileName().toString().equals(id)) continue;
                    worlds.add(new WorldInfo(id, p.getProperty("name"),
                            RubyDungTitleScreen.WorldType.valueOf(p.getProperty("type")),
                            Long.parseLong(p.getProperty("seed")),
                            Long.parseLong(p.getProperty("lastPlayed", "0"))));
                } catch (RuntimeException ignored) {
                    // Ignore malformed entries so one damaged save does not hide others.
                } catch (IOException ignored) {
                    // Ignore folders that are not valid RubyDung saves.
                }
            }
        }
        Collections.sort(worlds, new Comparator<WorldInfo>() {
            public int compare(WorldInfo a, WorldInfo b) {
                return Long.compare(b.lastPlayed, a.lastPlayed);
            }
        });
        return Collections.unmodifiableList(worlds);
    }

    public RubyDungWorldStore.WorldData load(String id) throws IOException {
        Path dir = folder(id);
        Properties p = readMetadata(dir);
        if (!id.equals(p.getProperty("id"))) {
            throw new IOException("World metadata ID mismatch for " + id);
        }
        try (DB db = open(id, false)) {
            byte[] raw = db.get(DATA_KEY);
            if (raw == null) throw new IOException("World data is missing");
            return decode(raw);
        }
    }

    /** Returns raw saved inventory bytes for {@code id}, or {@code null} for older saves without inventory data. */
    public byte[] loadInventory(String id) throws IOException {
        Path dir = folder(id);
        Properties p = readMetadata(dir);
        if (!id.equals(p.getProperty("id"))) {
            throw new IOException("World metadata ID mismatch for " + id);
        }
        try (DB db = open(id, false)) {
            return db.get(INVENTORY_KEY);
        }
    }

    /** Returns serialized dropped-item entities, or null for legacy saves. */
    public byte[] loadDroppedItems(String id) throws IOException {
        Path dir = folder(id);
        Properties p = readMetadata(dir);
        if (!id.equals(p.getProperty("id"))) throw new IOException("World metadata ID mismatch for " + id);
        try (DB db = open(id, false)) {
            return db.get(DROPPED_ITEMS_KEY);
        }
    }

    public void save(String id, RubyDungWorldStore.WorldData data) throws IOException {

        save(id, data, null);
    }

    public void save(String id, RubyDungWorldStore.WorldData data, byte[] inventoryBytes) throws IOException {
        validateData(data);
        Path dir = folder(id);
        try (DB db = open(id, true); WriteBatch batch = db.createWriteBatch()) {
            batch.put(DATA_KEY, encode(data));
            if (inventoryBytes != null) {
                batch.put(INVENTORY_KEY, inventoryBytes);
            }
            db.write(batch);
        }
        Properties p = readMetadata(dir);
        p.setProperty("lastPlayed", Long.toString(System.currentTimeMillis()));
        writeProperties(dir, p);
    }

    public void rename(String id, String newName) throws IOException {
        String name = cleanName(newName);
        Path dir = folder(id);
        Properties p = readMetadata(dir);
        p.setProperty("name", name);
        writeProperties(dir, p);
    }

    public void delete(String id) throws IOException {
        Path dir = folder(id);
        try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
            Path[] all = paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path path : all) Files.deleteIfExists(path);
        }
    }

    private DB open(String id, boolean create) throws IOException {
        Options options = new Options().createIfMissing(create);
        return factory.open(folder(id).resolve("db").toFile(), options);
    }

    private byte[] encode(RubyDungWorldStore.WorldData data) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(DATA_VERSION);
        out.writeInt(data.blocks.size());
        for (RubyDungWorldStore.Block b : data.blocks) {
            out.writeInt(b.x); out.writeInt(b.y); out.writeInt(b.z); out.writeInt(b.id);
        }
        out.writeDouble(data.playerX); out.writeDouble(data.playerY); out.writeDouble(data.playerZ);
        out.writeFloat(data.playerYaw); out.writeFloat(data.playerPitch);
        out.flush();
        return bytes.toByteArray();
    }

    private RubyDungWorldStore.WorldData decode(byte[] raw) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
        int version = in.readInt();
        if (version != DATA_VERSION) throw new IOException("Unsupported RubyDung LevelDB data version: " + version);
        int count = in.readInt();
        if (count < 0 || count > MAX_BLOCKS) throw new IOException("Invalid block count");
        List<RubyDungWorldStore.Block> blocks = new ArrayList<RubyDungWorldStore.Block>(count);
        for (int i = 0; i < count; i++) {
            blocks.add(new RubyDungWorldStore.Block(in.readInt(), in.readInt(), in.readInt(), in.readInt()));
        }
        double x = in.readDouble(), y = in.readDouble(), z = in.readDouble();
        float yaw = in.readFloat(), pitch = in.readFloat();
        if (in.available() != 0) throw new IOException("Unexpected trailing world data");
        return new RubyDungWorldStore.WorldData(blocks, x, y, z, yaw, pitch);
    }

    private void writeMetadata(Path dir, String id, RubyDungTitleScreen.WorldSettings s,
                               long played) throws IOException {
        Properties p = new Properties();
        p.setProperty("id", id); p.setProperty("name", cleanName(s.name));
        p.setProperty("type", s.type.name()); p.setProperty("seed", Long.toString(s.seed));
        p.setProperty("randomSeed", Boolean.toString(s.randomSeed));
        p.setProperty("flatLayers", Integer.toString(s.flatLayers));
        p.setProperty("lastPlayed", Long.toString(played));
        writeProperties(dir, p);
    }

    private Properties readMetadata(Path dir) throws IOException {
        Path file = dir.resolve("world.properties");
        if (!Files.isRegularFile(file)) throw new IOException("Missing world metadata");
        Properties p = new Properties();
        try (java.io.InputStream in = Files.newInputStream(file)) { p.load(in); }
        return p;
    }

    private void writeProperties(Path dir, Properties p) throws IOException {
        Path temp = dir.resolve("world.properties.tmp");
        try (java.io.OutputStream out = Files.newOutputStream(temp)) {
            p.store(out, "RubyDung world metadata");
        }
        try {
            Files.move(temp, dir.resolve("world.properties"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, dir.resolve("world.properties"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private Path newFolder(String id) throws IOException {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}")) throw new IOException("Invalid world ID");
        Path dir = savesDirectory.resolve(id).normalize();
        if (!dir.getParent().equals(savesDirectory)) throw new IOException("Invalid save path");
        return dir;
    }

    private Path folder(String id) throws IOException {
        Path dir = newFolder(id);
        if (!Files.isDirectory(dir)) throw new IOException("World not found: " + id);
        return dir;
    }

    private static void validate(RubyDungTitleScreen.WorldSettings s,
                                 RubyDungWorldStore.WorldData data) {
        if (s == null || s.type == null) throw new IllegalArgumentException("Invalid world settings");
        cleanName(s.name);
        if (s.flatLayers < 1 || s.flatLayers > 64) throw new IllegalArgumentException("Flat layers must be 1-64");
        validateData(data);
    }

    private static void validateData(RubyDungWorldStore.WorldData data) {
        if (data == null || data.blocks.size() > MAX_BLOCKS)
            throw new IllegalArgumentException("Invalid world data");
    }

    private static String cleanName(String name) {
        if (name == null || name.trim().length() == 0 || name.trim().length() > 64)
            throw new IllegalArgumentException("World name must be 1-64 characters");
        return name.trim();
    }

    private static byte[] bytes(String s) { return s.getBytes(java.nio.charset.StandardCharsets.UTF_8); }

    private static void deleteDirectory(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (java.util.stream.Stream<Path> paths = Files.walk(dir)) {
            Path[] all = paths.sorted(Comparator.reverseOrder()).toArray(Path[]::new);
            for (Path path : all) Files.deleteIfExists(path);
        }
    }
}
