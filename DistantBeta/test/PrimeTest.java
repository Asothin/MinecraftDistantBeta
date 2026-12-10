import java.lang.reflect.*;
public class PrimeTest { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  Field tf = fd.class.getDeclaredField("t"); tf.setAccessible(true); tf.set(world, new wd());
  DBWorld w = DBWorld.create(world, 99L, true);
  qn g1 = new qn(w, 99L), g2 = new qn(w, 99L);
  Field hf = qn.class.getDeclaredField("h"); hf.setAccessible(true);
  int ok = 0, n = 0;
  for (int x = -4; x < 4; x++) for (int z = -4; z < 4; z++) {
    DBNetherSeed.prime(g1, null, 99L, x, z);
    g2.b(x + 1, z + 1);
    n++; if (((java.util.Random) hf.get(g1)).nextLong() == ((java.util.Random) hf.get(g2)).nextLong()) ok++;
  }
  System.out.println("same random state as vanilla chunk generation: " + ok + "/" + n);
} }
