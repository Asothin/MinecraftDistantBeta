import java.io.*;
import java.util.zip.*;

/** Reads the seed from level.dat. (Chunks are sent as the world files store them: see DBRegion.) */
final class DBSrvChunks {
    private DBSrvChunks() {}

    private static void skip(DataInputStream in, long n) throws IOException {
        byte[] b = new byte[4096];
        while (n > 0) {
            int r = in.read(b, 0, (int) Math.min(b.length, n));
            if (r < 0) throw new EOFException();
            n -= r;
        }
    }

    private static void payload(DataInputStream in, int t) throws IOException {
        switch (t) {
            case 1: skip(in, 1); break;
            case 2: skip(in, 2); break;
            case 3: case 5: skip(in, 4); break;
            case 4: case 6: skip(in, 8); break;
            case 7: skip(in, in.readInt()); break;
            case 8: in.readUTF(); break;
            case 9: { int et = in.readByte(), n = in.readInt(); for (int i = 0; i < n; i++) payload(in, et); break; }
            case 10: { while (true) { int ct = in.readByte(); if (ct == 0) break; in.readUTF(); payload(in, ct); } break; }
            case 11: skip(in, 4L * in.readInt()); break;
            default: throw new IOException("bad tag " + t);
        }
    }

    /** RandomSeed from level.dat (Data compound), or null. */
    static Long readSeed(File levelDat) {
        try {
            DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(new FileInputStream(levelDat))));
            try {
                if (in.readByte() != 10) return null;
                in.readUTF();
                return seedIn(in, 0);
            } finally { in.close(); }
        } catch (Throwable t) { return null; }
    }

    private static Long seedIn(DataInputStream in, int depth) throws IOException {
        while (true) {
            int t = in.readByte();
            if (t == 0) return null;
            String name = in.readUTF();
            if (t == 4 && name.equals("RandomSeed")) return Long.valueOf(in.readLong());
            if (t == 10) { Long r = seedIn(in, depth + 1); if (r != null) return r; }
            else payload(in, t);
        }
    }
}
