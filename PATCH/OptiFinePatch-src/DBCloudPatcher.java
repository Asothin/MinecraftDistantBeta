import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Patches the game's renderer classes (n = RenderGlobal, px = EntityRenderer) so the cloud range follows DistantBeta's cloudRadius.
 * Also patches n so the WorldProvider.getCloudHeight() call of both cloud methods goes through DBClouds.height (the cloudHeight setting; OptiFine adds its own cloud height after that call),
 * and patches px so its GLU.gluPerspective calls go through DBFarPlane.perspective (farPlaneDistanceModifier, farPlaneFloor, disableFarPlane),
 * the sky check (renderDistance < 2) goes through DBFarPlane.renderDistance (renderSkyAtAllDistances),
 * and the two reads of the render distance that make the fog colour and the fog brightness depend on it (px.a() and px.h(float)) go through DBFarPlane.fogDistance (skyFogEnd=far).
 * Works on the vanilla Beta 1.7.3 client and on OptiFine's replacement classes alike: it looks for the code shapes, not for fixed offsets.
 *
 *   java -jar DistantBeta-CloudPatcher.jar minecraft.jar               patch the jar in place (a .bak copy is kept)
 *   java -jar DistantBeta-CloudPatcher.jar --extract in.jar out.jar    write only the patched n.class / px.class (use out.jar as a jar mod)
 *   --no-fog                                                           do not also apply the removeVanillaFog patch (glEnable -> DBFog.enable)
 */
public class DBCloudPatcher {
    static boolean fog = true;
    static boolean proxyClouds = true;      // --no-proxy-clouds: leave the cloud call of the copy of px in another mod alone
    /** px (EntityRenderer) and the copies of it that other mods ship (BetaTweaks overrides the camera and world render methods with its own copy). */
    static boolean pxLike(String self) { return self.equals("px") || self.equals("betatweaks/EntityRendererProxyFOV"); }
    static Set<Integer> gluRefs = new HashSet<Integer>();     // GLU.gluPerspective method refs of the class being patched
    static int farIdx;                                         // DBFarPlane.perspective, when px is to be patched for it
    static int skyIdx;                                         // DBFarPlane.renderDistance(Lkv;)I
    static int fogRdIdx;                                       // DBFarPlane.fogDistance(Lkv;)I
    static int heightIdx;                                      // DBClouds.height(Lxa;)F, when n is to be patched for it
    static Set<Integer> heightRefs = new HashSet<Integer>();   // WorldProvider.getCloudHeight (xa.d()F) method refs of the class being patched
    static boolean fogMethod;                                  // the method being rewritten is one of the two that read the render distance for the fog (colour, brightness)
    static Set<Integer> rdFields = new HashSet<Integer>();     // GameSettings.e (renderDistance) field refs of the class being patched

    public static void main(String[] a) throws Exception {
        List<String> args = new ArrayList<String>();
        for (String s : a) { if (s.equals("--no-fog")) fog = false; else if (s.equals("--no-proxy-clouds")) proxyClouds = false; else args.add(s); }
        if (args.size() == 4 && args.get(0).equals("--also")) { also(new File(args.get(1)), new File(args.get(2)), args.get(3)); return; }
        if (args.size() == 3 && args.get(0).equals("--extract")) { run(new File(args.get(1)), new File(args.get(2)), true); return; }
        if (args.size() == 1) {
            File in = new File(args.get(0)), bak = new File(in.getPath() + ".bak"), tmp = new File(in.getPath() + ".tmp");
            if (!bak.exists()) copy(in, bak);
            if (run(in, tmp, false)) { if (!in.delete() || !tmp.renameTo(in)) throw new IOException("cannot replace " + in); }
            else tmp.delete();
            return;
        }
        System.out.println("usage: java -jar DistantBeta-CloudPatcher.jar <minecraft.jar>\n       java -jar DistantBeta-CloudPatcher.jar --extract <in.jar> <out.jar>   [--no-fog]\n       java -jar DistantBeta-CloudPatcher.jar --also <out.jar> <other.zip> <entry>   (adds the patched copy of a camera class of another mod, e.g. betatweaks/EntityRendererProxyFOV.class)");
        System.exit(1);
    }

    /** Adds <entry> of the zip (a class that is a copy of px from another mod) to the jar, patched like px. */
    static void also(File jar, File zip, String entry) throws Exception {
        ZipFile zf = new ZipFile(zip);
        ZipEntry e = zf.getEntry(entry);
        if (e == null) throw new IOException(entry + " is not in " + zip);
        byte[] data = read(zf.getInputStream(e));
        zf.close();
        String name = entry.endsWith(".class") ? entry.substring(0, entry.length() - 6) : entry;
        byte[] p = patch(data, name);
        if (p == null) throw new IOException(entry + " is already patched");
        File tmp = new File(jar.getPath() + ".tmp");
        ZipFile in = new ZipFile(jar);
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(tmp));
        try {
            for (Enumeration<? extends ZipEntry> en = in.entries(); en.hasMoreElements();) {
                ZipEntry x = en.nextElement();
                if (x.getName().equals(entry)) continue;
                ZipEntry ne = new ZipEntry(x.getName()); ne.setTime(x.getTime());
                zo.putNextEntry(ne); zo.write(read(in.getInputStream(x))); zo.closeEntry();
            }
            zo.putNextEntry(new ZipEntry(entry)); zo.write(p); zo.closeEntry();
        } finally { zo.close(); in.close(); }
        if (!jar.delete() || !tmp.renameTo(jar)) throw new IOException("cannot replace " + jar);
        System.out.println("added patched " + entry);
    }

    static boolean run(File in, File out, boolean onlyTargets) throws Exception {
        ZipFile zf = new ZipFile(in);
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(out));
        boolean any = false; int done = 0;
        try {
            for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements();) {
                ZipEntry e = en.nextElement();
                String nm = e.getName();
                boolean target = nm.equals("n.class") || nm.equals("px.class");
                if (onlyTargets && !target) continue;
                if (!onlyTargets && nm.startsWith("META-INF/")) continue;     // the patched jar is no longer the signed original
                byte[] data = read(zf.getInputStream(e));
                if (target) {
                    byte[] p = patch(data, nm.substring(0, nm.length() - 6));
                    if (p == null) { System.out.println("already patched " + nm); if (onlyTargets) continue; }
                    else { data = p; any = true; done++; System.out.println("patched " + nm); }
                }
                ZipEntry ne = new ZipEntry(nm); ne.setTime(e.getTime());
                zo.putNextEntry(ne); zo.write(data); zo.closeEntry();
            }
        } finally { zo.close(); zf.close(); }
        if (!any) System.out.println("nothing to patch");
        return any || onlyTargets;
    }

    // ------------------------------------------------------------------------------------------------ class file editing
    static final class Cp {
        byte[] b; int count; int[] off; int[] tag; ByteArrayOutputStream add = new ByteArrayOutputStream(); int next;
        String utf(int i) { int o = off[i]; int l = ((b[o + 1] & 255) << 8) | (b[o + 2] & 255); return new String(b, o + 3, l, java.nio.charset.Charset.forName("UTF-8")); }
        int u2(int o) { return ((b[o] & 255) << 8) | (b[o + 1] & 255); }
        String cls(int i) { return utf(u2(off[i] + 1)); }
        // Methodref -> "owner.name:desc"
        String ref(int i) { int o = off[i]; int nat = u2(o + 3); return cls(u2(o + 1)) + "." + utf(u2(off[nat] + 1)) + ":" + utf(u2(off[nat] + 3)); }
        int addUtf(String s) throws IOException { byte[] x = s.getBytes("UTF-8"); w(1); w2(x.length); add.write(x); return next++; }
        int addClass(String n) throws IOException { int u = addUtf(n); w(7); w2(u); return next++; }
        int addMethod(String owner, String name, String desc) throws IOException {
            int c = addClass(owner), n = addUtf(name), d = addUtf(desc); w(12); w2(n); w2(d); int nat = next++; w(10); w2(c); w2(nat); return next++;
        }
        void w(int v) { add.write(v); } void w2(int v) { add.write(v >> 8); add.write(v); }
    }

    static byte[] patch(byte[] b, String self) throws IOException {
        Cp cp = new Cp(); cp.b = b;
        if (((b[6] & 255) << 8 | (b[7] & 255)) > 50 || (!pxLike(self) && ((b[6] & 255) << 8 | (b[7] & 255)) > 49)) throw new IOException("class version above 49 (needs stack maps), not supported");
        cp.count = cp.u2(8); cp.off = new int[cp.count]; cp.tag = new int[cp.count];
        int p = 10;
        for (int i = 1; i < cp.count; i++) {
            cp.off[i] = p; int t = b[p] & 255; cp.tag[i] = t;
            switch (t) {
                case 1: p += 3 + cp.u2(p + 1); break;
                case 3: case 4: case 9: case 10: case 11: case 12: case 18: p += 5; break;
                case 5: case 6: p += 9; i++; break;
                case 7: case 8: case 16: p += 3; break;
                case 15: p += 4; break;
                default: throw new IOException("bad constant tag " + t);
            }
        }
        int cpEnd = p;
        cp.next = cp.count;
        boolean cloudsDone = false, farDone = false, skyDone = false, fogRdDone = false, heightDone = false;
        for (int i = 1; i < cp.count; i++) if (cp.tag[i] == 1) { String u = cp.utf(i); if (u.equals("DBClouds")) cloudsDone = true; if (u.equals("DBFarPlane")) farDone = true; }
        for (int i = 1; i < cp.count; i++) if (cp.tag[i] == 10 && cp.ref(i).equals("DBFarPlane.renderDistance:(Lkv;)I")) skyDone = true;
        for (int i = 1; i < cp.count; i++) if (cp.tag[i] == 10 && cp.ref(i).equals("DBFarPlane.fogDistance:(Lkv;)I")) fogRdDone = true;
        for (int i = 1; i < cp.count; i++) if (cp.tag[i] == 10 && cp.ref(i).equals("DBClouds.height:(Lxa;)F")) heightDone = true;
        // a class patched by an older build has DBFarPlane (perspective) but no renderDistance: it gets the sky patch added on top
        final boolean wantFar = pxLike(self) && !farDone, wantSky = pxLike(self) && !skyDone, wantFogRd = self.equals("px") && !fogRdDone, wantHeight = self.equals("n") && !heightDone;
        if (cloudsDone && !wantFar && !wantSky && !wantFogRd && !wantHeight) return null;                                                    // already patched

        // what to replace
        gluRefs.clear(); farIdx = 0; skyIdx = 0; fogRdIdx = 0; heightIdx = 0; rdFields.clear(); heightRefs.clear();
        Set<Integer> vertexRefs = new HashSet<Integer>(), glEnableRefs = new HashSet<Integer>(), cloudCall = new HashSet<Integer>();
        String vertexOwner = null;
        boolean hasFog = false;
        for (int i = 1; i < cp.count; i++) {
            if (cp.tag[i] == 9 && cp.cls(cp.u2(cp.off[i] + 1)).equals("kv")) { int nat = cp.u2(cp.off[i] + 3); if (cp.utf(cp.u2(cp.off[nat] + 1)).equals("e") && cp.utf(cp.u2(cp.off[nat] + 3)).equals("I")) rdFields.add(i); }
            if (cp.tag[i] != 10) continue;
            String r = cp.ref(i);
            if (r.endsWith(".a:(DDDDD)V")) { vertexRefs.add(i); vertexOwner = r.substring(0, r.indexOf('.')); }
            if (r.equals("org/lwjgl/opengl/GL11.glEnable:(I)V")) glEnableRefs.add(i);
            if (r.equals("n.b:(F)V") && (self.equals("px") || proxyClouds)) cloudCall.add(i);
            if (r.equals("org/lwjgl/util/glu/GLU.gluPerspective:(FFFF)V")) gluRefs.add(i);
            if (r.equals("xa.d:()F")) heightRefs.add(i);
            if (r.startsWith("DBFog.enable")) hasFog = true;
        }
        int rangeIdx = 0, cellsIdx = 0, vIdx = 0, vfIdx = 0, endIdx = 0, drawIdx = 0, fogIdx = 0;
        boolean isN = self.equals("n") && !cloudsDone, isPx = pxLike(self) && !cloudsDone;
        if (isN) {
            if (!"nw".equals(vertexOwner)) throw new IOException("tessellator class is " + vertexOwner + ", expected nw");
            rangeIdx = cp.addMethod("DBClouds", "range", "()I");
            cellsIdx = cp.addMethod("DBClouds", "cells", "()I");
            vIdx = cp.addMethod("DBClouds", "v", "(Lnw;DDDDD)V");
            vfIdx = cp.addMethod("DBClouds", "vf", "(Lnw;DDDDD)V");
            endIdx = cp.addMethod("DBClouds", "end", "(I)V");
        }
        if (isPx) drawIdx = cp.addMethod("DBClouds", "draw", "(Ln;F)V");
        if (fog && !hasFog && !cloudsDone) fogIdx = cp.addMethod("DBFog", "enable", "(I)V");
        if (wantHeight) { if (heightRefs.isEmpty()) throw new IOException("n.class has no WorldProvider.getCloudHeight call"); heightIdx = cp.addMethod("DBClouds", "height", "(Lxa;)F"); }
        if (wantFogRd) { if (rdFields.isEmpty()) throw new IOException(self + ": no GameSettings.e (render distance) field reference"); fogRdIdx = cp.addMethod("DBFarPlane", "fogDistance", "(Lkv;)I"); }
        if (wantSky) { if (rdFields.isEmpty()) throw new IOException(self + ": no GameSettings.e (render distance) field reference"); skyIdx = cp.addMethod("DBFarPlane", "renderDistance", "(Lkv;)I"); }
        if (wantFar) { if (gluRefs.isEmpty()) throw new IOException("px.class has no GLU.gluPerspective call"); farIdx = cp.addMethod("DBFarPlane", "perspective", "(FFFF)V"); }

        // rebuild: header + cp + new cp entries + rest (with methods rewritten)
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(b, 0, 8);
        out.write(cp.next >> 8); out.write(cp.next);
        out.write(b, 10, cpEnd - 10);
        out.write(cp.add.toByteArray());
        p = cpEnd;
        out.write(b, p, 6); p += 6;                                   // access, this, super
        int ni = cp.u2(p); out.write(b, p, 2 + ni * 2); p += 2 + ni * 2;
        int nf = cp.u2(p); out.write(b, p, 2); p += 2;
        for (int f = 0; f < nf; f++) { int s = p; p += 6; int na = cp.u2(p); p += 2; for (int k = 0; k < na; k++) p += 6 + u4(b, p + 2); out.write(b, s, p - s); }
        int nm = cp.u2(p); out.write(b, p, 2); p += 2;
        int[] cnt = new int[10];     // 9: cloud height reads
        for (int m = 0; m < nm; m++) {
            final int mstart = p;
            out.write(b, p, 6); p += 6;
            int na = cp.u2(p); out.write(b, p, 2); p += 2;
            for (int k = 0; k < na; k++) {
                int nameIdx = cp.u2(p), len = u4(b, p + 2);
                if (cp.utf(nameIdx).equals("Code")) {
                    int cs = p + 6, codeLen = u4(b, cs + 4);
                    byte[] code = Arrays.copyOfRange(b, cs + 8, cs + 8 + codeLen);
                    String mn = cp.utf(cp.u2(mstart + 2)), md = cp.utf(cp.u2(mstart + 4));
                    fogMethod = (mn.equals("a") && md.equals("()V")) || (mn.equals("h") && md.equals("(F)V"));
                    byte[] nc = transform(code, isN, isPx, vertexRefs, glEnableRefs, cloudCall, rangeIdx, cellsIdx, vIdx, vfIdx, endIdx, drawIdx, fogIdx, cnt);
                    int restStart = cs + 8 + codeLen, restLen = p + 6 + len - restStart;
                    out.write(b, p, 2);
                    writeU4(out, len - codeLen + nc.length);
                    out.write(b, cs, 4);
                    writeU4(out, nc.length);
                    out.write(nc);
                    out.write(b, restStart, restLen);
                } else {
                    out.write(b, p, 6 + len);
                }
                p += 6 + len;
            }
        }
        out.write(b, p, b.length - p);
        if (wantHeight && cnt[9] != 2) throw new IOException("n.class: expected exactly two cloud height reads (fast and fancy clouds), found " + cnt[9]);
        if (wantFar && cnt[6] < 1) throw new IOException("px.class: no gluPerspective call was patched");
        if (wantFogRd && cnt[8] != 2) throw new IOException(self + ": expected exactly two fog render distance reads (fog colour and brightness), found " + cnt[8]);
        if (wantSky && cnt[7] != 1) throw new IOException(self + ": expected exactly one sky check (renderDistance < 2), found " + cnt[7]);
        System.out.println("  " + self + ": far plane calls " + cnt[6] + ", sky check " + cnt[7] + ", fog render distance " + cnt[8] + ", fast range " + cnt[0] + ", fast vertices " + cnt[1] + ", fancy cells " + cnt[2] + ", cloud call " + cnt[3] + ", cloud end " + cnt[5] + ", cloud height " + cnt[9] + ", glEnable->DBFog " + cnt[4]);
        if (isN && (cnt[0] != 1 || cnt[1] < 8 || cnt[2] != 1 || cnt[5] != 2)) throw new IOException("n.class does not have the expected cloud code (range " + cnt[0] + ", vertices " + cnt[1] + ", fancy " + cnt[2] + ")");
        if (isPx && cnt[3] < 1 && (self.equals("px") || proxyClouds)) throw new IOException(self + " does not call the cloud renderer");
        return out.toByteArray();
    }

    static byte[] transform(byte[] c, boolean isN, boolean isPx, Set<Integer> vref, Set<Integer> glEnable, Set<Integer> cloud,
                            int rangeIdx, int cellsIdx, int vIdx, int vfIdx, int endIdx, int drawIdx, int fogIdx, int[] cnt) {
        // instruction starts
        List<Integer> starts = new ArrayList<Integer>();
        for (int i = 0; i < c.length; i += len(c, i)) starts.add(i);
        boolean fastMethod = false;
        if (isN) {
            for (int s : starts) {
                // bipush 32, istore_3, sipush 256, iload_3, idiv
                if (s + 8 <= c.length && (c[s] & 255) == 0x10 && c[s + 1] == 32 && (c[s + 2] & 255) == 0x3e && (c[s + 3] & 255) == 0x11
                    && c[s + 4] == 1 && c[s + 5] == 0 && (c[s + 6] & 255) == 0x1d && (c[s + 7] & 255) == 0x6c) {
                    c[s + 3] = (byte) 0xb8; c[s + 4] = (byte) (rangeIdx >> 8); c[s + 5] = (byte) rangeIdx; cnt[0]++; fastMethod = true;
                }
            }
        }
        boolean fancyMethod = false;
        if (isN) for (int s : starts) if (s + 7 <= c.length && (c[s] & 255) == 0x10 && c[s + 1] == 8 && (c[s + 2] & 255) == 0x36 && (c[s + 4] & 255) == 0x06 && (c[s + 5] & 255) == 0x36) fancyMethod = true;
        byte[] tail = new byte[0];
        int origLen = c.length;
        ByteArrayOutputStream app = new ByteArrayOutputStream();
        byte[] cc = c;
        for (int s : starts) {
            int op = c[s] & 255;
            if (op == 0xb6 && (fastMethod || fancyMethod) && vref.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))) {
                c[s] = (byte) 0xb8; int vi = fancyMethod ? vfIdx : vIdx; c[s + 1] = (byte) (vi >> 8); c[s + 2] = (byte) vi; cnt[1]++;
            } else if (op == 0xb6 && isPx && cloud.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))) {
                c[s] = (byte) 0xb8; c[s + 1] = (byte) (drawIdx >> 8); c[s + 2] = (byte) drawIdx; cnt[3]++;
            } else if (op == 0xb8 && isN && (fastMethod || fancyMethod) && glEnable.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))
                       && s + 3 < c.length && (c[s + 3] & 255) == 0xb1 && s >= 3 && (c[s - 3] & 255) == 0x11 && c[s - 2] == 0x0b && c[s - 1] == 0x44) {
                c[s + 1] = (byte) (endIdx >> 8); c[s + 2] = (byte) endIdx; cnt[5]++;
            } else if (op == 0xb8 && farIdx != 0 && gluRefs.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))) {
                c[s + 1] = (byte) (farIdx >> 8); c[s + 2] = (byte) farIdx; cnt[6]++;
            } else if (op == 0xb8 && fogIdx != 0 && glEnable.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))) {
                c[s + 1] = (byte) (fogIdx >> 8); c[s + 2] = (byte) fogIdx; cnt[4]++;
            }
            // the cloud height: invokevirtual WorldProvider.getCloudHeight()F -> invokestatic DBClouds.height(WorldProvider)F (same stack effect)
            if (op == 0xb6 && heightIdx != 0 && heightRefs.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255))) {
                c[s] = (byte) 0xb8; c[s + 1] = (byte) (heightIdx >> 8); c[s + 2] = (byte) heightIdx; cnt[9]++;
            }
            // the sky check: getfield GameSettings.e; iconst_2; if_icmpXX  (renderDistance < 2) -> DBFarPlane.renderDistance(settings) in place of the getfield
            if (op == 0xb4 && skyIdx != 0 && rdFields.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255)) && s + 5 < c.length && (c[s + 3] & 255) == 0x05
                && (c[s + 4] & 255) >= 0x9f && (c[s + 4] & 255) <= 0xa4) {
                c[s] = (byte) 0xb8; c[s + 1] = (byte) (skyIdx >> 8); c[s + 2] = (byte) skyIdx; cnt[7]++;
            }
            // the fog colour / brightness read: getfield GameSettings.e; isub  (3 - renderDistance, 4 - renderDistance) in px.a() and px.h(float) -> DBFarPlane.fogDistance(settings)
            if (op == 0xb4 && fogRdIdx != 0 && fogMethod && rdFields.contains(((c[s + 1] & 255) << 8) | (c[s + 2] & 255)) && s + 3 < c.length && (c[s + 3] & 255) == 0x64) {
                c[s] = (byte) 0xb8; c[s + 1] = (byte) (fogRdIdx >> 8); c[s + 2] = (byte) fogRdIdx; cnt[8]++;
            }
            // fancy: bipush 8, istore a, iconst_3, istore b
            if (isN && op == 0x10 && c[s + 1] == 8 && (c[s + 2] & 255) == 0x36 && (c[s + 4] & 255) == 0x06 && (c[s + 5] & 255) == 0x36) {
                int pos = s + 4, at = origLen + app.size();
                app.write(0xb8); app.write(cellsIdx >> 8); app.write(cellsIdx);
                app.write(0x36); app.write(c[s + 6]);
                int back = (pos + 3) - (at + 5);
                app.write(0xa7); app.write(back >> 8); app.write(back);
                int fwd = at - pos;
                c[pos] = (byte) 0xa7; c[pos + 1] = (byte) (fwd >> 8); c[pos + 2] = (byte) fwd;
                cnt[2]++;
            }
        }
        if (app.size() == 0) return c;
        byte[] r = new byte[origLen + app.size()];
        System.arraycopy(c, 0, r, 0, origLen);
        System.arraycopy(app.toByteArray(), 0, r, origLen, app.size());
        return r;
    }

    static int len(byte[] c, int i) {
        int op = c[i] & 255;
        if (op == 0x10 || op == 0x12 || (op >= 0x15 && op <= 0x19) || (op >= 0x36 && op <= 0x3a) || op == 0xa9 || op == 0xbc) return 2;
        if (op == 0x11 || op == 0x13 || op == 0x14 || op == 0x84 || (op >= 0x99 && op <= 0xa8) || (op >= 0xb2 && op <= 0xb8)
            || op == 0xbb || op == 0xbd || op == 0xc0 || op == 0xc1 || op == 0xc6 || op == 0xc7) return 3;
        if (op == 0xb9 || op == 0xba || op == 0xc8 || op == 0xc9) return 5;
        if (op == 0xc5) return 4;
        if (op == 0xc4) return (c[i + 1] & 255) == 0x84 ? 6 : 4;
        if (op == 0xaa) {
            int p = (i + 4) & ~3; int lo = s4(c, p + 4), hi = s4(c, p + 8);
            return p + 12 + (hi - lo + 1) * 4 - i;
        }
        if (op == 0xab) {
            int p = (i + 4) & ~3; int n = s4(c, p + 4);
            return p + 8 + n * 8 - i;
        }
        return 1;
    }
    static int s4(byte[] c, int p) { return ((c[p] & 255) << 24) | ((c[p + 1] & 255) << 16) | ((c[p + 2] & 255) << 8) | (c[p + 3] & 255); }
    static int u4(byte[] b, int p) { return s4(b, p); }
    static void writeU4(ByteArrayOutputStream o, int v) { o.write(v >>> 24); o.write(v >>> 16); o.write(v >>> 8); o.write(v); }

    static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] t = new byte[65536]; int n;
        while ((n = in.read(t)) > 0) o.write(t, 0, n);
        in.close(); return o.toByteArray();
    }
    static void copy(File a, File b) throws IOException {
        FileInputStream i = new FileInputStream(a); FileOutputStream o = new FileOutputStream(b);
        try { byte[] t = new byte[65536]; int n; while ((n = i.read(t)) > 0) o.write(t, 0, n); } finally { i.close(); o.close(); }
    }
}
