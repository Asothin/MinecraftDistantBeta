import java.io.*;
import java.lang.reflect.*;
public class CfgTest {
    static Object get(String n) throws Exception { Field f = mod_DistantBeta.class.getDeclaredField(n); f.setAccessible(true); return f.get(null); }
    public static void main(String[] a) throws Exception {
        Method lc = mod_DistantBeta.class.getDeclaredMethod("loadConfig"); lc.setAccessible(true);
        lc.invoke(null);
        File cfg = new File(System.getProperty("user.home"), ".minecraft/config");
        System.out.println("overworld file: " + new File(cfg, "DistantBeta.properties").exists() + ", nether file: " + new File(cfg, "DistantBetaNether.properties").exists() + ", enableNether=" + get("enableNether") + ", cfgNether=" + get("cfgNether"));
        System.out.println("radius " + get("radius"));
        // turn the nether on and edit its settings
        File f = new File(cfg, "DistantBeta.properties");
        String t = new String(java.nio.file.Files.readAllBytes(f.toPath())).replace("enableNether=false", "enableNether=true");
        java.nio.file.Files.write(f.toPath(), t.getBytes());
        lc.invoke(null);
        File nf = new File(cfg, "DistantBetaNether.properties");
        System.out.println("nether file created: " + nf.exists());
        String nt = new String(java.nio.file.Files.readAllBytes(nf.toPath()));
        nt = nt.replace("radius=32", "radius=25");
        java.nio.file.Files.write(nf.toPath(), nt.getBytes());
        lc.invoke(null);
        System.out.println("after reload, active (overworld) radius " + get("radius") + ", ambient " + get("netherAmbient"));
        Object ov = get("cfgOver"), ne = get("cfgNether");
        Method ap = ov.getClass().getDeclaredMethod("apply"); ap.setAccessible(true);
        ap.invoke(ne);
        System.out.println("nether applied: radius " + get("radius") + ", ambient " + get("netherAmbient") + ", maxLevel " + get("maxLevel") + ", hd " + get("highDetailRadius"));
        ap.invoke(ov);
        System.out.println("overworld applied: radius " + get("radius") + ", ambient " + get("netherAmbient") + ", maxLevel " + get("maxLevel") + ", hd " + get("highDetailRadius"));
        System.out.println(new String(java.nio.file.Files.readAllBytes(nf.toPath())).split("\n").length + " lines in nether file; first lines:");
        String[] ls = new String(java.nio.file.Files.readAllBytes(nf.toPath())).split("\n"); for (int i = 0; i < 6; i++) System.out.println("  " + ls[i]);
    }
}
