import java.lang.reflect.*;
public class FizzTest {
    public static void main(String[] a) throws Exception {
        Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        Object info = u.allocateInstance(ei.class);
        Field sf = ei.class.getDeclaredField("a"); sf.setAccessible(true); sf.setLong(info, 99L);
        fd real = (fd) u.allocateInstance(fd.class);
        Field xf = fd.class.getDeclaredField("x"); xf.setAccessible(true); xf.set(real, info);
        DBWorld w = DBWorld.create(real, 99L, false);
        // water meeting lava plays the fizz sound: the listeners list must exist
        w.a(1.0, 2.0, 3.0, "random.fizz", 0.5f, 1f);
        System.out.println("sound call on the shell world OK");
    }
}
