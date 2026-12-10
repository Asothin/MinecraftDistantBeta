DistantBetaRender+OptiFineDistanceFix-<version>.jar : jar mod with replacement classes dk, n, px for ONE OptiFine version, plus betatweaks/EntityRendererProxyFOV.class
  -HD_S_G.jar for OptiFine_1.7.3_HD_S_G,  -HD_G.jar for OptiFine_1.7.3_HD_G.  Use the one that matches the installed OptiFine (add it AFTER OptiFine, and after BetaTweaks if that is installed).
  (dk = WorldRenderer, n = RenderGlobal, px = EntityRenderer; n and px also carry the DistantBeta cloud patch (n: cloud range, and cloudHeight added to the height of the clouds before OptiFine adds its own
  cloud height setting), the fog patch, the far plane patch, the sky patch and the fog colour patch).
  The two versions differ in dk (HD_S_G compiles a chunk in dk.updateRenderer(long) with smooth chunk updates, HD_G in dk.a()), n and Config; px is the same.

OptiFineFarFix.java : patches OptiFine's dk (patchRenderer: finds the chunk compile in whichever method it is) and n (patchGlobal) with ASM (org.objectweb.asm, not included).
DBCloudPatcher.java : the cloud / fog / far plane patch of n and px, and of the copy of px in BetaTweaks 1.2.2.
Combine.java        : usage: Combine dk.class(OptiFine) n.class(cloud patched) px.class(cloud patched) out.jar
Build (same steps for either OptiFine):
       java DBCloudPatcher --extract OptiFine.jar cloud.jar ; unzip dk.class from OptiFine.jar and n.class, px.class from cloud.jar ; Combine as above ;
       java DBCloudPatcher --also out.jar <BetaTweaks zip> betatweaks/EntityRendererProxyFOV.class
BetaTweaks: the copy is not used when BetaTweaks is not installed. With BetaTweaks keep this jar BELOW (after) the BetaTweaks jar mod.
