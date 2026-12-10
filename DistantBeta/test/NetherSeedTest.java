import java.lang.reflect.*;
public class NetherSeedTest { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd());
  mod_DistantBeta.netherMode = Integer.getInteger("mode", mod_DistantBeta.NP_SEEDED);
  DBWorld w1 = DBWorld.create(world, 99L, true), w2 = DBWorld.create(world, 99L, true);
  byte[] b1 = new byte[32768], b2 = new byte[32768], m = new byte[16384];
  for (int k = 0; k < 7; k++) w2.details(k * 3 - 9, 5 - k, b2, m);          // some other history first
  int same = 0, n = 0;
  for (int cx = -3; cx < 3; cx++) for (int cz = -3; cz < 3; cz++) {
    w1.details(cx, cz, b1, m); w2.details(cx, cz, b2, m); n++;
    if (java.util.Arrays.equals(b1, b2)) same++; else { java.util.Map<String,Integer> d = new java.util.TreeMap<String,Integer>(); for (int i = 0; i < 32768; i++) if (b1[i] != b2[i]) d.merge((b1[i]&255)+"->"+(b2[i]&255), 1, Integer::sum); System.out.println(cx + "," + cz + " " + d); }
  }
  System.out.println("identical " + same + "/" + n);
} }
