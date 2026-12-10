import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
public class Combine {
    public static void main(String[] a) throws Exception {
        // a: dk.class (OptiFine), n.class (cloud patched), px.class (cloud patched), out.jar
        byte[] dk = OptiFineFarFix.patchRenderer(Files.readAllBytes(Paths.get(a[0])));
        byte[] n = OptiFineFarFix.patchGlobal(Files.readAllBytes(Paths.get(a[1])));
        byte[] px = Files.readAllBytes(Paths.get(a[2]));
        java.util.zip.ZipOutputStream zo = new java.util.zip.ZipOutputStream(new FileOutputStream(a[3]));
        String[] names = { "dk.class", "n.class", "px.class" }; byte[][] d = { dk, n, px };
        for (int i = 0; i < 3; i++) { zo.putNextEntry(new java.util.zip.ZipEntry(names[i])); zo.write(d[i]); zo.closeEntry(); }
        zo.close();
    }
}
