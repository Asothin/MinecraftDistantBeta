public class MatTest { public static void main(String[] a) throws Exception {
  // register some materials in an order, encode, then decode in a JVM where the order differs (simulated with -Dflip)
  int g = DBBlocks.mat(0, 3, 2, 0), st = DBBlocks.mat(1, 1, 1, 0), lava = DBBlocks.mat(237, 237, 237, 1);
  if (Boolean.getBoolean("flip")) { DBBlocks.mat(5, 5, 5, 0); DBBlocks.mat(6, 6, 6, 0); }
  if (a.length > 0) {
    byte[] b = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(a[0]));
    DBChunk d = DBChunk.fromBytes(b); short[] o = new short[32768]; d.decode(o);
    for (int y : new int[]{10, 70}) { int m = o[y]; System.out.println("y" + y + " -> top " + DBBlocks.mTop[m] + " side " + DBBlocks.mSide[m] + " flag " + DBBlocks.mFlag[m]); }
  } else {
    DBChunk c = new DBChunk(); short[] dm = new short[32768]; for (int y = 0; y < 60; y++) dm[y] = (short) st; for (int y = 60; y < 64; y++) dm[y] = (short) g; for (int y = 64; y < 72; y++) dm[y] = (short) lava;
    c.setFromDense(dm); java.nio.file.Files.write(java.nio.file.Paths.get("/tmp/chunk.bin"), c.toBytes()); System.out.println("written");
  }
} }
