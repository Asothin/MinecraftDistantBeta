import java.io.*;
import java.util.zip.DeflaterOutputStream;

/** Test helper: writes region files the way HeightsBeta's HBRegionFile does (4096 byte sectors, 1024 offsets (sector << 8 | count), 1024 stamps, then [int length][byte 2][zlib] per chunk) and the chunk NBT of its upper half. */
final class HbRegion {
    private HbRegion() {}

    /** The chunk NBT HBStorage writes: Level { xPos, zPos, Blocks, Data, SkyLight, BlockLight (all of the upper half), LowerSkyLight, LowerBlocksCRC, TileEntities, Entities }. paints: {tileX, tileY, tileZ, dir}. */
    static byte[] nbt(int cx, int cz, byte[] blocks, byte[] data, byte[] sky, byte[] blk, byte[] lowerSky, int[][] paints) throws IOException {
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        final DataOutputStream o = new DataOutputStream(bo);
        o.writeByte(10); o.writeUTF(""); o.writeByte(10); o.writeUTF("Level");
        o.writeByte(3); o.writeUTF("xPos"); o.writeInt(cx);
        o.writeByte(3); o.writeUTF("zPos"); o.writeInt(cz);
        o.writeByte(7); o.writeUTF("Blocks"); o.writeInt(blocks.length); o.write(blocks);
        o.writeByte(7); o.writeUTF("Data"); o.writeInt(data.length); o.write(data);
        if (sky != null) { o.writeByte(7); o.writeUTF("SkyLight"); o.writeInt(sky.length); o.write(sky); }
        if (blk != null) { o.writeByte(7); o.writeUTF("BlockLight"); o.writeInt(blk.length); o.write(blk); }
        if (lowerSky != null) { o.writeByte(7); o.writeUTF("LowerSkyLight"); o.writeInt(lowerSky.length); o.write(lowerSky); o.writeByte(3); o.writeUTF("LowerBlocksCRC"); o.writeInt(12345); }
        o.writeByte(9); o.writeUTF("TileEntities"); o.writeByte(10); o.writeInt(0);
        o.writeByte(9); o.writeUTF("Entities"); o.writeByte(10); o.writeInt(paints == null ? 0 : paints.length);
        if (paints != null) for (int[] p : paints) {
            o.writeByte(8); o.writeUTF("id"); o.writeUTF("Painting");
            o.writeByte(8); o.writeUTF("Motive"); o.writeUTF("Kebab");
            o.writeByte(1); o.writeUTF("Dir"); o.writeByte(p[3]);
            o.writeByte(3); o.writeUTF("TileX"); o.writeInt(p[0]); o.writeByte(3); o.writeUTF("TileY"); o.writeInt(p[1]); o.writeByte(3); o.writeUTF("TileZ"); o.writeInt(p[2]);
            o.writeByte(0);
        }
        o.writeByte(0); o.writeByte(0); o.close();
        return bo.toByteArray();
    }

    /** Adds or replaces chunk (cx, cz) of the region file f (the others in it stay). */
    static void put(File f, int cx, int cz, byte[] nbt, int stamp) throws IOException {
        final byte[][] data = new byte[1024][];
        final int[] st = new int[1024];
        if (f.isFile()) {
            final RandomAccessFile r = new RandomAccessFile(f, "r");
            try {
                final int[] off = new int[1024];
                for (int i = 0; i < 1024; i++) off[i] = r.readInt();
                for (int i = 0; i < 1024; i++) st[i] = r.readInt();
                for (int i = 0; i < 1024; i++) {
                    if (off[i] == 0) continue;
                    r.seek((off[i] >> 8) * 4096L);
                    final int len = r.readInt(); r.readByte();
                    data[i] = new byte[len - 1]; r.readFully(data[i]);
                }
            } finally { r.close(); }
        }
        final int slot = (cx & 31) + (cz & 31) * 32;
        final ByteArrayOutputStream z = new ByteArrayOutputStream();
        final DeflaterOutputStream d = new DeflaterOutputStream(z); d.write(nbt); d.close();
        data[slot] = z.toByteArray(); st[slot] = stamp;
        final int[] off = new int[1024];
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        int sector = 2;
        for (int i = 0; i < 1024; i++) {
            if (data[i] == null) continue;
            final int len = data[i].length + 1, sectors = (len + 4 + 4095) / 4096;
            off[i] = (sector << 8) | sectors;
            final DataOutputStream bo = new DataOutputStream(body);
            bo.writeInt(len); bo.writeByte(2); bo.write(data[i]);
            for (int p = len + 4; p < sectors * 4096; p++) body.write(0);
            sector += sectors;
        }
        f.getParentFile().mkdirs();
        final DataOutputStream o = new DataOutputStream(new FileOutputStream(f));
        for (int i = 0; i < 1024; i++) o.writeInt(off[i]);
        for (int i = 0; i < 1024; i++) o.writeInt(st[i]);
        o.write(body.toByteArray());
        o.close();
    }
}
