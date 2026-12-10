DistantBetaRender-Vanilla.jar : patched n.class (RenderGlobal) and px.class (EntityRenderer) for the VANILLA Beta 1.7.3 client, used as a jar mod.
Makes the cloud range follow DistantBeta's cloudRadius, adds DistantBeta's cloudHeight to the height of the clouds (the WorldProvider.getCloudHeight call of both cloud methods goes through DBClouds.height), routes the fog enable through DBFog, and routes the projection's far plane through DBFarPlane
(disableFarPlane, farPlaneDistanceModifier, farPlaneFloor) and the sky check (renderDistance < 2) through DBFarPlane.renderDistance (renderSkyAtAllDistances: sky, sun, moon and stars at Short and Tiny), and the two reads of the render distance that make the fog colour and the fog darkening depend on it through DBFarPlane.fogDistance (skyFogEnd=far: the sky blend of Far at every render distance). Needs DistantBeta.jar installed as well.
Also contains betatweaks/EntityRendererProxyFOV.class (BetaTweaks v1.2.2 copies the camera and world render code of px, so it needs the same patch).
It is not used when BetaTweaks is not installed. With BetaTweaks, keep this jar BELOW (after) the BetaTweaks jar mod so it wins.
Rebuild:  javac DBCloudPatcher.java
          java DBCloudPatcher --extract <vanilla minecraft.jar> DistantBetaRender-Vanilla.jar
          java DBCloudPatcher --also DistantBetaRender-Vanilla.jar <BetaTweaks zip> betatweaks/EntityRendererProxyFOV.class
(--no-fog leaves out the removeVanillaFog patch, --no-proxy-clouds leaves the cloud call of the BetaTweaks class alone)
An older DistantBetaRender jar is brought up to date with:  java DBCloudPatcher <jar>   (it adds what is missing; the jar is changed in place, a .bak copy is kept)
