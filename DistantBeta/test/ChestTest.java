import java.lang.reflect.*;
public class ChestTest { public static void main(String[] a) throws Exception {
  Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
  sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
  Object info = u.allocateInstance(ei.class);
  Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 777L);
  fd world = (fd) u.allocateInstance(fd.class);
  Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(world, info);
  DBWorld w = DBWorld.create(world, 777L, false);
  w.c(5, 60, 5, 54); w.b(5, 60, 5);
  System.out.println("chest TE " + w.b(5, 60, 5));
  js ch = (js) w.b(5, 60, 5); ch.a(0, new iz(4, 3, 0));      // an item inside, so it is dropped when replaced
  w.f(5, 60, 5, 1);
  System.out.println("replaced ok");
} }
