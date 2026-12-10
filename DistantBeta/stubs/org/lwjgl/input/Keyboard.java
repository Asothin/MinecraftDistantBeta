package org.lwjgl.input;
import java.util.*;
/** Compile-time stub of the LWJGL 2 Keyboard calls DistantBeta uses (the real class comes from the game). getKeyIndex follows LWJGL's key names so that the tests can check them. */
public class Keyboard {
 public static final int KEY_NONE = 0, KEY_ESCAPE = 1, KEY_P = 0x19;
 private static final Map<String, Integer> KEYS = new HashMap<String, Integer>();
 static {
  String[] k = {"ESCAPE","1","2","3","4","5","6","7","8","9","0","MINUS","EQUALS","BACK","TAB","Q","W","E","R","T","Y","U","I","O","P","LBRACKET","RBRACKET","RETURN","LCONTROL",
    "A","S","D","F","G","H","J","K","L","SEMICOLON","APOSTROPHE","GRAVE","LSHIFT","BACKSLASH","Z","X","C","V","B","N","M","COMMA","PERIOD","SLASH","RSHIFT","MULTIPLY","LMENU","SPACE","CAPITAL",
    "F1","F2","F3","F4","F5","F6","F7","F8","F9","F10"};
  for (int i = 0; i < k.length; i++) KEYS.put(k[i], i + 1);
  KEYS.put("F11", 0x57); KEYS.put("F12", 0x58); KEYS.put("INSERT", 0xD2); KEYS.put("DELETE", 0xD3); KEYS.put("HOME", 0xC7); KEYS.put("END", 0xCF); KEYS.put("PRIOR", 0xC9); KEYS.put("NEXT", 0xD1);
 }
 public static boolean isCreated() { return false; }
 public static boolean isKeyDown(int key) { return false; }
 public static int getKeyIndex(String name) { Integer i = KEYS.get(name); return i == null ? KEY_NONE : i; }
}
