import org.lwjgl.input.Keyboard;
import java.io.File;
import java.io.FileInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Properties;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GLContext;

/**
 * DistantBeta - a Distant Horizons style LOD renderer for Minecraft Beta 1.7.3 (single player).
 * Install: put DistantBeta.jar (or the .zip) in .minecraft/mods/ with ModLoader.
 */
public class mod_DistantBeta extends BaseMod {
    // ---- config (config/DistantBeta.properties in .minecraft) ----
    static boolean enabled = true;
    static int radius = 640;           // how far (blocks) LODs extend
    static boolean extremeDistantTerrain = false;   // radius up to 256 chunks instead of 128 (DistantBeta.properties only, both dimensions)
    static int radiusFile = 40;        // radius as the file has it (chunks, 0-256): above what radius can be (extremeDistantTerrain=false and more than 128) it is kept and written back as it is, the clamped radius is what counts
    /** The most chunks the radius can be: 128, or 256 with extremeDistantTerrain. */
    static int radiusMax() { return extremeDistantTerrain ? 256 : 128; }
    static float fogStart = 1.5f;     // LOD fog start as fraction of vanilla render distance
    static int maxLevel = 1;           // largest cell = 1 << maxLevel blocks (16 = one cell per chunk)
    static float detailCurve = 1f;   // cell growth curve, see config (0 = every mesh at maxCell)
    static int squeezeFrames = 4;      // squeeze is refreshed over this many frames
    static float revealSpeed = 96f;    // blocks/second the LOD radius grows after a world loads (0 = instant)
    static boolean removeVanillaFog = true;
    static boolean removeLodFog = false;
    static boolean disableFarPlane = true;         // the game's far plane (2 x render distance) is replaced by a huge one
    static float farPlaneDistanceModifier = 1f;    // the game's far plane x this (1 = unchanged)
    static float farPlaneFloor = 0f;               // blocks: the far plane is at least this far, whatever the modifier gives
    static boolean renderSkyAtAllDistances = true;   // draw the sky, sun, moon and stars at the Short and Tiny render distances too (the game hides them there)
    static final int SKY_FAR = 0, SKY_VANILLA = 1, SKY_MUL = 2, SKY_OFF = 3;
    static int skyFogSel = SKY_FAR;                  // skyFog: SKY_FAR, SKY_VANILLA or SKY_MUL (= custom)
    static float skyFogEndV = 1f;                    // skyFogEnd: 0 (off) or the multiplier 0.05-3.0 (used with custom)
    static int skyFogMode = SKY_FAR;                 // skyFogEnd: "far" (the sky blend of the Far render distance at every render distance), "vanilla" or a multiplier
    static float skyFogMul = 1f;                     // the multiplier (SKY_MUL)
    static boolean animateWater = true, animateFire = true, animatePortal = true;   // the distant texture follows the game's animated one: its brightness everywhere, the animated texture itself within the high detail radius (GPU path)
    static boolean animateLava = true;               // (DistantBeta.properties only, both dimensions) the same for lava; with false the lava is a still texture that still pulses with the brightness of the lava next to the player
    static boolean waterTransparency = true, iceTransparency = true;   // real see-through water / ice (a translucent pass over the distant floor) within the high detail radius (GPU path); false = the opaque, floor-coloured surface
    static boolean textures = true;
    static boolean exactTextures = true;   // within the high detail radius the tiles are drawn exactly as they are in the game files / the texture pack (one texture per tile, nearest filtering, no mip-maps); false = the mip-mapped tiers
    static int fullTexCell = 1;        // cells up to this size use 1:1 textures (0 = no cell size does)
    static int halfTexCell = 2;        // cells up to this size use 0.5:1 textures (bigger: 0.25:1; 0 = no cell size does)
    static boolean cache = true;       // keep processed chunks in saves/<world>/DistantBetaCache
    static boolean liveUpdates = true; // read the world: the chunks the game has loaded (changes show up) and its saved chunk files. Off: only the cache and the generator
    static boolean gpuRender = true;   // squeeze in a vertex shader and keep the tiles in vertex buffers (falls back to the CPU when unsupported)
    private static boolean gpuChecked, gpuErrChecked;
    private static int gpuFrames;
    static int meshThreads = 1;        // threads that build the distant terrain (resolved from the meshThreads setting: half / full / a number)
    static String meshThreadsText = "full";
    static boolean enableLogging = true, enableConsoleLogging = false;
    static boolean distantDetails = true; // add procedural trees to terrain that has not been generated yet (never cached)
    static boolean highDetailRender = true;   // real shapes and alpha textures for plants, stairs, rails, torches ... near the game's own render area
    static int highDetailRadius = 64;             // blocks (the file has chunks) (beyond the game's render area) covered by it; part of radius, not added to it
    static boolean alwaysRenderPaintings = true;  // paintings in the game's render area that the game stops drawing (by their size, 43-171 blocks) are drawn by the distant terrain
    static boolean alwaysRenderSigns = true;      // the same for signs (the game stops drawing them at 64 blocks)
    static boolean fenceConnections = false;      // high detail zone: fences also connect to solid blocks (like the game), not only to other fences
    static boolean blockRotation = true;          // furnaces, dispensers, pumpkins, crafting tables, chests, pistons and the stone slab 44:4 show the faces the game shows (their front, state and rotation) wherever the terrain is drawn 1:1 (levers and the arm of an extended piston only in the high detail radius); false = the plain cubes
    static boolean liveSettings = false;          // the settings screens apply (and save) every change at once instead of at Done & Apply; the settings that need the terrain rebuilt wait for the end of a slider's drag (DBGui)
    static boolean flowingLiquids = true;         // flowing water and lava inside the high detail radius (also with High Detail off) take the heights the game gives them from their stored level (sloping tops, falls, the sides down to the floor); false = flat surfaces
    static boolean cloudDepthAccurate = true;   // clouds are hidden by terrain per pixel (shader); false = lightweight: depth mode picked by the camera's height
    static int cloudHeight = 0;        // blocks added to the height of the clouds (0 = the game's, and OptiFine's setting, as it is). Needs the cloud height patch in the game classes (DistantBetaRender jar)
    static int cloudRadius = 0;        // CHUNKS the clouds extend to (0 = 3/4 of radius, at least 18). Needs the cloud patch applied to minecraft.jar
    static int seabedRadius = 64;     // blocks (the file has chunks) beyond the game's render area where coarse distant water also gets a sea floor (0 = off)
    static boolean frustumCulling = true;   // skip tiles that are outside the view (their directions from the camera survive the squeeze, so the test is exact)
    static int ringChunks = 2;          // chunks inside the game's render area edge that are also meshed; drawn only where the game has drawn nothing (0 = off)
    static boolean caveCulling = true;  // skip faces of caves that are closed off from the open air
    static boolean blockLight = true;  // torches, lava, glowstone ... light the distant terrain around them
    static java.lang.reflect.Field fMinX, fMinZ, fMaxX, fMaxZ;
    static boolean winBroken;
    private static int winLogs, logX0, logZ0;
    static File texCacheDir;
    static DBTextures tex;

    private static boolean warnedPatch;
    private static int tickCount;
    static DBManager mgr;
    static DBTiles tiles = new DBTiles();
    static boolean failed;
    private static final FloatBuffer buf = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();

    public mod_DistantBeta() {
        loadConfig();
        ModLoader.SetInGameHook(this, true, false);
        ModLoader.SetInGUIHook(this, true, false);
        DBLog.log("[DistantBeta] loaded (cloud build 109 (works with the game's RenderGlobal replaced by a subclass, as HeightsBeta does: the sky fog (Sky Mode, Sky Smoothing) and the built-section reading no longer depend on the class being called n); cloud build 108 (distant glass no longer vanishes with distance: the smallest mip levels of the glass texture are a pale pane above the alpha test); cloud build 107 (High Detail torches on a wall are attached to it like in the game: the foot on the wall, leaning outwards); cloud build 106 (compatibility with the HeightsBeta mod: when it is on for the world and Live Changes is on, the blocks at y 128-255 of its saved chunks are drawn too, read from <world>/HeightsBeta/region and cached in <world>/HeightsBeta/DistantBetaCache, on servers streamed from the server and cached in servercache/<world id>/HeightsBetaCache; the Nether and worlds without HeightsBeta are unchanged); cloud build 105 (the word WARNING in the tooltips is red); cloud build 104 (the tooltip text is smaller: 0.75 of the game's font, the box keeps its width of 300 pixels and shrinks in height); cloud build 103 (all 59 tooltips; Cloud Radius is AUTO or 16-128 chunks in steps of 2); cloud build 102 (tooltips for 52 of the controls, from the author's list; the text fields have them too; a tip too high for OptiFine's place is shown at the other one); cloud build 101 (the tooltips follow OptiFine's numbers: a box of 300 pixels at the left column, 11 pixels per line, two space indents, the same dark box, shown after 700 ms of the mouse staying still, above or below the buttons); cloud build 100 (mouse-over tooltips; the Enable button has the first); cloud build 99 (Flowing Liquids: no black line in the lava at the edge of the High Detail Radius: the lava of the zone is a ninth lower than a full block (the game's), the lava beyond the radius is a full block; the tops of the lava next to such a chunk rise to its height along the shared edge, a ramp of a ninth over one block, so that nothing behind is seen between the two); cloud build 98 (Nether block light: lava, fire and glowstone light is no longer too bright at the low levels: it follows the Nether's own light table (0.1 + 0.9 x the curve, the 0.1 being the ambient level) and not the Overworld's (0.05 + 0.95 x the curve), at every Brightness setting; water and ice are lit by block light now (torches, lava, glowstone next to a lake or a block of ice), with Water Transparency / Ice Transparency OFF (the opaque water and ice get the additive pass like every other block) and ON (an additive family of their own, drawn right after the water and after the ice, weighted by their opacity); cloud build 97 (Nether light: the block light of generated terrain in the Nether (lava, glowstone, fire) is now spread across the chunk borders, with the neighbouring chunks, so it no longer stops dead at the seam of a chunk and leaves the next one dark or lit by a source of its own; it is done in memory when a chunk arrives (not stored in the cache, so existing caches get it too, in any order of arrival); cloud build 96 (Nether Populate: new setting OFF (false in the config), the default and the first of OFF / Vanilla / Seeded / Exact: in the Nether Distant Details counts as off whatever the global setting says, and like Vanilla the game's generation is not changed in any way; the installed populate wrapper leaves the random numbers alone under OFF and Vanilla; a config that says seeded / exact / vanilla keeps it; the Animations... button of the main screen reads Animations & Transparency...; Live Setting Updates (new setting, OFF by default, after Extreme Distant Terrain): the settings screens apply and save every change at once (sliders that need the terrain rebuilt when the handle is let go, the others at every step; not the Advanced screen and Nether Populate; the setting itself is always immediate); fix to build 92: with Flowing Liquids ON the first tile of each meshing thread failed (the light of the corner cells was written past the end of the grid), which left the square gaps; Flowing Liquids (new setting, ON by default, after Block Rotation): within the High Detail Radius, also with High Detail OFF, flowing water and lava have the heights the game gives them from their stored level (the corner of every top is made of the four blocks around it: sloping tops along a flow, full height sides under a fall, the sides down to the floor, the underside of water over open air), lava is no longer a plain cube there (what stands against it shows its faces, the surface lies at 8/9 of a block like the game's), and cached chunks get the levels in the background (Live Changes); off = the flat surfaces as before; Block Rotation (new setting, ON by default, after Fence Block Connections): wherever the terrain is drawn 1:1 (the High Detail Radius and the stretch beyond it before the cells grow; with Maximum Cell Size 1 the whole radius), also with High Detail OFF, the furnace, dispenser, pumpkin and jack o'lantern show their front, the crafting table its two side faces, the chest its front and its double halves, the piston its face, back and sides (turned the way the game turns them), its inner face and its arm and pad when extended, the lever its position (rotation, on / off; levers and the arm of an extended piston only within the High Detail Radius, as before) and the stone slab 44:4 its one tile on every face; Water Transparency and Ice Transparency are ON by default; Exact Textures (new setting, ON by default, before Extreme Distant Terrain): within the High Detail Radius the tiles are drawn exactly as the game files or the texture pack have them (nearest filtering, no mip-maps), also with High Detail OFF; Glass: the game culls its back faces and so does the distant glass (a block or a group of blocks shows its near faces only), and the distant glass keeps its one pixel outline at every distance (the texture sizes keep the frame opaque instead of averaging it away); Water Transparency / Ice Transparency: real see-through water and ice within the High Detail Radius, also with High Detail off (off = unchanged), drawn from the game's own water and ice tiles with the colour and opacity of every pixel (highlights and shade as the game draws them, the live animated water tile included); only the nearest layer is drawn (like the game's fancy graphics), ice over the floor with no water layer under it, no hairline crack at the game's render edge, and inside the render area the distant water fills only the sections the game has not built yet; Extreme Distant Terrain: radius up to 256 chunks in steps of 2 (the Radius slider follows the setting at once), Animate Lava off: a still lava texture that still pulses with the brightness of the nearby lava, Sky Smoothing 0.0-3.0 in 0.05 steps (0 = OFF), Fog Start below 1.0 fogs the game's terrain too (water and ice as well), Remove Vanilla Fog off: the game's own fog on the distant terrain (Remove Distant Fog counts as on), 0 = OFF for Radius, Full/Half Texture Mesh and Mesh Curve (curve 0 = every mesh at Max Mesh Size, 0.05 steps up to 3.0), Live Changes off no longer reads the world and no longer leaves holes along the game's edge, fog start taken straight from the settings (shader uniform, fixed-function fog coordinate set), start kept below the end, Cloud Height and Disable Far Plane swapped, always show paintings and signs beyond the game's range (toggles), paintings on the wall mesh, block light by day, ice colour by opacity, bright water colour, pack water, settings screens, far plane, BetaTweaks, real-distance fog, sky at all distances; squeeze fits the real far plane; sky dome fog, Far look), radius=" + radius + ", enabled=" + enabled + ")");
        if (removeVanillaFog) DBLog.log("[DistantBeta] removeVanillaFog=true: needs the fog patch classes inserted into minecraft.jar");
    }

    public String Version() {
        return "DistantBeta 1.5 for Beta 1.7.3";
    }

    private static boolean warnedFar, warnedHeight;
    private static int farTicks;

    private static Object lastPack;
    private static boolean inPackMenu;

    /** Called by ModLoader every tick while a menu is open (nothing runs when no menu is open): notices the Mods and Texture Packs screen opening and closing. */
    public boolean OnTickInGUI(Minecraft mc, da gui) {
        if (gui instanceof ft) {
            if (!inPackMenu) {                 // the menu just opened: remember the pack the game has now
                inPackMenu = true;
                try { lastPack = mc.D != null ? mc.D.a : null; } catch (Throwable t) { lastPack = null; }
            }
        } else if (inPackMenu) {
            packMenuClosed(mc);
        }
        try { if (enableKeybind) DBGui.keyTick(mc, false); DBGui.hook(mc, gui); }
        catch (Throwable t) { if (!guiFailed) { guiFailed = true; DBLog.log("[DistantBeta] the settings button could not be added: " + t); } }
        return true;
    }

    private static boolean guiFailed;

    /** The Mods and Texture Packs menu was closed: when the selected pack is another one, rebuild what depends on it (textures, tint maps, tile colours) without a restart. */
    private static void packMenuClosed(Minecraft mc) {
        inPackMenu = false;
        Object pack = null;
        try { pack = mc.D != null ? mc.D.a : null; } catch (Throwable t) { pack = null; }
        if (pack == null || pack == lastPack) return;
        lastPack = pack;
        DBLog.log("[DistantBeta] texture pack changed: the textures and the distant terrain are rebuilt");
        if (tex != null) { tex.dispose(); tex = null; }
        DBAnim.reset();
        stopManager();                       // the next world frame builds a new manager (tint maps and colours of the new pack) and new textures
    }

    public boolean OnTickInGame(Minecraft mc) {
        if (enableKeybind) { try { DBGui.keyTick(mc, true); } catch (Throwable t) { if (!guiFailed) { guiFailed = true; DBLog.log("[DistantBeta] the settings key does not work: " + t); } } }
        if (inPackMenu) packMenuClosed(mc);    // the menu was left for the game itself
        if (!warnedFar && ++farTicks > 200) {
            warnedFar = true;
            if (!DBFarPlane.patched) DBLog.log("[DistantBeta] the far plane patch is not applied to minecraft.jar (use the DistantBetaRender jar; with BetaTweaks keep it below the BetaTweaks jar mod): disableFarPlane, farPlaneDistanceModifier and farPlaneFloor do nothing");
            else if (renderSkyAtAllDistances && !DBFarPlane.skyPatched) DBLog.log("[DistantBeta] renderSkyAtAllDistances is on but the sky patch is not in the game classes (the DistantBetaRender jar is from an older build, or the game is not in the world yet): the sky is still hidden at Short and Tiny");
            if (DBFarPlane.patched && removeVanillaFog && skyFogMode == SKY_FAR && !DBFarPlane.fogPatched) DBLog.log("[DistantBeta] skyFog=far: the fog colour patch is not in the game classes (the DistantBetaRender jar is from an older build): the fog end of the sky is Far's but the fog colour still follows the render distance");
        }
        if (removeVanillaFog && !warnedPatch && ++tickCount > 200) {
            warnedPatch = true;
            if (!DBFog.patched) DBLog.log("[DistantBeta] removeVanillaFog is on but the fog patch is not applied to minecraft.jar (insert the FogPatch classes), vanilla fog stays.");
        }
        if (cloudHeight > 0 && !warnedHeight && DBClouds.drawn > 0 && !DBClouds.heightPatched) {
            warnedHeight = true;
            DBLog.log("[DistantBeta] cloudHeight is set but the cloud height patch is not in the game classes (the DistantBetaRender jar is from an older build): the clouds stay at their height.");
        }
        if (cfgOver != null && enabled && !failed && !(mc.j instanceof DBEffects)) {
            mc.j = new DBEffects(mc.f, mc.p);
        }
        return true;
    }

    // ---- per dimension settings: the overworld ones (DistantBeta.properties) and, when enableNether is true, the Nether's (DistantBetaNether.properties)
    static boolean enableNether = true;       // draw distant terrain in the Nether too
    static final float netherAmbient = 0.10f; // Nether: brightness of unlit surfaces (vanilla minimum 0.1); light sources add to it (not a setting)
    /**
     * netherPopulate (the order of the setting): OFF = no distant details in the Nether (Distant Details counts as off there) and the game's generation is left alone, vanilla = distant details,
     * the game is left alone, seeded = the game's Nether populate is seeded per chunk, exact = primed with the vanilla random state.
     */
    static final int NP_OFF = 0, NP_VANILLA = 1, NP_SEEDED = 2, NP_EXACT = 3;
    static int netherMode = NP_OFF;
    static final String[] NETHER_MODES = { "false", "vanilla", "seeded", "exact" };

    /** Does the mod seed the populate of the real game's Nether? Only in single player, in the Nether, with Distant Details on and Nether Populate seeded or exact: OFF and vanilla leave the game's generation alone. */
    static boolean changesNetherGeneration(boolean singleplayer, boolean nether) {
        return singleplayer && nether && distantDetails && (netherMode == NP_SEEDED || netherMode == NP_EXACT);
    }       // as the config has them (the cache folders of the details are named by them: details_vanilla ...)
    static boolean activeNether;              // the dimension being drawn
    private static int activeDim = Integer.MIN_VALUE;
    /** The far plane floor in blocks: farPlaneFloor, raised to what the sky needs when renderSkyAtAllDistances is on. */
    static float skyFloor() { return renderSkyAtAllDistances ? Math.max(farPlaneFloor, DBFarPlane.SKY_FLOOR) : farPlaneFloor; }
    private static Cfg cfgOver, cfgNether;

    /** The settings that can differ between dimensions (they live in the static fields above while a dimension is drawn). The other settings are global (parseGlobal), including enabled. */
    private static final class Cfg {
        boolean renderSky;
        int skySel, radius, maxLevel, fullTexCell, halfTexCell, highDetailRadius, seabedRadius, ringChunks;
        float skyEnd, fogStart, detailCurve;

        static Cfg capture() {
            Cfg c = new Cfg();
            c.radius = mod_DistantBeta.radius; c.maxLevel = mod_DistantBeta.maxLevel; c.fullTexCell = mod_DistantBeta.fullTexCell; c.halfTexCell = mod_DistantBeta.halfTexCell;
            c.highDetailRadius = mod_DistantBeta.highDetailRadius; c.seabedRadius = mod_DistantBeta.seabedRadius; c.ringChunks = mod_DistantBeta.ringChunks;
            c.renderSky = mod_DistantBeta.renderSkyAtAllDistances; c.skySel = mod_DistantBeta.skyFogSel; c.skyEnd = mod_DistantBeta.skyFogEndV; c.fogStart = mod_DistantBeta.fogStart; c.detailCurve = mod_DistantBeta.detailCurve;
            return c;
        }

        void apply() {
            mod_DistantBeta.radius = this.radius; mod_DistantBeta.maxLevel = this.maxLevel; mod_DistantBeta.fullTexCell = this.fullTexCell; mod_DistantBeta.halfTexCell = this.halfTexCell;
            mod_DistantBeta.highDetailRadius = this.highDetailRadius; mod_DistantBeta.seabedRadius = this.seabedRadius; mod_DistantBeta.ringChunks = this.ringChunks;
            mod_DistantBeta.renderSkyAtAllDistances = this.renderSky; mod_DistantBeta.skyFogSel = this.skySel; mod_DistantBeta.skyFogEndV = this.skyEnd; mod_DistantBeta.fogStart = this.fogStart; mod_DistantBeta.detailCurve = this.detailCurve;
            applySkyFog();
        }
    }

    /** skyFog: "vanilla", "far" or "custom" (anything unreadable = far, the default); skyFogEnd: 0 (or below) = off, else a multiplier of 0.05-3.0 (anything unreadable = 1.0). skyFogEnd only counts with skyFog=custom. */
    static void parseSkyFog(String sel, String end) {
        sel = sel.trim().toLowerCase();
        skyFogSel = sel.equals("vanilla") ? SKY_VANILLA : sel.equals("custom") ? SKY_MUL : SKY_FAR;
        float m = 1f;
        try { m = Float.parseFloat(end.trim()); } catch (NumberFormatException e) { }
        skyFogEndV = m != m ? 1f : (m <= 0f ? 0f : Math.max(0.05f, Math.min(3f, m)));
        applySkyFog();
    }
    /** The sky fog mode that is drawn, from the selection (skyFogSel) and the multiplier (skyFogEndV). */
    static void applySkyFog() {
        skyFogMul = skyFogEndV > 0f ? skyFogEndV : 1f;
        skyFogMode = skyFogSel == SKY_VANILLA ? SKY_VANILLA : skyFogSel == SKY_MUL ? (skyFogEndV <= 0f ? SKY_OFF : SKY_MUL) : SKY_FAR;
    }
    static String skyFogText() { return skyFogSel == SKY_VANILLA ? "vanilla" : skyFogSel == SKY_MUL ? "custom" : "far"; }
    static String skyFogEndText() { return skyFogEndV <= 0f ? "0" : String.valueOf(skyFogEndV); }

    /** v limited to lo..hi; NaN gives def. */
    static float clampF(float v, float lo, float hi, float def) { return v != v ? def : (v < lo ? lo : (v > hi ? hi : v)); }
    /** A cell size in blocks: 1, 2, 4, 8 or 16 (limited to 1-16, rounded down to a power of two). */
    static int cellSize(int v) { int c = 1; v = clamp(v, 1, 16); while ((c << 1) <= v) c <<= 1; return c; }
    /** The largest cell size that still uses a texture resolution: 0 (no cell size does), else 1, 2, 4, 8 or 16. */
    static int texCell(int v) { return v <= 0 ? 0 : cellSize(v); }

    private static String pv(Properties p, String key, String ov, String ne, boolean nether) { return p.getProperty(key, nether ? ne : ov).trim(); }

    /** Reads the settings that are the same in every dimension (DistantBeta.properties only) into the static fields. */
    private static void parseGlobal(Properties p) {
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "true").trim());
        textures = Boolean.parseBoolean(p.getProperty("textures", "true").trim());
        exactTextures = Boolean.parseBoolean(p.getProperty("exactTextures", "true").trim());
        frustumCulling = Boolean.parseBoolean(p.getProperty("frustumCulling", "true").trim());
        caveCulling = Boolean.parseBoolean(p.getProperty("caveCulling", "true").trim());
        alwaysRenderPaintings = Boolean.parseBoolean(p.getProperty("alwaysRenderPaintings", "true").trim());
        alwaysRenderSigns = Boolean.parseBoolean(p.getProperty("alwaysRenderSigns", "true").trim());
        fenceConnections = Boolean.parseBoolean(p.getProperty("fenceConnections", "false").trim());
        blockRotation = Boolean.parseBoolean(p.getProperty("blockRotation", "true").trim());
        flowingLiquids = Boolean.parseBoolean(p.getProperty("flowingLiquids", "true").trim());
        highDetailRender = Boolean.parseBoolean(p.getProperty("highDetailRender", "true").trim());
        removeVanillaFog = Boolean.parseBoolean(p.getProperty("removeVanillaFog", "true").trim());
        removeLodFog = Boolean.parseBoolean(p.getProperty("removeLodFog", "false").trim());
        cache = Boolean.parseBoolean(p.getProperty("cache", "true").trim());
        distantDetails = Boolean.parseBoolean(p.getProperty("distantDetails", "true").trim());
        liveUpdates = Boolean.parseBoolean(p.getProperty("liveUpdates", "true").trim());
        disableFarPlane = Boolean.parseBoolean(p.getProperty("disableFarPlane", "true").trim());
        blockLight = Boolean.parseBoolean(p.getProperty("blockLight", "true").trim());
        revealSpeed = Float.parseFloat(p.getProperty("revealSpeed", "96").trim());
        farPlaneDistanceModifier = Float.parseFloat(p.getProperty("farPlaneDistanceModifier", "1").trim());
        if (!(farPlaneDistanceModifier >= 1f)) farPlaneDistanceModifier = 1f;
        farPlaneFloor = Float.parseFloat(p.getProperty("farPlaneFloor", "0").trim());
        if (!(farPlaneFloor > 0f)) farPlaneFloor = 0f;
        squeezeFrames = clamp(Integer.parseInt(p.getProperty("squeezeFrames", "4").trim()), 1, 120);
        extremeDistantTerrain = Boolean.parseBoolean(p.getProperty("extremeDistantTerrain", "false").trim());       // before parseDim: it sets how far the radius can go
        liveSettings = Boolean.parseBoolean(p.getProperty("liveSettings", "false").trim());
    }

    /** Reads the per dimension settings of p into the static fields (ne = the Nether file, whose defaults differ). */
    private static void parseDim(Properties p, boolean ne) {
        radiusFile = clamp(Integer.parseInt(pv(p, "radius", "40", "32", ne)), 0, 256);          // the file has chunks, up to 256 whatever extremeDistantTerrain says (it stays as it is)
        radius = Math.min(radiusFile, radiusMax()) * 16;                                         // the clamp: 128 chunks, or 256 with extremeDistantTerrain; 0 = no distant terrain in this dimension
        final float fs = Float.parseFloat(pv(p, "fogStart", "1.5", "1.5", ne));
        fogStart = fs != fs ? 1.5f : (fs <= 0f ? 0f : Math.max(0.1f, Math.min(10f, fs)));       // 0 = no LOD fog in this dimension
        int mc = clamp(Integer.parseInt(pv(p, "maxCell", "2", "2", ne)), 1, 16);
        maxLevel = 0;
        while ((1 << (maxLevel + 1)) <= mc) maxLevel++;       // round down to a power of two
        detailCurve = clampF(Float.parseFloat(pv(p, "detailCurve", "1", "1", ne)), 0f, 3f, 1f);
        renderSkyAtAllDistances = Boolean.parseBoolean(pv(p, "renderSkyAtAllDistances", "true", "true", ne));
        parseSkyFog(pv(p, "skyFog", "far", "far", ne), pv(p, "skyFogEnd", "1.0", "1.0", ne));
        fullTexCell = texCell(Integer.parseInt(pv(p, "fullTexCell", "1", "1", ne)));
        halfTexCell = Math.max(fullTexCell, texCell(Integer.parseInt(pv(p, "halfTexCell", "2", "2", ne))));
        if (ne) { netherMode = NP_OFF; final String nm = p.getProperty("netherPopulate", "false").trim(); for (int i = 0; i < NETHER_MODES.length; i++) if (NETHER_MODES[i].equalsIgnoreCase(nm)) netherMode = i; }
        highDetailRadius = clamp(Integer.parseInt(pv(p, "highDetailRadius", "4", "4", ne)), 0, Math.min(128, radius / 16)) * 16;       // the file has chunks; part of radius; 0 = off in this dimension
        seabedRadius = ne ? 0 : clamp(Integer.parseInt(pv(p, "seabedRadius", "4", "4", false)), 0, 128) * 16;                      // overworld only (there is no water to cover in the Nether)
        ringChunks = clamp(Integer.parseInt(pv(p, "ringChunks", "2", "2", ne)), 0, 8);
    }

    /**
     * The LOD fog's own ramp (fogStart .. radius) is not drawn: removeLodFog (all dimensions), fogStart=0 (this dimension), or removeVanillaFog=false: the game's own fog then covers the
     * distant terrain as well (render), and removeLodFog counts as true so that there are never two fogs on top of each other (the setting itself is kept as it is).
     */
    static boolean lodFogOff() { return !removeVanillaFog || removeLodFog || fogStart <= 0f; }
    /**
     * fogStart below 1 (the LOD fog on, the game's own fog removed): the fog starts inside the area the game draws, so the game's terrain gets it too. Without it the fog
     * would start with a step where the distant terrain meets the game's. vr = the game's render distance, end = where the LOD fog ends.
     */
    static boolean coversGameTerrain(float vr, float end) { return removeVanillaFog && !lodFogOff() && fogStart < 1f && end > vr + 1f; }
    /** Set by renderLods for the next world pass (DBFog.enable): the fog the game's own terrain gets, in blocks. coverEnd 0 = none. */
    static volatile float coverStart, coverEnd;
    private static int gameFogMetric = -1;
    /** How the fog of the game measures a distance, so that the distant terrain's fog can measure the same way: 2 = the distance to the eye (GL_NV_fog_distance, which the game turns on), else 1 = the depth. */
    static int gameFogMetric() {
        if (gameFogMetric < 0) { try { final Object caps = GLContext.getCapabilities(); gameFogMetric = caps.getClass().getField("GL_NV_fog_distance").getBoolean(caps) ? 2 : 1; } catch (Throwable t) { gameFogMetric = 1; } }
        return gameFogMetric;
    }
    /** Where the LOD fog starts: fogStart x the game's render distance vr, but always at least a block short of the fog end (a start at or past the end would make no fog ramp at all). */
    static float fogStartAt(float vr, float end) { final float s = vr * fogStart; return s < end - 1f ? s : Math.max(0f, end - 1f); }
    private static float fogLogS = -1f, fogLogE = -1f, fogS, fogE; private static int fogLogs;

    private static String ln(String comment, String key, Object value) { return (comment == null ? "" : "# " + comment + "\n") + key + "=" + value + "\n"; }

    /** The per dimension part of a settings file, from the static fields (no global settings). */
    private static String dimText(boolean ne) { return settingsText(ne, false); }

    /**
     * The text of a settings file, in the order of the settings screens, one section (a comment line) per screen. The global settings (global = true) only exist in
     * DistantBeta.properties, which is also the overworld file; the Nether file has the per dimension settings in the same order, plus netherPopulate (and no seabedRadius).
     * The other comments are the value ranges.
     */
    private static String settingsText(boolean ne, boolean global) {
        StringBuilder b = new StringBuilder();
        if (global) {
            b.append("# Main\n");
            b.append(ln(null, "enabled", enabled));
            b.append(ln(null, "enableNether", enableNether));
            b.append(ln(null, "serverChunks", DBNet.serverChunks));
            b.append(ln(null, "highDetailRender", highDetailRender));
            b.append(ln(null, "distantDetails", distantDetails));
            b.append(ln(null, "liveUpdates", liveUpdates));
            b.append(ln(null, "blockLight", blockLight));
            b.append(ln("cloudHeight=0 (default); 1-150", "cloudHeight", cloudHeight));
            b.append(ln("cloudRadius=0 (automatic); 16-128", "cloudRadius", cloudRadius));
            b.append(ln("cloudDepth=simple; accurate", "cloudDepth", cloudDepthAccurate ? "accurate" : "simple"));
            b.append(ln(null, "removeVanillaFog", removeVanillaFog));
            b.append(ln(null, "removeLodFog", removeLodFog));
            b.append("\n");
        }
        b.append(ne ? "# Nether\n" : "# Overworld\n");
        b.append(ln("radius=0 (off); 1-128; 1-256 with extremeDistantTerrain", "radius", radiusFile));
        b.append(ln("highDetailRadius=0 (off); 1-128", "highDetailRadius", highDetailRadius / 16));
        if (!ne) b.append(ln("seabedRadius=0 (off); 1-128", "seabedRadius", seabedRadius / 16));
        else b.append(ln("netherPopulate=false; vanilla; seeded; exact", "netherPopulate", NETHER_MODES[netherMode]));
        b.append(ln("maxCell=1; 2; 4; 8; 16", "maxCell", 1 << maxLevel));
        b.append(ln("fullTexCell/halfTexCell=0 (off); 1; 2; 4; 8; 16", "fullTexCell", fullTexCell));
        b.append(ln(null, "halfTexCell", halfTexCell));
        b.append(ln("detailCurve=0 (off: every mesh at maxCell); 0.05-3.0", "detailCurve", detailCurve));
        b.append(ln("ringChunks=0 (off); 1-8", "ringChunks", ringChunks));
        b.append(ln("fogStart=0 (off); 0.1-10.0", "fogStart", fogStart));
        b.append(ln(null, "renderSkyAtAllDistances", renderSkyAtAllDistances));
        b.append(ln("skyFog=vanilla/far/custom", "skyFog", skyFogText()));
        b.append(ln("skyFogEnd=0 (off); 0.05-3.0", "skyFogEnd", skyFogEndText()));
        if (global) {
            b.append("\n# Animations\n");
            b.append(ln(null, "animateWater", animateWater));
            b.append(ln(null, "animateLava", animateLava));
            b.append(ln(null, "animateFire", animateFire));
            b.append(ln(null, "animatePortal", animatePortal));
            b.append(ln(null, "waterTransparency", waterTransparency));
            b.append(ln(null, "iceTransparency", iceTransparency));
            b.append("\n# Optimization\n");
            b.append(ln(null, "textures", textures));
            b.append(ln(null, "cache", cache));
            b.append(ln(null, "frustumCulling", frustumCulling));
            b.append(ln(null, "caveCulling", caveCulling));
            b.append(ln("cacheHiddenDepth=0 (off); 1-48", "cacheHiddenDepth", DBChunk.PRUNE_Y));
            b.append(ln("meshThreads=0; half; full; 1-(max number of threads)", "meshThreads", meshThreadsText));
            b.append(ln(null, "exactTextures", exactTextures));
            b.append(ln(null, "extremeDistantTerrain", extremeDistantTerrain));
            b.append(ln(null, "liveSettings", liveSettings));
            b.append("\n# Misc\n");
            b.append(ln(null, "disableFarPlane", disableFarPlane));
            b.append(ln(null, "alwaysRenderPaintings", alwaysRenderPaintings));
            b.append(ln(null, "alwaysRenderSigns", alwaysRenderSigns));
            b.append(ln(null, "fenceConnections", fenceConnections));
            b.append(ln(null, "blockRotation", blockRotation));
            b.append(ln(null, "flowingLiquids", flowingLiquids));
            b.append("\n# Advanced\n");
            b.append(ln(null, "enableLogging", enableLogging));
            b.append(ln(null, "enableConsoleLogging", enableConsoleLogging));
            b.append(ln(null, "gpuRender", gpuRender));
            b.append(ln(null, "revealSpeed", revealSpeed));
            b.append(ln(null, "farPlaneDistanceModifier", farPlaneDistanceModifier));
            b.append(ln(null, "farPlaneFloor", farPlaneFloor));
            b.append(ln(null, "squeezeFrames", squeezeFrames));
        }
        return b.toString();
    }

    // ---- DistantBetaGui.properties: how the settings screens are reached (not settings on the screens themselves)
    static boolean addVideoSettingsButton = true;     // the Distant Beta... button in the Video Settings (OptiFine: in its Other... screen)
    static boolean enableKeybind = false;             // openGuiKey opens the settings screens in the game
    static String openGuiKeyText = "p";
    static int openGuiKey = Keyboard.KEY_P;

    /** The LWJGL key of a name ("p", "F6", "INSERT", ...); 0 when there is no such key. */
    static int keyIndex(String name) {
        try { return Keyboard.getKeyIndex(name.trim().toUpperCase()); } catch (Throwable t) { return name.trim().equalsIgnoreCase("p") ? Keyboard.KEY_P : 0; }
    }

    static void parseGui(Properties p) {
        addVideoSettingsButton = Boolean.parseBoolean(p.getProperty("addVideoSettingsButton", "true").trim());
        enableKeybind = Boolean.parseBoolean(p.getProperty("enableKeybind", "false").trim());
        String k = p.getProperty("openGuiKey", "p").trim();
        int i = keyIndex(k);
        if (i <= Keyboard.KEY_ESCAPE) { k = "p"; i = Keyboard.KEY_P; }                 // no such key (Escape closes the screens, so it is no key to open them)
        openGuiKey = i;
        openGuiKeyText = k.length() == 1 ? k.toLowerCase() : k.toUpperCase();
    }

    static String guiText() {
        return ln(null, "addVideoSettingsButton", addVideoSettingsButton) + ln(null, "enableKeybind", enableKeybind) + ln("openGuiKey=a letter, a digit or the name of a key (F6, INSERT, ...)", "openGuiKey", openGuiKeyText);
    }

    /** The settings file (or an empty set when it does not exist yet: every key then has its default). */
    static Properties readConfig(boolean nether) {
        Properties p = new Properties();
        try {
            File f = new File(new File(Minecraft.b(), "config"), nether ? "DistantBetaNether.properties" : "DistantBeta.properties");
            if (f.exists()) {
                FileInputStream in = new FileInputStream(f);
                try { p.load(in); } finally { in.close(); }
            }
        } catch (Throwable t) { DBLog.log("[DistantBeta] could not read the settings file: " + t); }
        return p;
    }

    private static void loadConfig() {
        try {
            File base = Minecraft.b();
            File dir = new File(base, "config");
            if (!dir.exists()) dir.mkdirs();
            Properties p = readConfig(false);
            enableLogging = Boolean.parseBoolean(p.getProperty("enableLogging", "true").trim());
            enableConsoleLogging = Boolean.parseBoolean(p.getProperty("enableConsoleLogging", "false").trim());
            DBLog.init(new File(dir, "DistantBeta" + File.separator + "logs"), enableLogging, enableConsoleLogging);
            DBLog.log("[DistantBeta] java " + System.getProperty("java.version") + ", " + System.getProperty("os.name") + ", " + Runtime.getRuntime().availableProcessors() + " threads");
            configure(p, null, dir);
            Properties gp = new Properties();
            File gf = new File(dir, "DistantBetaGui.properties");
            if (gf.exists()) { FileInputStream in = new FileInputStream(gf); try { gp.load(in); } finally { in.close(); } }
            parseGui(gp);
            java.io.FileWriter gw = new java.io.FileWriter(gf);
            try { gw.write(guiText()); } finally { gw.close(); }
            activeDim = 0;
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] config problem, using defaults: " + t);
            if (!DBLog.isReady()) { try { DBLog.init(new File(Minecraft.b(), "config" + File.separator + "DistantBeta" + File.separator + "logs"), true, false); } catch (Throwable t2) { } }
        }
    }

    /**
     * The settings screens' Done & Apply: p is DistantBeta.properties and np DistantBetaNether.properties as edited. Both files are rewritten (normalised, like at start-up) and the
     * settings take effect; restart = the distant terrain is rebuilt (some settings are only read when it is built).
     */
    static boolean applyDraft(Properties p, Properties np, boolean restart) { return applyDraft(p, np, restart, false); }

    /** Counts the rebuilds the settings screens ask for (the tests look at it). */
    static int restarts;

    /** quiet = no log line (the screens log the live changes themselves). False = the settings could not be applied. */
    static boolean applyDraft(Properties p, Properties np, boolean restart, boolean quiet) {
        try {
            if (restart) { stopManager(); restarts++; }
            File dir = new File(Minecraft.b(), "config");
            if (!dir.exists()) dir.mkdirs();
            configure(p, np, dir);
            final Cfg cur = activeDim == -1 ? cfgNether : cfgOver;          // the dimension being drawn keeps its own settings in the static fields
            if (cur != null) cur.apply();
            if (!quiet) DBLog.log("[DistantBeta] settings applied from the settings screens" + (restart ? " (the distant terrain is rebuilt)" : ""));
            return true;
        } catch (Throwable t) {
            DBLog.log("[DistantBeta] could not apply the settings: " + t);
            return false;
        }
    }

    /** Reads the settings of p (and the Nether's np; null = read DistantBetaNether.properties) into the static fields and writes both files. */
    private static void configure(Properties p, Properties np, File dir) throws Exception {
        parseGlobal(p);
        parseDim(p, false);
        enableLogging = Boolean.parseBoolean(p.getProperty("enableLogging", "true").trim());
        enableConsoleLogging = Boolean.parseBoolean(p.getProperty("enableConsoleLogging", "false").trim());
        gpuRender = Boolean.parseBoolean(p.getProperty("gpuRender", "true").trim());
        animateWater = Boolean.parseBoolean(p.getProperty("animateWater", "true").trim());
        animateLava = Boolean.parseBoolean(p.getProperty("animateLava", "true").trim());
        animateFire = Boolean.parseBoolean(p.getProperty("animateFire", "true").trim());
        animatePortal = Boolean.parseBoolean(p.getProperty("animatePortal", "true").trim());
        waterTransparency = Boolean.parseBoolean(p.getProperty("waterTransparency", "true").trim());
        iceTransparency = Boolean.parseBoolean(p.getProperty("iceTransparency", "true").trim());
        meshThreadsText = parseThreads(p.getProperty("meshThreads", "full").trim());
        cloudDepthAccurate = !"simple".equalsIgnoreCase(p.getProperty("cloudDepth", "accurate").trim());
        cloudRadius = Integer.parseInt(p.getProperty("cloudRadius", "0").trim()); cloudRadius = cloudRadius <= 0 ? 0 : clamp(cloudRadius, 16, 128);        // chunks; 0 = automatic (DBClouds)
        try { cloudHeight = clamp(Integer.parseInt(p.getProperty("cloudHeight", "0").trim()), 0, 150); } catch (NumberFormatException e) { cloudHeight = 0; }
        enableNether = Boolean.parseBoolean(p.getProperty("enableNether", "true").trim());
        DBNet.serverChunks = Boolean.parseBoolean(p.getProperty("serverChunks", "true").trim());
        DBChunk.PRUNE_Y = clamp(Integer.parseInt(p.getProperty("cacheHiddenDepth", "48").trim()), 0, 48);
        texCacheDir = new File(dir, "DistantBeta" + File.separator + "texcache");
        // always (re)write so that new options appear in older config files
        {
            java.io.FileWriter w = new java.io.FileWriter(new File(dir, "DistantBeta.properties"));
            try {
                w.write(settingsText(false, true));
            } finally { w.close(); }
        }
        cfgOver = Cfg.capture();
        if (enableNether) {
            if (np == null) np = readConfig(true);
            parseDim(np, true);
            java.io.FileWriter w = new java.io.FileWriter(new File(dir, "DistantBetaNether.properties"));
            try {
                w.write(settingsText(true, false));
            } finally { w.close(); }
            cfgNether = Cfg.capture();
            cfgOver.apply();                                   // the overworld is what is drawn until the game says otherwise
        } else {
            cfgNether = null;
        }
    }

    private static java.lang.reflect.Field fBrightness;
    private static boolean brightnessChecked;

    /** OptiFine's brightness setting (0..1) from the game's settings; 0 when OptiFine is not there. */
    private static float readBrightness(Minecraft mc) {
        try {
            if (!brightnessChecked) {
                brightnessChecked = true;
                try { fBrightness = mc.z.getClass().getField("ofBrightness"); } catch (Throwable t) { fBrightness = null; }
                DBLog.log("[DistantBeta] " + (fBrightness != null ? "OptiFine brightness setting found: distant terrain follows it" : "no OptiFine brightness setting (vanilla light)"));
            }
            if (fBrightness == null) return 0f;
            final float b = fBrightness.getFloat(mc.z);
            return b > 0f ? (b > 1f ? 1f : b) : 0f;
        } catch (Throwable t) { fBrightness = null; return 0f; }
    }

    /** Picks the settings of the dimension the game is in. False = nothing to draw there (an unknown dimension, or the Nether while it is off). */
    private static boolean selectDimension() {
        Minecraft mc = ModLoader.getMinecraftInstance();
        if (mc == null || mc.f == null) return false;
        final xa prov = mc.f.t;
        final int dim = prov instanceof rh ? 0 : (prov instanceof wd ? -1 : 99);
        if (dim == 99 || (dim == -1 && cfgNether == null) || cfgOver == null) { if (mgr != null) stopManager(); return false; }
        if (dim != activeDim) {
            stopManager();                                          // the other dimension's tiles and worker go
            (dim == 0 ? cfgOver : cfgNether).apply();
            activeDim = dim;
            activeNether = dim == -1;
            DBLog.log("[DistantBeta] drawing the " + (activeNether ? "Nether" : "Overworld") + " (radius " + radius + ", enabled=" + enabled + ")");
        }
        if (radius <= 0) { if (mgr != null) stopManager(); return false; }       // radius=0: no distant terrain in this dimension (no worker, no tiles)
        return true;
    }

    private static void copyTree(File from, File to) throws java.io.IOException {
        if (from.isDirectory()) {
            to.mkdirs();
            File[] fs = from.listFiles();
            if (fs != null) for (File f : fs) copyTree(f, new File(to, f.getName()));
        } else {
            java.io.InputStream in = new FileInputStream(from);
            java.io.OutputStream out = new java.io.FileOutputStream(to);
            try { byte[] b = new byte[65536]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n); } finally { in.close(); out.close(); }
        }
    }

    /** meshThreads: half, full or a number (0 = half, too many = all). Sets meshThreads; returns the text to write back. */
    private static String parseThreads(String v) {
        final int avail = Math.max(1, Runtime.getRuntime().availableProcessors());
        final int half = Math.max(1, avail / 2);
        String text = "full";
        int n = avail;
        if (v.equalsIgnoreCase("half")) { text = "half"; n = half; }
        else if (!v.equalsIgnoreCase("full")) {
            try {
                final int k = Integer.parseInt(v);
                text = String.valueOf(Math.max(0, Math.min(k, avail)));
                n = k <= 0 ? half : Math.min(k, avail);
            } catch (NumberFormatException e) { /* unknown text: the default */ }
        }
        meshThreads = n;
        return text;
    }

    static int clamp(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

    static void stopManager() {
        if (mgr != null) { mgr.stop = true; mgr = null; }
        tiles.clear();
    }

    /** Called from DBEffects between the opaque and translucent passes. GL state is the world's. */
    static void renderLods(float partial) {
        coverEnd = 0f;                                   // render sets it again when the LOD fog covers the game's terrain
        if (failed) return;
        try {
            if (!selectDimension() || !enabled) return;
            render(partial);
        } catch (Throwable t) {
            failed = true;
            DBLog.log("[DistantBeta] render error, LODs disabled for this session:");
            DBLog.trace(t);
        }
    }

    // ---- view frustum: the four side planes (left, right, bottom, top) in camera-relative space, normalised: a*x + b*y + c*z + d >= 0 is inside
    private static final float[] fr = new float[16];
    private static boolean frustumOk;
    private static int drawnNow, culledNow, cullLogs;
    private static long lastCullLog;

    private static void computeFrustum() {
        frustumOk = false;
        try {
            final float[] mv = new float[16], pr = new float[16];
            buf.clear(); GL11.glGetFloat(2982, buf); for (int i = 0; i < 16; i++) mv[i] = buf.get(i);
            buf.clear(); GL11.glGetFloat(2983, buf); for (int i = 0; i < 16; i++) pr[i] = buf.get(i);
            final float[] r = new float[16];                       // rows of projection x modelview: r[row * 4 + col]
            for (int row = 0; row < 4; row++)
                for (int col = 0; col < 4; col++) {
                    float v = 0;
                    for (int k = 0; k < 4; k++) v += pr[k * 4 + row] * mv[col * 4 + k];     // (column-major) P(row,k) * M(k,col)
                    r[row * 4 + col] = v;
                }
            for (int p = 0; p < 4; p++) {
                final int axis = p >> 1;                            // 0: x (left, right), 1: y (bottom, top)
                final float sg = (p & 1) == 0 ? 1f : -1f;
                float a = r[12] + sg * r[axis * 4], b = r[13] + sg * r[axis * 4 + 1], c = r[14] + sg * r[axis * 4 + 2], d = r[15] + sg * r[axis * 4 + 3];
                float len = (float) Math.sqrt(a * a + b * b + c * c);
                if (!(len > 1e-6f) || Float.isNaN(len) || Float.isInfinite(len)) return;
                fr[p * 4] = a / len; fr[p * 4 + 1] = b / len; fr[p * 4 + 2] = c / len; fr[p * 4 + 3] = d / len;
            }
            frustumOk = true;
        } catch (Throwable t) { frustumOk = false; }
    }

    /** Is any part of the tile's box inside the view? Directions from the camera survive the squeeze, so the raw positions can be tested. */
    private static boolean visible(DBTile t, double camX, double camY, double camZ) {
        final float x0 = (float) (t.ox + t.bx0 - camX), x1 = (float) (t.ox + t.bx1 - camX);
        final float y0 = (float) (t.by0 - camY), y1 = (float) (t.by1 - camY);
        final float z0 = (float) (t.oz + t.bz0 - camZ), z1 = (float) (t.oz + t.bz1 - camZ);
        for (int p = 0; p < 16; p += 4) {
            final float a = fr[p], b = fr[p + 1], c = fr[p + 2];
            if (a * (a > 0 ? x1 : x0) + b * (b > 0 ? y1 : y0) + c * (c > 0 ? z1 : z0) + fr[p + 3] < -3f) return false;
        }
        return true;
    }

    private static boolean transWarned;
    private static final java.util.ArrayList<DBTile> transList = new java.util.ArrayList<DBTile>();
    private static final java.util.Comparator<DBTile> FAR_FIRST = new java.util.Comparator<DBTile>() {
        public int compare(DBTile a, DBTile b) { return a.sortD < b.sortD ? 1 : (a.sortD > b.sortD ? -1 : 0); }
    };

    /** The tiles that have translucent water / ice, farthest first (the order they have to be blended in). */
    private static java.util.ArrayList<DBTile> transTiles(double camX, double camZ) {
        transList.clear();
        for (DBTile t : tiles.tiles()) {
            if (!t.hasTrans) continue;
            final double dx = t.ox + DBTile.SIZE * 0.5 - camX, dz = t.oz + DBTile.SIZE * 0.5 - camZ;
            t.sortD = dx * dx + dz * dz;
            transList.add(t);
        }
        java.util.Collections.sort(transList, FAR_FIRST);
        return transList;
    }

    /** The opacity the translucent water (trans = 1) or ice (2) is drawn with: what the game's own water / ice measured (DBTextures). */
    static float transAlpha(int trans) {
        final DBTextures t = tex;
        final float a = t == null ? 0.6f : (trans == 1 ? t.waterA : t.iceA);
        return a < 0.05f ? 0.05f : (a > 1f ? 1f : a);
    }

    /**
     * Draws the normal (trans = 0, glowPass = false), the additive (trans = 0, glowPass = true) batches of the tiles in list, or the translucent water (trans = 1) or ice (trans = 2) ones (the caller
     * has set the blend; the tiles come far to near, water is drawn before ice: the ice lies above the water).
     */
    private static void drawTiles(double camX, double camY, double camZ, boolean texReady, boolean glowPass, int trans, java.util.List<DBTile> list, DBTile.Sq sq, boolean gpu) {
        int bound = -2, boundTier = -1;
        boolean alpha = false, texOn = false;
        final boolean cull = frustumCulling && frustumOk;
        GL11.glDisable(3553);
        GL11.glDisable(3008);
        if (gpu) { DBGpu.useTex(false); DBGpu.liquid(false); DBGpu.anim(null); DBGpu.paint(0); }
        boolean liqOn = false, halfOn = false, realOn = false, cullOn = false;
        int paintMode = 0;
        DBAnim.A animOn = null;
        if (gpu && trans != 0) DBGpu.alpha(texReady ? 1f : transAlpha(trans));          // textured: the opacity is the texture's own (per pixel); flat colours: the measured mean
        for (DBTile t : list) {
            boolean any = false;
            for (int b = 0; b < t.nb; b++) if (t.trans(b) == trans && t.bGlow[b] == glowPass) { any = true; break; }
            if (!any) continue;
            if (cull && !visible(t, camX, camY, camZ)) { if (!glowPass && trans == 0) culledNow++; continue; }
            if (!glowPass && trans == 0) drawnNow++;
            GL11.glPushMatrix();
            GL11.glTranslated(t.ox - camX, -camY, t.oz - camZ);
            if (gpu) {
                org.lwjgl.opengl.GL15.glBindBuffer(34962, t.vbo);
                GL11.glVertexPointer(3, 5126, 0, 0L);
                GL11.glColorPointer(4, 5121, 0, (long) t.count * 20);
                if (texReady) GL11.glTexCoordPointer(2, 5126, 0, (long) t.count * 12);
                DBGpu.tile(t, sq, camX, camY, camZ);
                if (trans != 0) DBGpu.built(t);
            } else {
                GL11.glVertexPointer(3, 0, t.pos);
                GL11.glColorPointer(4, true, 0, t.col);
                if (texReady) GL11.glTexCoordPointer(2, 0, t.uv);
            }
            for (int b = 0; b < t.nb; b++) {
                if (t.bGlow[b] != glowPass || t.trans(b) != trans) continue;
                int type = t.bType[b];
                if (trans == 0) {                                // glass: the game culls its back faces (the mesh winds them counter-clockwise seen from outside), so only the near faces of a block or a group of blocks show
                    final boolean want = type == DBTextures.GLASS;
                    if (want != cullOn) {
                        cullOn = want;
                        if (want) { GL11.glEnable(2884); GL11.glFrontFace(2305); GL11.glCullFace(1029); } else GL11.glDisable(2884);
                    }
                }
                if (type >= 0 && texReady) {
                    if (!texOn) { GL11.glEnable(3553); texOn = true; if (gpu) DBGpu.useTex(true); }
                    final int want = trans != 0 ? -10 - (type == DBTextures.WATER ? 0 : 1) : type;       // translucent water / ice: the game's own tile (colour and opacity per pixel), whatever the tier
                    final int wantTier = trans != 0 ? 0 : t.bTier[b];
                    if (want != bound || wantTier != boundTier) {
                        GL11.glBindTexture(3553, trans != 0 ? tex.glIdT(type == DBTextures.WATER ? 0 : 1) : tex.glId(type, t.bTier[b]));
                        bound = want; boundTier = wantTier;
                    }
                    boolean cut = DBTextures.cut(type);
                    if (cut != alpha) {
                        if (cut) { GL11.glEnable(3008); GL11.glAlphaFunc(516, 0.5f); } else GL11.glDisable(3008);
                        alpha = cut;
                    }
                } else {
                    if (texOn) { GL11.glDisable(3553); texOn = false; if (gpu) DBGpu.useTex(false); }
                    if (alpha) { GL11.glDisable(3008); alpha = false; }
                }
                final boolean half = trans == 0 && type == DBTextures.ICE;              // the opaque ice's mesh holds half of its colour (DBManager.tintFor): drawn with the colour doubled (translucent water and ice hold none of theirs: the texture does)
                if (gpu) {                                   // ring water / ice is nudged slightly forward in depth: the game's own translucent water then fails the depth test on those pixels (no z-fight, no double tint)
                    boolean lq = type == DBTextures.WATER || type == DBTextures.ICE;
                    if (lq != liqOn) { liqOn = lq; DBGpu.liquid(lq); }
                    final int pm = type == DBTextures.PAINT ? 1 : type == DBTextures.SIGN ? 2 : 0;         // the painting sheet / sign boards: the game's own range is applied to them in the ring
                    if (pm != paintMode) { paintMode = pm; DBGpu.paint(pm); }
                    final DBAnim.A an = texOn ? DBAnim.forType(type) : null;         // animated water, lava, fire or portal
                    final boolean real = trans != 0 && texOn;                         // translucent, textured: the tile's own colour and opacity
                    if (an != animOn || half != halfOn || real != realOn) {
                        animOn = an; halfOn = half; realOn = real;
                        if (real) DBGpu.animTrans(an); else { DBGpu.anim(an, half); if (half) DBGpu.halved(); }
                    }
                } else if (half != halfOn) { halfOn = half; DBGpu.scaleStage(half); }
                GL11.glDrawArrays(7, t.bStart[b], t.bCount[b]);
            }
            GL11.glPopMatrix();
        }
        if (cullOn) GL11.glDisable(2884);
        if (gpu && trans != 0) DBGpu.alpha(1f);
        if (gpu && paintMode != 0) DBGpu.paint(0);
        if (gpu && (animOn != null || halfOn || realOn)) DBGpu.anim(null);
        else if (!gpu && halfOn) DBGpu.scaleStage(false);
    }

    /** For the offline tests: 1 / 0 = pretend the game's graphics setting is fancy / fast, -1 = read it. */
    static int fancyOverride = -1;

    /** The game's Graphics setting: fancy draws its water and ice twice (a depth-only pass first), so that only the nearest translucent surface of each pixel is blended. */
    private static boolean fancyGraphics() {
        if (fancyOverride >= 0) return fancyOverride == 1;
        try { return ModLoader.getMinecraftInstance().z.j; } catch (Throwable t) { return true; }
    }

    /**
     * The block light of the translucent water (trans = 1) or ice (2): right after the colour pass of that kind, so that the ice above the water is blended over the water's light, the batches of
     * the additive family are drawn over what is there, weighted by the opacity of the surface they light (SRC_ALPHA, ONE: the texture's own alpha, per pixel). Same depth state as the colour pass:
     * only the nearest layer of every pixel passes. The fog fades to black, like the additive pass of the opaque terrain.
     */
    private static void transGlow(int trans, double camX, double camY, double camZ, boolean texReady, java.util.ArrayList<DBTile> tl, DBTile.Sq sq) {
        if (!blockLight) return;
        boolean any = false;
        for (DBTile t : tl) { for (int b = 0; b < t.nb && !any; b++) any = t.trans(b) == trans && t.bGlow[b]; if (any) break; }
        if (!any) return;
        GL11.glBlendFunc(770, 1);
        DBGpu.glowPass(passBright, activeNether);
        if (passFogOn) { buf.clear(); buf.put(0f).put(0f).put(0f).put(1f); buf.flip(); GL11.glFog(2918, buf); }
        drawTiles(camX, camY, camZ, texReady, true, trans, tl, sq, true);
        if (passFogOn) { buf.clear(); buf.put(passFr).put(passFg).put(passFb).put(1f); buf.flip(); GL11.glFog(2918, buf); }
        DBGpu.normalPass(passBright);
        GL11.glBlendFunc(770, 771);
    }

    private static float passBright = 1f, passFr, passFg, passFb;      // what this frame's passes need (set by render before translucentPasses): the daylight (ambient) level, the fog colour and whether the fog is on
    private static boolean passFogOn;

    /**
     * Translucent water and ice (waterTransparency / iceTransparency), the high detail radius only: over the opaque terrain, blended, far to near, the water before the ice that lies above it.
     * Like the game: with fancy graphics a depth-only pass comes first and then the colour pass, with culling off, draws only what is nearest at each pixel (an ice block's side below the water
     * line, or the water under a sheet of ice, never shows through the surface in front of it); with fast graphics the back faces are culled instead (the meshes of these faces are wound
     * counter-clockwise seen from outside). Inside the game's render area the game draws its own water and ice wherever it has built a section (DBGpu.built).
     */
    private static void translucentPasses(double camX, double camY, double camZ, boolean texReady, DBTile.Sq sq) {
        final java.util.ArrayList<DBTile> tl = transTiles(camX, camZ);
        if (tl.isEmpty()) return;
        final boolean fancy = fancyGraphics();
        GL11.glEnable(3042);
        GL11.glBlendFunc(770, 771);
        GL11.glDepthFunc(515);                                       // the game's: equal depth passes (the colour pass finds the depth the first pass wrote)
        DBGpu.translucent(true);
        if (fancy) {
            GL11.glColorMask(false, false, false, false);
            GL11.glDepthMask(true);
            drawTiles(camX, camY, camZ, texReady, false, 1, tl, sq, true);
            drawTiles(camX, camY, camZ, texReady, false, 2, tl, sq, true);
            GL11.glColorMask(true, true, true, true);
            GL11.glDepthMask(false);
        } else {
            GL11.glDepthMask(false);
            GL11.glEnable(2884);
            GL11.glFrontFace(2305);
            GL11.glCullFace(1029);
        }
        drawTiles(camX, camY, camZ, texReady, false, 1, tl, sq, true);          // the water first, the ice lies above it
        transGlow(1, camX, camY, camZ, texReady, tl, sq);
        drawTiles(camX, camY, camZ, texReady, false, 2, tl, sq, true);
        transGlow(2, camX, camY, camZ, texReady, tl, sq);
        DBGpu.translucent(false);
        if (!fancy) GL11.glDisable(2884);
        GL11.glDepthMask(true);
        GL11.glDisable(3042);
    }

    private static void render(float partial) {
        Minecraft mc = ModLoader.getMinecraftInstance();
        fd world = mc.f;
        ls player = mc.i;
        if (world == null || player == null) return;

        // fog mode: GL_EXP means we are under water / lava -> skip
        buf.clear(); GL11.glGetFloat(2917, buf);
        if ((int) buf.get(0) == 2048) return;

        // Recover far plane from the live projection matrix (vanilla: far = 2 * renderDistance)
        buf.clear(); GL11.glGetFloat(2983, buf);
        float m10 = buf.get(10), m14 = buf.get(14);
        float far = DBFarPlane.vanilla(m10, m14);                // the game's own far plane (the real one may have been raised by the far plane patch)
        if (!(far > 8.0f) || far > 5000f) return;
        float vr = far * 0.5f;

        if (!gpuChecked) {
            gpuChecked = true;
            DBTile.gpu = gpuRender && DBGpu.init();
        }
        if (mgr == null || mgr.world != world) {
            DBNet.Session ses = null;
            if (world instanceof mm) {                  // multiplayer: wait for the server's answer (a server without server_DistantBeta never answers: no cache)
                ses = DBNet.session(world, world.t instanceof wd ? -1 : 0);
                if (ses == null) return;
            }
            stopManager();
            DBManager.loadPackMaps(mc);
            mgr = new DBManager(world, ses);
            if (changesNetherGeneration(ses == null, mgr.nether)) DBNetherSeed.install(world, mgr.seedValue());
            mgr.start();
        }
        if (tex == null) {                      // the texture cache also provides flat colours, so it is always built
            tex = new DBTextures();
            File td = texCacheDir != null ? texCacheDir : (mgr.cacheDir() != null ? new File(mgr.cacheDir(), "textures") : null);   // shared by all worlds (it is keyed by the texture pack)
            try {   // first run with the shared cache: reuse the one this world already built
                File old = mgr.cacheDir() != null ? new File(mgr.cacheDir(), "textures") : null;
                if (td != null && old != null && old.isDirectory() && !td.exists()) copyTree(old, td);
            } catch (Throwable t) { DBLog.log("[DistantBeta] could not move the old texture cache: " + t); }
            tex.begin(mc, td);
        }
        if (tex != null) tex.upload();
        mgr.setView(player.aM, player.aN, player.aO, vr);
        if (world instanceof mm) DBNet.pump(DBNet.session(world, world.t instanceof wd ? -1 : 0));
        // the block area the game's own chunk renderers cover: the distant terrain starts exactly at its edge
        boolean haveWin = false;
        try {
            if (!winBroken) {
                if (fMinX == null) {
                    fMinX = n.class.getDeclaredField("B"); fMinZ = n.class.getDeclaredField("D");
                    fMaxX = n.class.getDeclaredField("E"); fMaxZ = n.class.getDeclaredField("G");
                    fMinX.setAccessible(true); fMinZ.setAccessible(true); fMaxX.setAccessible(true); fMaxZ.setAccessible(true);
                }
                int x0 = fMinX.getInt(mc.g), z0 = fMinZ.getInt(mc.g), x1 = fMaxX.getInt(mc.g) + 16, z1 = fMaxZ.getInt(mc.g) + 16;   // max = origin of the last renderer
                if (x0 != Integer.MAX_VALUE && x0 < x1 && z0 < z1 && x1 - x0 <= 2048 && z1 - z0 <= 2048) {
                    mgr.setWindow(x0, z0, x1, z1);
                    haveWin = true;
                    if (winLogs < 6 && (x0 != logX0 || z0 != logZ0)) {
                        winLogs++; logX0 = x0; logZ0 = z0;
                        DBLog.log("[DistantBeta] game render area x " + x0 + ".." + x1 + ", z " + z0 + ".." + z1
                            + " (" + ((x1 - x0) >> 4) + " chunks wide); player at " + (int) player.aM + ", " + (int) player.aO + "; far plane " + (int) far);
                    }
                }
            }
        } catch (Throwable t) {
            winBroken = true;
            DBLog.log("[DistantBeta] cannot read the game's render area, assuming the vanilla render distance: " + t);
        }
        if (!haveWin) mgr.clearWindow();
        mgr.captureLive(3);
        if (DBTile.gpu && textures) DBAnim.update(mc, animateWater, animateLava, animateFire, animatePortal); else DBAnim.stopAll();
        if (DBTile.gpu) { try { DBGpu.atlas = mc.p.b("/terrain.png"); } catch (Throwable t) { DBGpu.atlas = 0; } }
        tiles.apply(mgr);                       // tiles the worker has finished since the last frame
        if (DBTile.gpu) { while (GL11.glGetError() != 0) { } tiles.upload(4L << 20); }
        if (tiles.isEmpty()) return;
        final DBTile.Sq sq = mgr.squeezeParams(player.aM, player.aO);

        buf.clear(); GL11.glGetFloat(2918, buf);
        float fr = buf.get(0), fg = buf.get(1), fb = buf.get(2);

        // daylight brightness, vanilla light curve
        int sub = world.a(partial);
        float l = 15 - sub; if (l < 0) l = 0; if (l > 15) l = 15;
        float f = 1.0f - l / 15.0f;
        final float ofBright = readBrightness(mc);              // OptiFine's brightness setting, 0 without OptiFine
        float bright = (1.0f - f) / (f * 3.0f * (1.0f - ofBright) + 1.0f) * 0.95f + 0.05f;   // sky light at this time of day, through the game's light table (brightness included)
        DBGpu.setBrightness(ofBright, activeNether);
        if (activeNether) bright = netherAmbient + 0.15f * ofBright;   // no sun in the Nether: a constant ambient level (OptiFine raises the game's by 0.15 x brightness); light sources are added on top

        GL11.glPushAttrib(0xFFFFF);
        GL11.glPushClientAttrib(2);
        // measure the live (animated) water / ice tiles; the attrib push above restores the texture binding
        if (tex != null && tex.uploaded) tex.sampleLive(mc);
        GL11.glDisable(3553);  // texture 2D
        GL11.glDisable(3008);  // alpha test
        GL11.glDisable(3042);  // blend
        GL11.glDisable(2884);  // cull face
        GL11.glEnable(2929);   // depth test
        GL11.glDepthFunc(515);
        GL11.glDepthMask(true);

        boolean fogOn;
        int fogMetric = 0;                         // what the shader's fog coordinate measures (DBGpu uFogM): the real horizontal distance, unless the fog has to match the game's own
        String fogWhat = "LOD fog";
        if (!removeVanillaFog) {
            // the game keeps its fog and it covers the distant terrain too: the same state (on or off, start, end, colour) and the same way of measuring as for the game's own terrain
            final boolean gameFog = GL11.glIsEnabled(2912);
            buf.clear(); GL11.glGetFloat(2915, buf); final float gs = buf.get(0);
            buf.clear(); GL11.glGetFloat(2916, buf); final float ge = buf.get(0);
            fogOn = gameFog && ge > gs;
            fogS = gs; fogE = ge;
            fogMetric = gameFogMetric();
            fogWhat = "the game's fog on the distant terrain";
        } else if (lodFogOff()) {
            fogOn = false;
        } else {
            fogOn = true;
            final float fogEndAt = DBTile.gpu ? (float) radius : sq.fogEnd;   // GPU path: the shader fogs by the real horizontal distance; the CPU path fogs squeezed positions
            fogS = fogStartAt(vr, fogEndAt); fogE = fogEndAt;
            if (coversGameTerrain(vr, fogE)) {     // fogStart below 1: the game's terrain gets this fog too (DBFog.enable, next frame), measured the way the game measures
                coverStart = fogS; coverEnd = fogE;
                fogMetric = gameFogMetric();
                fogWhat = "LOD fog, on the game's terrain too";
            }
        }
        if (!fogOn) {
            GL11.glDisable(2912);
        } else {
            GL11.glEnable(2912);   // fog
            GL11.glFogi(2917, 9729);
            GL11.glFogf(2915, fogS);
            GL11.glFogf(2916, fogE);
            if ((fogS != fogLogS || fogE != fogLogE) && fogLogs < 20) {
                fogLogS = fogS; fogLogE = fogE; fogLogs++;
                DBLog.log("[DistantBeta] " + fogWhat + ": starts at " + fogS + " blocks (removeVanillaFog=" + removeVanillaFog + ", fogStart " + fogStart + " x " + vr + ", half the game's far plane), ends at " + fogE);
            }
            buf.clear(); buf.put(fr).put(fg).put(fb).put(1f); buf.flip();
            GL11.glFog(2918, buf);
        }

        GL11.glDisable(16384); GL11.glDisable(16385);
        final boolean gpu = DBTile.gpu;
        if (!gpu && (waterTransparency || iceTransparency) && !transWarned) {
            transWarned = true;
            DBLog.log("[DistantBeta] Water Transparency / Ice Transparency need the GPU render (gpuRender=true and OpenGL 2.0): the distant water and ice stay opaque");
        }
        if (gpu) {
            GL11.glDisable(2896);                  // the vertex shader multiplies the colour by the brightness
        } else {
            GL11.glEnable(2896);   // lighting: no lights, ambient only => colour * brightness
            buf.clear(); buf.put(bright).put(bright).put(bright).put(1f); buf.flip();
            GL11.glLightModel(2899, buf);
            GL11.glEnable(2903);
            GL11.glColorMaterial(1032, 5634);
        }

        GL11.glEnableClientState(32884);
        GL11.glEnableClientState(32886);
        // Beta's world pass leaves the camera POSITION out of the modelview matrix, so translate by it.
        double camX = player.bl + (player.aM - player.bl) * partial;
        double camY = player.bm + (player.aN - player.bm) * partial;
        double camZ = player.bn + (player.aO - player.bn) * partial;
        DBClouds.setLod(sq, camX, camY, camZ);
        final boolean ring = gpu && DBGpu.ringReady && ringChunks > 0 && DBGpu.copyDepth();
        if (gpu) DBGpu.begin(sq, bright, ring, fogOn, fogS, fogE, fogMetric); else tiles.update(camX, camY, camZ, sq, squeezeFrames);
        boolean texReady = tex != null && tex.uploaded;
        if (texReady) GL11.glEnableClientState(32888);
        if (frustumCulling) computeFrustum();
        drawnNow = 0; culledNow = 0;
        drawTiles(camX, camY, camZ, texReady, false, 0, tiles.tiles(), sq, gpu);
        if (cullLogs < 8) {
            final long nowMs = System.currentTimeMillis();
            if (nowMs - lastCullLog > 8000) {
                lastCullLog = nowMs; cullLogs++;
                DBLog.log("[DistantBeta] tiles drawn " + drawnNow + ", culled " + culledNow + (frustumCulling ? (frustumOk ? "" : " (view planes unavailable: culling off)") : " (frustumCulling=false)"));
            }
        }
        GL11.glDisable(3008);
        if (gpu && texReady && tiles.hasTrans) {
            if (ring) DBBuilt.update(mc.g); else DBBuilt.ok = false;
            passBright = bright; passFogOn = fogOn; passFr = fr; passFg = fg; passFb = fb;
            translucentPasses(camX, camY, camZ, texReady, sq);
        }
        // block light: added on top of the daylight shading. GPU path: wherever it is brighter than the sky light of that spot (the game takes the brighter of the two), so the lights of
        // rooms, caves and shade count by day as well. CPU path (no per-vertex sky light): faded in as it gets dark
        float glow = 1.0f - bright;
        if (blockLight && tiles.hasGlow && (gpu || glow > 0.03f)) {
            GL11.glEnable(3042);
            GL11.glBlendFunc(1, 1);
            GL11.glDepthMask(false);
            if (gpu) DBGpu.glowPass(bright, activeNether);
            else { buf.clear(); buf.put(glow).put(glow).put(glow).put(1f); buf.flip(); GL11.glLightModel(2899, buf); }
            if (fogOn) {
                buf.clear(); buf.put(0f).put(0f).put(0f).put(1f); buf.flip();
                GL11.glFog(2918, buf);                   // additive pass fades to black, not to the sky colour
            }
            drawTiles(camX, camY, camZ, texReady, true, 0, tiles.tiles(), sq, gpu);
        }
        if (gpu) {
            DBGpu.end();
            if (gpuFrames < 5) {                   // the first frames decide: any GL error means the GPU path does not work here
                gpuFrames++;
                int err = GL11.glGetError();
                if (err != 0) {
                    DBLog.log("[DistantBeta] GL error " + err + " on the GPU path, switching to the CPU path");
                    DBGpu.off();
                    stopManager();
                }
            }
        }
        GL11.glDisableClientState(32884);
        GL11.glDisableClientState(32886);
        GL11.glDisableClientState(32888);

        GL11.glPopClientAttrib();
        GL11.glPopAttrib();
    }
}
