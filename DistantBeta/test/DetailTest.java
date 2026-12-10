import java.lang.reflect.*;
public class DetailTest { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, Long.parseLong(a[0]));
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  DBWorld w = DBWorld.create(world, Long.parseLong(a[0]), false);
  byte[] b = new byte[32768], m = new byte[16384];
  int[] cnt = new int[256]; long t0 = System.nanoTime(); int ok = 0, n = 0;
  for (int cx = -28; cx < 28; cx++) for (int cz = -28; cz < 28; cz++) {
    n++; if (w.details(cx, cz, b, m)) ok++;
    for (int i = 0; i < 32768; i++) cnt[b[i] & 255]++;
  }
  System.out.println("ok " + ok + "/" + n + " ms/chunk " + (System.nanoTime() - t0) / 1e6 / n);
  String[] nm = {"log", "leaves", "cactus", "reeds", "pumpkin", "snow", "flower y", "flower r", "tallgrass", "chest", "spawner", "water", "ice", "sand"};
  int[] id = {17, 18, 81, 83, 86, 78, 37, 38, 31, 54, 52, 9, 79, 12};
  for (int i = 0; i < id.length; i++) System.out.print(nm[i] + "=" + cnt[id[i]] + " ");
  System.out.println();
} }
