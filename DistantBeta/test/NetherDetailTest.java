import java.lang.reflect.*;
public class NetherDetailTest { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd());
  DBWorld w = DBWorld.create(world, 99L, true);
  byte[] b = new byte[32768], m = new byte[16384];
  int[] cnt = new int[256]; long t0 = System.nanoTime(); int ok = 0, n = 0;
  int[] base = new int[256];
  qn g = new qn(world, 99L);
  for (int cx = -10; cx < 10; cx++) for (int cz = -10; cz < 10; cz++) {
    n++; if (w.details(cx, cz, b, m)) ok++;
    for (int i = 0; i < 32768; i++) cnt[b[i] & 255]++;
    byte[] t = new byte[32768]; g.a(cx, cz, t); g.b(cx, cz, t);
    for (int i = 0; i < 32768; i++) base[t[i] & 255]++;
  }
  System.out.println("ok " + ok + "/" + n + " ms/chunk " + (System.nanoTime() - t0) / 1e6 / n + " failures " + w.failures);
  String[] nm = {"fire", "glowstone", "brown mushroom", "red mushroom", "flowing lava", "still lava", "netherrack"};
  int[] id = {51, 89, 39, 40, 10, 11, 87};
  for (int i = 0; i < id.length; i++) System.out.println(nm[i] + ": bare " + base[id[i]] + "  populated " + cnt[id[i]]);
} }
