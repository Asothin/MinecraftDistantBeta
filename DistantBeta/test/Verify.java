public class Verify { public static void main(String[] a) throws Exception {
  for (String n : a) { Class<?> c = Class.forName(n, true, Verify.class.getClassLoader()); c.getDeclaredMethods(); System.out.println("verified+linked " + n); } } }
