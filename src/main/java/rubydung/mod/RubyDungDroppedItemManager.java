package rubydung.mod;

import vintage.api.VintagePlayerAccess;
import vintage.api.VintageWorldAccess;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Mod-owned dropped item entities: simulation, pickup, rendering and save data. */
public final class RubyDungDroppedItemManager {
    private static final int MAGIC = 0x52444449; // RDDI
    private static final int VERSION = 2;
    public static final int TICKS_PER_SECOND = 20;
    public static final int DESPAWN_TICKS = 5 * 60 * TICKS_PER_SECOND;
    private static final int MAX_ITEMS = 10000;
    private static final double PICKUP_RADIUS_SQ = 1.65 * 1.65;
    private final List<DroppedItem> items = new ArrayList<DroppedItem>();
    private long nextId = 1L;

    public static final class DroppedItem {
        public final long id;
        public final int itemId;
        public int count;
        public int ageTicks;
        public double x, y, z, vx, vy, vz;
        private DroppedItem(long id, int itemId, int count, double x, double y, double z,
                            double vx, double vy, double vz) {
            this.id=id; this.itemId=itemId; this.count=count;
            this.x=x; this.y=y; this.z=z; this.vx=vx; this.vy=vy; this.vz=vz;
        }
    }

    public synchronized int size() { return items.size(); }
    public synchronized void clear() { items.clear(); nextId=1L; }

    public synchronized void spawn(int itemId, int count, double x, double y, double z) {
        if (itemId <= 0 || count <= 0 || !finite(x) || !finite(y) || !finite(z)) return;
        int remaining = count;
        while (remaining > 0 && items.size() < MAX_ITEMS) {
            int stack = Math.min(64, remaining);
            long id = nextId++;
            double angle = (id * 2.399963229728653);
            items.add(new DroppedItem(id, itemId, stack, x, y, z,
                    Math.cos(angle) * 0.055, 0.11, Math.sin(angle) * 0.055));
            remaining -= stack;
        }
    }

    public synchronized void tick(VintageWorldAccess world, VintagePlayerAccess player,
                                  RubyDungInventory inventory) {
        if (world == null) return;
        Iterator<DroppedItem> it = items.iterator();
        while (it.hasNext()) {
            DroppedItem item = it.next();
            if (++item.ageTicks >= DESPAWN_TICKS) { it.remove(); continue; }
            item.vy = Math.max(-0.35, item.vy - 0.04);
            double nx=item.x+item.vx, ny=item.y+item.vy, nz=item.z+item.vz;
            if (blocked(world, nx, ny, nz)) {
                if (item.vy < 0) {
                    item.y = Math.floor(item.y - 0.12) + 1.08;
                    item.vy = 0;
                } else {
                    item.vy = 0;
                }
            } else {
                item.x=nx; item.y=ny; item.z=nz;
            }
            item.vx *= 0.91; item.vz *= 0.91;
            if (Math.abs(item.vx)+Math.abs(item.vz) < 0.002) { item.vx=0; item.vz=0; }

            if (player != null && inventory != null) {
                double dx=item.x-player.getX(), dy=(item.y+0.15)-(player.getY()+0.8), dz=item.z-player.getZ();
                if (dx*dx+dy*dy+dz*dz <= PICKUP_RADIUS_SQ) {
                int leftover = inventory.add(item.itemId, item.count);
                int collected = item.count-leftover;
                item.count=leftover;
                if (collected > 0 && leftover == 0) it.remove();
                }
            }
        }
    }

    private static boolean blocked(VintageWorldAccess world, double x, double y, double z) {
        int bx=floor(x), by=floor(y-0.12), bz=floor(z);
        int w=world.getWidth(), h=world.getHeight(), d=world.getDepth();
        if (w>0 && h>0 && d>0 && (bx<0 || by<0 || bz<0 || bx>=w || by>=d || bz>=h)) return true;
        return world.getBlockId(bx,by,bz)!=0;
    }

    public synchronized void render(VintagePlayerAccess player) {
        if (player == null || items.isEmpty()) return;
        try {
            Class<?> gl=Class.forName("org.lwjgl.opengl.GL11");
            call(gl,"glPushAttrib",new Class<?>[]{int.class},Integer.valueOf(0x00002001));
            try {
                call(gl,"glDisable",new Class<?>[]{int.class},Integer.valueOf(0x0DE1));
                for (DroppedItem item:items) {
                    double dx=item.x-player.getX(), dy=item.y-player.getY(), dz=item.z-player.getZ();
                    if (dx*dx+dy*dy+dz*dz>48.0*48.0) continue;
                    float s=0.18f;
                    int color=RubyDungBlockRenderer.iconColor(item.itemId);
                    float r=((color>>>16)&255)/255f, g=((color>>>8)&255)/255f, b=(color&255)/255f;
                    call(gl,"glPushMatrix",new Class<?>[0]);
                    call(gl,"glTranslated",new Class<?>[]{double.class,double.class,double.class},
                            Double.valueOf(item.x),Double.valueOf(item.y+0.18),Double.valueOf(item.z));
                    call(gl,"glRotatef",new Class<?>[]{float.class,float.class,float.class,float.class},
                            Float.valueOf((float)((item.id*7L + item.ageTicks*3L)%360)),Float.valueOf(0),Float.valueOf(1),Float.valueOf(0));
                    call(gl,"glColor3f",new Class<?>[]{float.class,float.class,float.class},
                            Float.valueOf(r),Float.valueOf(g),Float.valueOf(b));
                    call(gl,"glBegin",new Class<?>[]{int.class},Integer.valueOf(0x0007));
                    vertex(gl,-s,-s,-s); vertex(gl,s,-s,-s); vertex(gl,s,s,-s); vertex(gl,-s,s,-s);
                    vertex(gl,-s,-s,s); vertex(gl,-s,s,s); vertex(gl,s,s,s); vertex(gl,s,-s,s);
                    vertex(gl,-s,-s,-s); vertex(gl,-s,s,-s); vertex(gl,-s,s,s); vertex(gl,-s,-s,s);
                    vertex(gl,s,-s,s); vertex(gl,s,s,s); vertex(gl,s,s,-s); vertex(gl,s,-s,-s);
                    vertex(gl,-s,s,-s); vertex(gl,s,s,-s); vertex(gl,s,s,s); vertex(gl,-s,s,s);
                    vertex(gl,-s,-s,s); vertex(gl,s,-s,s); vertex(gl,s,-s,-s); vertex(gl,-s,-s,-s);
                    call(gl,"glEnd",new Class<?>[0]);
                    call(gl,"glPopMatrix",new Class<?>[0]);
                }
            } finally { call(gl,"glPopAttrib",new Class<?>[0]); }
        } catch (ClassNotFoundException ignored) {
        } catch (Throwable ex) {
            System.err.println("[RubyDung-Mod] Dropped-item render failed: "+ex);
        }
    }

    public synchronized byte[] encode() throws IOException {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC); out.writeInt(VERSION); out.writeInt(items.size());
        for (DroppedItem i:items) {
            out.writeLong(i.id); out.writeInt(i.itemId); out.writeInt(i.count); out.writeInt(i.ageTicks);
            out.writeDouble(i.x); out.writeDouble(i.y); out.writeDouble(i.z);
            out.writeDouble(i.vx); out.writeDouble(i.vy); out.writeDouble(i.vz);
        }
        out.flush(); return bytes.toByteArray();
    }

    public synchronized boolean decode(byte[] raw, RubyDungInventory inventory) {
        if (raw==null) { clear(); return true; }
        if (raw.length<12) return false;
        try {
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(raw));
            if(in.readInt()!=MAGIC) return false;
            int version=in.readInt();
            if(version<1 || version>VERSION) return false;
            int count=in.readInt();
            if(count<0 || count>MAX_ITEMS) return false;
            List<DroppedItem> parsed=new ArrayList<DroppedItem>(count);
            long maxId=0;
            for(int n=0;n<count;n++) {
                long id=in.readLong(); int itemId=in.readInt(), qty=in.readInt();
                int ageTicks=version>=2 ? in.readInt() : 0;
                double x=in.readDouble(), y=in.readDouble(), z=in.readDouble();
                double vx=in.readDouble(), vy=in.readDouble(), vz=in.readDouble();
                if(id<=0 || !inventory.isValidItemId(itemId) || qty<1 || qty>64 || ageTicks<0 || ageTicks>=DESPAWN_TICKS
                        || !finite(x)||!finite(y)||!finite(z)||!finite(vx)||!finite(vy)||!finite(vz)) return false;
                DroppedItem parsedItem=new DroppedItem(id,itemId,qty,x,y,z,vx,vy,vz);
                parsedItem.ageTicks=ageTicks;
                parsed.add(parsedItem);
                maxId=Math.max(maxId,id);
            }
            if(in.available()!=0) return false;
            items.clear(); items.addAll(parsed); nextId=maxId+1;
            return true;
        } catch(IOException|RuntimeException ex) { return false; }
    }

    private static void vertex(Class<?> gl,float x,float y,float z) throws Exception {
        call(gl,"glVertex3f",new Class<?>[]{float.class,float.class,float.class},
                Float.valueOf(x),Float.valueOf(y),Float.valueOf(z));
    }
    private static Object call(Class<?> c,String n,Class<?>[] t,Object... a) throws Exception {
        Method m=c.getMethod(n,t); return m.invoke(null,a);
    }
    private static int floor(double v) { return (int)Math.floor(v); }
    private static boolean finite(double v) { return !Double.isNaN(v)&&!Double.isInfinite(v); }
}
