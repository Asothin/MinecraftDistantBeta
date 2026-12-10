import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

/**
 * Fixes OptiFine (Beta 1.7.3) chunk geometry jitter and cracks at large world coordinates (port of the "Optifine Long Distance Jitter Fix" idea).
 *
 * This OptiFine build compiles every chunk's display lists with ABSOLUTE world coordinates and draws them all with one huge camera translation, so the GPU adds
 * numbers around 1,000,000 in 32 bit floats and every vertex lands up to ~0.12 blocks off. The fix keeps the batched drawing but makes all coordinates relative to
 * a world offset (X, Z) that stays within 2000 blocks of the player:
 *   dk (WorldRenderer): two static ints chunkOffsetX / chunkOffsetZ; the tessellator translation is -(offset) while a chunk list is compiled (reset to 0 after)
 *   n  (RenderGlobal).a(ls,int,double): when the player is more than 2000 blocks from the offset, the offset moves to the player and all chunks are rebuilt (loadRenderers)
 *   n.a(int,int,int,double): the camera translation of the batched call is (camera - offset)
 * Usage: java -jar OptiFineFarFix.jar <OptiFine.jar> [output.jar]
 */
public class OptiFineFarFix {
    public static void main(String[] a) throws Exception {
        if (a.length < 1) { System.out.println("usage: java -jar OptiFineFarFix.jar <OptiFine.jar> [output.jar]"); return; }
        File in = new File(a[0]);
        File out = a.length > 1 ? new File(a[1]) : new File(in.getParentFile(), in.getName().replaceAll("(?i)\\.jar$", "") + "-farfix.jar");
        ZipFile zf = new ZipFile(in);
        ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(out));
        int patched = 0;
        try {
            for (Enumeration<? extends ZipEntry> en = zf.entries(); en.hasMoreElements();) {
                ZipEntry e = en.nextElement();
                byte[] data = read(zf.getInputStream(e));
                if (e.getName().equals("dk.class")) { data = patchRenderer(data); patched++; }
                else if (e.getName().equals("n.class")) { data = patchGlobal(data); patched++; }
                ZipEntry ne = new ZipEntry(e.getName());
                zo.putNextEntry(ne);
                zo.write(data);
                zo.closeEntry();
            }
        } finally { zo.close(); zf.close(); }
        if (patched != 2) { out.delete(); throw new RuntimeException("dk.class / n.class not found: this is not an OptiFine jar for Beta 1.7.3"); }
        System.out.println("Patched: " + out.getAbsolutePath());
    }

    static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0;) b.write(buf, 0, n);
        in.close();
        return b.toByteArray();
    }

    static MethodNode method(ClassNode cn, String name, String desc) {
        for (Object o : cn.methods) { MethodNode m = (MethodNode) o; if (m.name.equals(name) && m.desc.equals(desc)) return m; }
        throw new RuntimeException("method " + cn.name + "." + name + desc + " not found: a different OptiFine version?");
    }

    static AbstractInsnNode prevReal(AbstractInsnNode n) {
        n = n.getPrevious();
        while (n != null && n.getOpcode() < 0) n = n.getPrevious();
        return n;
    }

    /**
     * dk (WorldRenderer): chunk-relative vertices. Every chunk compile start / end (Tessellator.setRenderingChunk(true / false)) gets a tessellator translation
     * of -(offset) / 0. The compile lives in updateRenderer(long) in OptiFine HD_S_G (smooth chunk updates, resumable) and in a() in HD_G (one go): the code is found by its shape, in any method.
     */
    static byte[] patchRenderer(byte[] data) {
        ClassNode cn = new ClassNode();
        new ClassReader(data).accept(cn, ClassReader.SKIP_DEBUG);
        int sites = 0;
        StringBuilder where = new StringBuilder();
        for (Object mo : cn.methods) {
            MethodNode m = (MethodNode) mo;
            int here = 0;
            for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
                if (!(n instanceof MethodInsnNode)) continue;
                MethodInsnNode mi = (MethodInsnNode) n;
                if (!mi.name.equals("setRenderingChunk") || !mi.desc.equals("(Z)V")) continue;
                AbstractInsnNode p = prevReal(mi);
                boolean on = p.getOpcode() == Opcodes.ICONST_1;
                if (!on && p.getOpcode() != Opcodes.ICONST_0) throw new RuntimeException("unexpected setRenderingChunk argument");
                AbstractInsnNode q = prevReal(p);            // GETSTATIC dk.D : the tessellator
                if (q.getOpcode() != Opcodes.GETSTATIC) throw new RuntimeException("unexpected tessellator access");
                FieldInsnNode tess = (FieldInsnNode) q;
                InsnList l = new InsnList();
                l.add(new FieldInsnNode(Opcodes.GETSTATIC, tess.owner, tess.name, tess.desc));
                if (on) {
                    l.add(new FieldInsnNode(Opcodes.GETSTATIC, cn.name, "chunkOffsetX", "I")); l.add(new InsnNode(Opcodes.INEG)); l.add(new InsnNode(Opcodes.I2D));
                    l.add(new InsnNode(Opcodes.DCONST_0));
                    l.add(new FieldInsnNode(Opcodes.GETSTATIC, cn.name, "chunkOffsetZ", "I")); l.add(new InsnNode(Opcodes.INEG)); l.add(new InsnNode(Opcodes.I2D));
                } else { l.add(new InsnNode(Opcodes.DCONST_0)); l.add(new InsnNode(Opcodes.DCONST_0)); l.add(new InsnNode(Opcodes.DCONST_0)); }
                l.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, mi.owner, "b", "(DDD)V", false));
                AbstractInsnNode lastNew = l.getLast();
                m.instructions.insert(mi, l);
                here++;
                n = lastNew;
            }
            if (here > 0) { sites += here; if (where.length() > 0) where.append(", "); where.append(m.name).append(m.desc); }
        }
        if (sites < 2) throw new RuntimeException("chunk compile sites not found (" + sites + "): a different OptiFine version?");
        cn.fields.add(new FieldNode(Opcodes.ACC_STATIC, "chunkOffsetX", "I", null, null));
        cn.fields.add(new FieldNode(Opcodes.ACC_STATIC, "chunkOffsetZ", "I", null, null));
        System.out.println("dk." + where + ": " + sites + " chunk compile sites made offset-relative");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** n: re-centre the offset when the player is far from it; the batched draw uses camera - offset. */
    static byte[] patchGlobal(byte[] data) {
        ClassNode cn = new ClassNode();
        new ClassReader(data).accept(cn, ClassReader.SKIP_DEBUG);
        String dk = "dk";
        // 1. the batched draw: n.a(int,int,int,double)I; the camera x and z (first and third DSTORE after the flip) get the offset subtracted
        MethodNode m = method(cn, "a", "(IIID)I");
        InsnList il = m.instructions;
        MethodInsnNode flip = null;
        for (AbstractInsnNode n = il.getFirst(); n != null; n = n.getNext())
            if (n instanceof MethodInsnNode && ((MethodInsnNode) n).owner.equals("java/nio/IntBuffer") && ((MethodInsnNode) n).name.equals("flip")) { flip = (MethodInsnNode) n; break; }
        if (flip == null) throw new RuntimeException("batched chunk draw not found");
        String plOwner = null; String[] cur = new String[3]; int axis = 0, done = 0;
        for (AbstractInsnNode n = flip.getNext(); n != null && done < 3; n = n.getNext()) {
            if (n.getOpcode() == Opcodes.GETFIELD && ((FieldInsnNode) n).desc.equals("D")) {
                FieldInsnNode f = (FieldInsnNode) n;
                if (plOwner == null) plOwner = f.owner;
                if (f.owner.equals(plOwner)) { /* prev, cur, prev per axis */ }
            }
            if (n.getOpcode() == Opcodes.DSTORE) {
                if (done == 0 || done == 2) {
                    InsnList sub = new InsnList();
                    sub.add(new FieldInsnNode(Opcodes.GETSTATIC, dk, done == 0 ? "chunkOffsetX" : "chunkOffsetZ", "I"));
                    sub.add(new InsnNode(Opcodes.I2D));
                    sub.add(new InsnNode(Opcodes.DSUB));
                    il.insertBefore(n, sub);
                }
                done++;
            }
        }
        if (done < 3) throw new RuntimeException("camera code not found");
        // 2. the per frame method: n.a(ls,int,double)I: after the Config.sleep(1) call, move the offset when the player is more than 2000 blocks away
        MethodNode f = method(cn, "a", "(Lls;ID)I");
        MethodInsnNode sleep = null;
        for (AbstractInsnNode n = f.instructions.getFirst(); n != null; n = n.getNext())
            if (n instanceof MethodInsnNode && ((MethodInsnNode) n).name.equals("sleep") && ((MethodInsnNode) n).owner.equals("Config")) { sleep = (MethodInsnNode) n; break; }
        if (sleep == null) throw new RuntimeException("Config.sleep not found: a different OptiFine version?");
        AbstractInsnNode lbl = sleep.getNext();
        while (lbl != null && !(lbl instanceof LabelNode)) lbl = lbl.getNext();
        if (lbl == null) throw new RuntimeException("insertion point not found");
        // the player's x and z fields (current position) as used by this method: find ALOAD 1, GETFIELD x:D ... use the camera field names of the batched draw
        String[] pos = playerFields(m, flip);
        int px = f.maxLocals, pz = f.maxLocals + 1;
        f.maxLocals += 2;
        LabelNode set = new LabelNode(), skip = new LabelNode();
        InsnList c = new InsnList();
        c.add(new VarInsnNode(Opcodes.ALOAD, 1)); c.add(new FieldInsnNode(Opcodes.GETFIELD, pos[0], pos[1], "D")); c.add(new InsnNode(Opcodes.D2I)); c.add(new VarInsnNode(Opcodes.ISTORE, px));
        c.add(new VarInsnNode(Opcodes.ALOAD, 1)); c.add(new FieldInsnNode(Opcodes.GETFIELD, pos[0], pos[2], "D")); c.add(new InsnNode(Opcodes.D2I)); c.add(new VarInsnNode(Opcodes.ISTORE, pz));
        c.add(new VarInsnNode(Opcodes.ILOAD, px)); c.add(new FieldInsnNode(Opcodes.GETSTATIC, dk, "chunkOffsetX", "I")); c.add(new InsnNode(Opcodes.ISUB));
        c.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false)); c.add(new IntInsnNode(Opcodes.SIPUSH, 2000)); c.add(new JumpInsnNode(Opcodes.IF_ICMPGT, set));
        c.add(new VarInsnNode(Opcodes.ILOAD, pz)); c.add(new FieldInsnNode(Opcodes.GETSTATIC, dk, "chunkOffsetZ", "I")); c.add(new InsnNode(Opcodes.ISUB));
        c.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/Math", "abs", "(I)I", false)); c.add(new IntInsnNode(Opcodes.SIPUSH, 2000)); c.add(new JumpInsnNode(Opcodes.IF_ICMPLE, skip));
        c.add(set);
        c.add(new VarInsnNode(Opcodes.ILOAD, px)); c.add(new FieldInsnNode(Opcodes.PUTSTATIC, dk, "chunkOffsetX", "I"));
        c.add(new VarInsnNode(Opcodes.ILOAD, pz)); c.add(new FieldInsnNode(Opcodes.PUTSTATIC, dk, "chunkOffsetZ", "I"));
        c.add(new VarInsnNode(Opcodes.ALOAD, 0)); c.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, cn.name, "a", "()V", false));
        for (Object o : cn.fields) {               // a chunk that was half way through its update when everything was rebuilt belongs to the old, released renderers: forget it
            FieldNode fn = (FieldNode) o;
            if (fn.name.equals("currentUpdateRenderer") && fn.desc.equals("Ldk;")) {
                c.add(new VarInsnNode(Opcodes.ALOAD, 0)); c.add(new InsnNode(Opcodes.ACONST_NULL)); c.add(new FieldInsnNode(Opcodes.PUTFIELD, cn.name, fn.name, fn.desc));
            }
        }
        c.add(skip);
        f.instructions.insert(lbl, c);
        System.out.println("n: batched draw uses camera - offset; offset re-centred (and chunks rebuilt) when the player is 2000+ blocks away");
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    /** {owner, x field, z field} of the player's current position, read from the batched draw's camera code (x: prev, cur, prev; y ...; z: prev, cur, prev). */
    static String[] playerFields(MethodNode m, MethodInsnNode flip) {
        List<FieldInsnNode> pf = new ArrayList<FieldInsnNode>();
        int dst = 0;
        for (AbstractInsnNode n = flip.getNext(); n != null && dst < 3; n = n.getNext()) {
            if (n.getOpcode() == Opcodes.GETFIELD && ((FieldInsnNode) n).desc.equals("D")) pf.add((FieldInsnNode) n);
            if (n.getOpcode() == Opcodes.DSTORE) dst++;
        }
        if (pf.size() < 9) throw new RuntimeException("player fields not found");
        return new String[] { pf.get(1).owner, pf.get(1).name, pf.get(7).name };
    }
}
