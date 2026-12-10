import java.util.ArrayList;
import java.util.HashMap;

/** The tiles the render thread draws. Owned by the render thread; the worker only hands over finished tiles. */
final class DBTiles {
    final HashMap<Long, DBTile> map = new HashMap<Long, DBTile>();
    private ArrayList<DBTile> list = new ArrayList<DBTile>();
    private boolean listDirty;
    private int cursor;
    int totalVerts;
    boolean hasGlow, hasTrans;

    boolean isEmpty() { return map.isEmpty(); }
    ArrayList<DBTile> tiles() { if (listDirty) refreshList(); return list; }

    private void refreshList() {
        list = new ArrayList<DBTile>(map.values());
        totalVerts = 0; hasGlow = false; hasTrans = false;
        for (DBTile t : list) {
            totalVerts += t.count;
            for (int b = 0; b < t.nb; b++) if (t.bGlow[b]) { hasGlow = true; break; }
            if (t.hasTrans) hasTrans = true;
        }
        if (cursor >= list.size()) cursor = 0;
        listDirty = false;
    }

    /** Takes the tiles the worker has finished since the last frame. */
    void apply(DBManager mgr) {
        if (mgr.collect(this)) listDirty = true;
    }

    private final java.util.LinkedHashMap<Long, DBTile> pending = new java.util.LinkedHashMap<Long, DBTile>();   // GPU mode: waiting for upload

    void put(Long key, DBTile t) {
        if (DBTile.gpu && t != DBTile.REMOVED) {
            DBTile p = pending.put(key, t);               // the old tile stays on screen until the new one is on the GPU
            if (p != null) p.release();
            return;
        }
        DBTile p = pending.remove(key);
        if (p != null) p.release();
        DBTile old = (t == DBTile.REMOVED) ? map.remove(key) : map.put(key, t);
        if (old != null) old.release();
        listDirty = true;
    }

    /** GPU mode: uploads waiting tiles into vertex buffers, about maxBytes per frame (at least one tile). */
    void upload(long maxBytes) {
        if (pending.isEmpty()) return;
        long spent = 0;
        for (java.util.Iterator<java.util.Map.Entry<Long, DBTile>> it = pending.entrySet().iterator(); it.hasNext();) {
            java.util.Map.Entry<Long, DBTile> en = it.next();
            DBTile t = en.getValue();
            if (spent > 0 && spent + (long) t.count * 24 > maxBytes) break;
            it.remove();
            t.upload();
            spent += (long) t.count * 24;
            DBTile old = map.put(en.getKey(), t);
            if (old != null) old.release();
            listDirty = true;
        }
    }

    void clear() {
        for (DBTile t : map.values()) t.release();
        for (DBTile t : pending.values()) t.release();
        pending.clear();
        map.clear(); list.clear(); listDirty = false; totalVerts = 0; hasGlow = false; cursor = 0;
    }

    /** Refreshes the squeeze of about 1/frames of the vertices per call, tile by tile in turn. */
    void update(double camX, double camY, double camZ, DBTile.Sq p, int frames) {
        if (listDirty) refreshList();
        final int n = list.size();
        if (n == 0) return;
        final long want = frames <= 1 ? Long.MAX_VALUE : (totalVerts + frames - 1) / frames;
        long done = 0;
        int visited = 0;
        while (visited < n && done < want) {
            if (cursor >= n) cursor = 0;
            DBTile t = list.get(cursor++);
            t.squeeze(p, camX, camY, camZ);
            done += t.count;
            visited++;
        }
    }
}
