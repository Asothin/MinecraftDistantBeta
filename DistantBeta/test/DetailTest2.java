import java.io.File; import java.lang.reflect.*;
public class DetailTest2 { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 777L);
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  mod_DistantBeta.tex = new DBTextures(); mod_DistantBeta.tex.begin(null, new File(a[0], "texcache"));
  while (!mod_DistantBeta.tex.ready) Thread.sleep(20);
  DBManager m = new DBManager(world);
  Method dc = DBManager.class.getDeclaredMethod("detailChunk", int.class, int.class); dc.setAccessible(true);
  DBStore st = new DBStore(new File(a[0], "saves/W")); st.enabled = true;
  int logs = 0, leaves = 0, n = 0; long t0 = System.nanoTime();
  for (int cx = -6; cx < 6; cx++) for (int cz = -6; cz < 6; cz++) {
    DBChunk c = (DBChunk) dc.invoke(m, cx, cz); n++;
    if (c == null) { System.out.println("null at " + cx + "," + cz); continue; }
    if (c.src != 0) System.out.println("src!");
    st.putDetail(cx, cz, c.toBytes());
    DBChunk r = DBChunk.fromBytes(st.getDetail(cx, cz));
    short[] o = new short[32768]; r.decode(o);
    for (short s : o) { if (s == 0) continue; int t = DBBlocks.mSide[s]; if (t == 20 || t == 116 || t == 117) logs++; if (DBBlocks.mTop[s] == 53 || DBBlocks.mTop[s] == 133) leaves++; }
  }
  System.out.println("chunks " + n + " logs " + logs + " leaves " + leaves + " ms " + (System.nanoTime() - t0) / 1e6 / n);
  System.out.println("detail file exists " + st.detailFile(0, 0).isFile()); st.dropDetail(0, 0); System.out.println("after drop " + st.detailFile(0, 0).isFile());
} }
