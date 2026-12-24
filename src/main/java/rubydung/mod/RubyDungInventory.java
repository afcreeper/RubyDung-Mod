package rubydung.mod;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Validated player inventory data model for RubyDung-Mod.
 * Slots 0..8 are the hotbar; slots 9..35 are main storage.
 */
public final class RubyDungInventory {
    public static final int HOTBAR_SIZE = 9;
    public static final int STORAGE_SIZE = 27;
    public static final int TOTAL_SLOTS = HOTBAR_SIZE + STORAGE_SIZE;
    public static final int MAX_STACK_LIMIT = 64;
    private static final int SERIAL_VERSION = 1;
    private static final int SERIAL_MAGIC = 0x5244494E; // RDIN

    public static final class ItemStack {
        public final int itemId;
        public final int count;
        public final int maxStack;

        public ItemStack(int itemId, int count, int maxStack) {
            if (itemId <= 0) throw new IllegalArgumentException("Item ID must be positive: " + itemId);
            if (maxStack < 1 || maxStack > MAX_STACK_LIMIT) {
                throw new IllegalArgumentException("Max stack must be 1.." + MAX_STACK_LIMIT + ": " + maxStack);
            }
            if (count < 1 || count > maxStack) {
                throw new IllegalArgumentException("Stack count must be 1.." + maxStack + ": " + count);
            }
            this.itemId = itemId;
            this.count = count;
            this.maxStack = maxStack;
        }

        public ItemStack withCount(int newCount) {
            return new ItemStack(itemId, newCount, maxStack);
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ItemStack)) return false;
            ItemStack other = (ItemStack) o;
            return itemId == other.itemId && count == other.count && maxStack == other.maxStack;
        }

        @Override
        public int hashCode() {
            return (itemId * 31 + count) * 31 + maxStack;
        }

        @Override
        public String toString() {
            return "ItemStack{id=" + itemId + ", count=" + count + "/" + maxStack + "}";
        }
    }

    private final ItemStack[] slots = new ItemStack[TOTAL_SLOTS];
    private final Map<Integer, Integer> maxStacks = new HashMap<Integer, Integer>();
    private final Map<Integer, String> itemNames = new HashMap<Integer, String>();
    private final Map<Integer, Boolean> placeable = new HashMap<Integer, Boolean>();
    private int selectedSlot = 0;

    public RubyDungInventory() {
        registerDefaultCatalog();
    }

    private void registerDefaultCatalog() {
        registerItem(RubyDungBlockRenderer.ID_ROCK, "Rock", 64, true);
        registerItem(RubyDungBlockRenderer.ID_GRASS, "Grass Block", 64, true);
        registerItem(3, "Dirt", 64, true);
        registerItem(4, "Cobblestone", 64, true);
        registerItem(5, "Wood Planks", 64, true);
        registerItem(6, "Sapling", 64, true);
        registerItem(7, "Ruby Block", 64, true);
        registerItem(RubyDungBlockRenderer.ID_STONE, "Stone", 64, true);
        registerItem(101, "Pickaxe", 1, false);
        registerItem(102, "Shovel", 1, false);
    }

    public void registerItem(int itemId, String name, int maxStack, boolean isPlaceableBlock) {
        if (itemId <= 0) throw new IllegalArgumentException("Item ID must be positive: " + itemId);
        if (maxStack < 1 || maxStack > MAX_STACK_LIMIT) {
            throw new IllegalArgumentException("Max stack must be 1.." + MAX_STACK_LIMIT + ": " + maxStack);
        }
        maxStacks.put(Integer.valueOf(itemId), Integer.valueOf(maxStack));
        itemNames.put(Integer.valueOf(itemId), name == null || name.isEmpty() ? ("Item " + itemId) : name);
        placeable.put(Integer.valueOf(itemId), Boolean.valueOf(isPlaceableBlock));
    }

    public boolean isValidItemId(int itemId) {
        return itemId > 0 && maxStacks.containsKey(Integer.valueOf(itemId));
    }

    public int getMaxStack(int itemId) {
        Integer value = maxStacks.get(Integer.valueOf(itemId));
        if (value == null) throw new IllegalArgumentException("Unknown item ID: " + itemId);
        return value.intValue();
    }

    public String getItemName(int itemId) {
        String name = itemNames.get(Integer.valueOf(itemId));
        return name != null ? name : ("Item " + itemId);
    }

    public boolean isPlaceableBlock(int itemId) {
        Boolean flag = placeable.get(Integer.valueOf(itemId));
        return flag != null && flag.booleanValue() && itemId >= 1 && itemId <= 255;
    }

    public int getSelectedSlot() {
        return selectedSlot;
    }

    public void selectHotbarSlot(int slot) {
        if (slot < 0 || slot >= HOTBAR_SIZE) {
            throw new IllegalArgumentException("Hotbar slot must be 0.." + (HOTBAR_SIZE - 1) + ": " + slot);
        }
        selectedSlot = slot;
    }

    public void cycleHotbarSlot(int delta) {
        int next = (selectedSlot + delta) % HOTBAR_SIZE;
        if (next < 0) next += HOTBAR_SIZE;
        selectedSlot = next;
    }

    public ItemStack getHeldItem() {
        return slots[selectedSlot];
    }

    public ItemStack getSlot(int index) {
        checkSlotIndex(index);
        return slots[index];
    }

    public void setSlot(int index, int itemId, int count) {
        checkSlotIndex(index);
        if (count == 0) {
            slots[index] = null;
            return;
        }
        if (!isValidItemId(itemId)) {
            throw new IllegalArgumentException("Invalid or unregistered item ID: " + itemId);
        }
        int max = getMaxStack(itemId);
        if (count < 0 || count > max) {
            throw new IllegalArgumentException("Count must be 0.." + max + " for item " + itemId + ": " + count);
        }
        slots[index] = new ItemStack(itemId, count, max);
    }

    public void clearSlot(int index) {
        checkSlotIndex(index);
        slots[index] = null;
    }

    public void clear() {
        for (int i = 0; i < slots.length; i++) slots[i] = null;
        selectedSlot = 0;
    }

    public void giveStarterItems() {
        clear();
        setSlot(0, RubyDungBlockRenderer.ID_ROCK, 64); // Original RubyDung Rock
        setSlot(1, RubyDungBlockRenderer.ID_GRASS, 64); // Grass Block
        setSlot(2, 3, 64);   // Dirt
        setSlot(3, 4, 64);   // Cobblestone
        setSlot(4, 5, 64);   // Wood Planks
        setSlot(5, 6, 16);   // Sapling
        setSlot(6, 7, 16);   // Ruby Block (new custom block)
        setSlot(7, 101, 1);  // Pickaxe
        setSlot(8, 102, 1);  // Shovel
        setSlot(9, RubyDungBlockRenderer.ID_STONE, 64); // New Stone block
        selectedSlot = 6;    // Start holding Ruby Block for easy first-test visibility
    }

    public int countOf(int itemId) {
        if (itemId <= 0) return 0;
        int total = 0;
        for (int i = 0; i < slots.length; i++) {
            ItemStack s = slots[i];
            if (s != null && s.itemId == itemId) total += s.count;
        }
        return total;
    }

    public boolean contains(int itemId, int minCount) {
        if (minCount <= 0) return true;
        return countOf(itemId) >= minCount;
    }

    public boolean canAdd(int itemId, int count) {
        if (!isValidItemId(itemId) || count < 0) return false;
        if (count == 0) return true;
        int max = getMaxStack(itemId);
        int capacity = 0;
        for (int i = 0; i < slots.length; i++) {
            ItemStack s = slots[i];
            if (s == null) capacity += max;
            else if (s.itemId == itemId) capacity += (s.maxStack - s.count);
            if (capacity >= count) return true;
        }
        return false;
    }

    /**
     * Adds up to {@code count} items into existing matching stacks first, then empty slots.
     * Returns the leftover count that could not fit (0 when all items were added).
     */
    public int add(int itemId, int count) {
        if (!isValidItemId(itemId)) {
            throw new IllegalArgumentException("Invalid or unregistered item ID: " + itemId);
        }
        if (count < 0) {
            throw new IllegalArgumentException("Cannot add negative count: " + count);
        }
        if (count == 0) return 0;

        int max = getMaxStack(itemId);
        int remaining = count;

        // First fill existing partial stacks
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            ItemStack s = slots[i];
            if (s != null && s.itemId == itemId && s.count < s.maxStack) {
                int add = Math.min(remaining, s.maxStack - s.count);
                slots[i] = s.withCount(s.count + add);
                remaining -= add;
            }
        }
        // Then fill empty slots (hotbar 0..8 first, then storage 9..35)
        for (int i = 0; i < slots.length && remaining > 0; i++) {
            if (slots[i] == null) {
                int add = Math.min(remaining, max);
                slots[i] = new ItemStack(itemId, add, max);
                remaining -= add;
            }
        }
        return remaining;
    }

    /** Atomically removes {@code count} items of {@code itemId}. Returns false if insufficient. */
    public boolean remove(int itemId, int count) {
        if (count < 0) throw new IllegalArgumentException("Cannot remove negative count: " + count);
        if (count == 0) return true;
        if (countOf(itemId) < count) return false;

        int remaining = count;
        for (int i = slots.length - 1; i >= 0 && remaining > 0; i--) {
            ItemStack s = slots[i];
            if (s != null && s.itemId == itemId) {
                int take = Math.min(remaining, s.count);
                int left = s.count - take;
                slots[i] = left == 0 ? null : s.withCount(left);
                remaining -= take;
            }
        }
        return true;
    }

    /** Consumes {@code count} from the currently selected hotbar slot. */
    public boolean consumeHeldItem(int count) {
        if (count < 0) throw new IllegalArgumentException("Cannot consume negative count: " + count);
        if (count == 0) return true;
        ItemStack held = slots[selectedSlot];
        if (held == null || held.count < count) return false;
        int left = held.count - count;
        slots[selectedSlot] = left == 0 ? null : held.withCount(left);
        return true;
    }

    /** Moves, combines (if same item ID), or swaps items between two slots. */
    public boolean moveSlot(int from, int to) {
        checkSlotIndex(from);
        checkSlotIndex(to);
        if (from == to) return false;
        ItemStack src = slots[from];
        if (src == null) return false;
        ItemStack dst = slots[to];

        if (dst == null) {
            slots[to] = src;
            slots[from] = null;
            return true;
        }
        if (dst.itemId == src.itemId) {
            if (dst.count >= dst.maxStack) return false;
            int transfer = Math.min(src.count, dst.maxStack - dst.count);
            slots[to] = dst.withCount(dst.count + transfer);
            int left = src.count - transfer;
            slots[from] = left == 0 ? null : src.withCount(left);
            return true;
        }
        // Swap incompatible stacks
        slots[to] = src;
        slots[from] = dst;
        return true;
    }

    /** Splits half (rounded up) of {@code from} into {@code to} if empty or matching. */
    public boolean splitSlot(int from, int to) {
        checkSlotIndex(from);
        checkSlotIndex(to);
        if (from == to) return false;
        ItemStack src = slots[from];
        if (src == null) return false;
        int half = (src.count + 1) / 2;
        ItemStack dst = slots[to];

        if (dst == null) {
            slots[to] = new ItemStack(src.itemId, half, src.maxStack);
            int left = src.count - half;
            slots[from] = left == 0 ? null : src.withCount(left);
            return true;
        }
        if (dst.itemId == src.itemId && dst.count < dst.maxStack) {
            int transfer = Math.min(half, dst.maxStack - dst.count);
            slots[to] = dst.withCount(dst.count + transfer);
            int left = src.count - transfer;
            slots[from] = left == 0 ? null : src.withCount(left);
            return true;
        }
        return false;
    }

    /** Moves exactly 1 item from {@code from} to {@code to} if empty or matching with room. */
    public boolean moveSingle(int from, int to) {
        checkSlotIndex(from);
        checkSlotIndex(to);
        if (from == to) return false;
        ItemStack src = slots[from];
        if (src == null) return false;
        ItemStack dst = slots[to];

        if (dst == null) {
            slots[to] = new ItemStack(src.itemId, 1, src.maxStack);
            int left = src.count - 1;
            slots[from] = left == 0 ? null : src.withCount(left);
            return true;
        }
        if (dst.itemId == src.itemId && dst.count < dst.maxStack) {
            slots[to] = dst.withCount(dst.count + 1);
            int left = src.count - 1;
            slots[from] = left == 0 ? null : src.withCount(left);
            return true;
        }
        return false;
    }

    public byte[] encode() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(SERIAL_MAGIC);
        out.writeInt(SERIAL_VERSION);
        out.writeInt(selectedSlot);
        out.writeInt(TOTAL_SLOTS);
        for (int i = 0; i < TOTAL_SLOTS; i++) {
            ItemStack s = slots[i];
            if (s == null) {
                out.writeInt(0);
                out.writeInt(0);
            } else {
                out.writeInt(s.itemId);
                out.writeInt(s.count);
            }
        }
        out.flush();
        return bytes.toByteArray();
    }

    /**
     * Decodes inventory bytes into this instance. Returns {@code false} if the
     * data is corrupted or invalid, leaving this inventory unchanged.
     */
    public boolean decode(byte[] raw) {
        if (raw == null || raw.length < 16) return false;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(raw));
            if (in.readInt() != SERIAL_MAGIC) return false;
            if (in.readInt() != SERIAL_VERSION) return false;
            int sel = in.readInt();
            int count = in.readInt();
            if (sel < 0 || sel >= HOTBAR_SIZE || count != TOTAL_SLOTS) return false;

            ItemStack[] parsed = new ItemStack[TOTAL_SLOTS];
            for (int i = 0; i < TOTAL_SLOTS; i++) {
                int id = in.readInt();
                int qty = in.readInt();
                if (id == 0 && qty == 0) {
                    parsed[i] = null;
                } else {
                    if (!isValidItemId(id)) return false;
                    int max = getMaxStack(id);
                    if (qty < 1 || qty > max) return false;
                    parsed[i] = new ItemStack(id, qty, max);
                }
            }
            if (in.available() != 0) return false;
            System.arraycopy(parsed, 0, slots, 0, TOTAL_SLOTS);
            selectedSlot = sel;
            return true;
        } catch (IOException ex) {
            return false;
        }
    }

    private static void checkSlotIndex(int index) {
        if (index < 0 || index >= TOTAL_SLOTS) {
            throw new IndexOutOfBoundsException("Inventory slot must be 0.." + (TOTAL_SLOTS - 1) + ": " + index);
        }
    }
}
