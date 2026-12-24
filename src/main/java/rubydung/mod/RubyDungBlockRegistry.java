package rubydung.mod;

import vintage.api.VintageBlockDefinition;
import vintage.api.VintageRegistry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Maps public, decimal-string block IDs to the compact byte-sized IDs used by
 * the original RubyDung Level storage.
 *
 * Public IDs are strings on purpose: leading zeroes are significant, and IDs
 * longer than seven digits are supported. The original game's byte storage
 * still limits one running world to 255 non-air block slots.
 */
public final class RubyDungBlockRegistry {
    public static final String AIR_ID = "0000000";
    public static final int AIR_STORAGE_ID = 0;

    public static final class Entry {
        public final String logicalId;
        public final int storageId;
        public final VintageBlockDefinition definition;

        private Entry(String logicalId, int storageId, VintageBlockDefinition definition) {
            this.logicalId = logicalId;
            this.storageId = storageId;
            this.definition = definition;
        }
    }

    private final Map<String, Entry> byLogicalId = new LinkedHashMap<String, Entry>();
    private final Map<Integer, Entry> byStorageId = new LinkedHashMap<Integer, Entry>();
    private int nextStorageId = 1;

    public RubyDungBlockRegistry() {
        // Air is reserved and is not registered as a normal block definition.
    }

    public synchronized int registerBlock(String logicalId, VintageBlockDefinition definition) {
        while (nextStorageId <= 255 && byStorageId.containsKey(Integer.valueOf(nextStorageId))) {
            nextStorageId++;
        }
        if (nextStorageId > 255) {
            throw new IllegalStateException("RubyDung's byte-sized world storage has no free block IDs");
        }
        int storageId = nextStorageId++;
        registerBlock(logicalId, storageId, definition);
        return storageId;
    }

    public synchronized void registerBlock(String logicalId, int storageId,
                                            VintageBlockDefinition definition) {
        validateLogicalId(logicalId);
        if (AIR_ID.equals(logicalId)) {
            throw new IllegalArgumentException("0000000 is reserved for Air");
        }
        if (storageId < 1 || storageId > 255) {
            throw new IllegalArgumentException("Storage ID must be 1..255: " + storageId);
        }
        if (definition == null) throw new IllegalArgumentException("Block definition is required");
        if (byLogicalId.containsKey(logicalId)) {
            throw new IllegalArgumentException("Duplicate logical block ID: " + logicalId);
        }
        if (byStorageId.containsKey(Integer.valueOf(storageId))) {
            throw new IllegalArgumentException("Storage ID is already assigned: " + storageId);
        }
        Entry entry = new Entry(logicalId, storageId, definition);
        byLogicalId.put(logicalId, entry);
        byStorageId.put(Integer.valueOf(storageId), entry);
        if (storageId >= nextStorageId) nextStorageId = storageId + 1;
    }

    public synchronized void registerAll(VintageRegistry vintageRegistry) {
        if (vintageRegistry == null) throw new IllegalArgumentException("Vintage registry is required");
        for (Entry entry : byStorageId.values()) {
            vintageRegistry.registerBlock(entry.definition, entry.storageId);
        }
    }

    public synchronized int getStorageId(String logicalId) {
        if (AIR_ID.equals(logicalId)) return AIR_STORAGE_ID;
        Entry entry = byLogicalId.get(logicalId);
        if (entry == null) throw new IllegalArgumentException("Unknown logical block ID: " + logicalId);
        return entry.storageId;
    }

    public synchronized String getLogicalId(int storageId) {
        if (storageId == AIR_STORAGE_ID) return AIR_ID;
        Entry entry = byStorageId.get(Integer.valueOf(storageId));
        return entry == null ? null : entry.logicalId;
    }

    public synchronized Entry get(String logicalId) {
        return byLogicalId.get(logicalId);
    }

    public synchronized Map<String, Entry> entries() {
        return Collections.unmodifiableMap(new LinkedHashMap<String, Entry>(byLogicalId));
    }

    private static void validateLogicalId(String logicalId) {
        if (logicalId == null || logicalId.length() < 7) {
            throw new IllegalArgumentException("Logical block IDs must contain at least seven digits");
        }
        for (int i = 0; i < logicalId.length(); i++) {
            char c = logicalId.charAt(i);
            if (c < '0' || c > '9') {
                throw new IllegalArgumentException("Logical block IDs must contain digits only: " + logicalId);
            }
        }
    }
}
