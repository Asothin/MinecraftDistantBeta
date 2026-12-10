# Minecraft Distant Beta
Minecraft Beta 1.7.3 ModLoader single player and server mod that extends the render distance greatly at a lower cost to performance.

## Disclaimer
This mod was made with Claude Sonnet 5.5.

This mod contains a setting called 'Nether Populate', which when set to 'Seeded' or 'Exact', slightly modifies how terrain generates in the Nether to allow glowstone, mushroom, fire, and lava fall positions to match when you actually generate them. This setting is TURNED OFF BY DEFAULT, and will only apply when you press 'Done & Apply'. (Does not affect server terrain generation).

This mod stores cache files inside of your world in a folder called DistantBetaCache to improve distant terrain load times. The cache from servers running the mod is stored in the '.minecraft\config\DistantBeta\servercache\\'. While the cache files are compressed, this still leads to slightly larger world sizes. The cache can be disabled in the mod's settings, and the folders can be safely deleted at any point.
## Preview
_A preview of terrain generated at a Radius of 128 chunks._
<img width="2560" height="1369" alt="2026-12-10_19 58 25" src="https://github.com/user-attachments/assets/d3575c75-a82e-4f5e-8768-4f5703926738" />
<img width="2560" height="1369" alt="2026-12-10_20 00 39" src="https://github.com/user-attachments/assets/086cb903-b83e-49ef-b30f-cbd9b3f789f1" />

## Installation
### Single player:
If the server does not have the mod, distant terrain still renders. But any changes to builds are only stored in memory for terrain you have visited, and will disappear on the next distant terrain reload.

**Requires** Risugami's [ModLoader](https://mcarchive.net/mods/modloader?gvsn=b1.7.3) and [ModLoaderMP](https://mcarchive.net/mods/modloadermp?gvsn=b1.7.3) to be installed.
1. Both "ModLoader" and "ModLoaderMP 1.7.3 Unofficial v2" must be installed on the client (even if you are not playing on a server).
2. Download "DistantBeta.zip".
3. Place the "DistantBeta-b1.7.3.jar" inside of the .minecraft\mods\ folder.
4. From the PATCH folder, choose the "DistantBetaRender.jar" file that matches your setup. If you are not using OptiFine, use the "-Vanilla.jar". If you are using OptiFine, make sure to choose the file that matches your version of OptiFine (only HD_G, and HD_S_G are supported). NOTE: IF DistantBeta IS DISABLED, YOU MUST DISABLE THE PATCH; the game will not launch without it.
5. Using your launcher of choice (MultiMC recommended), add the patch to the Minecraft.jar AFTER OptiFine (and BetaTweaks if you are using it).
6. Allocate at least 4GB of RAM to the game.
7. Done.

### Multiplayer:
NOTE: The mod sends compressed chunk data directly to the client. This may cause lag, especially with more players. You can configure how much data is sent in the config on the server.

**Requires** Risugami's [ModLoader](https://mcarchive.net/mods/modloader?gvsn=b1.7.3) and [ModLoaderMP](https://mcarchive.net/mods/modloadermp?gvsn=b1.7.3).
1. Both "ModLoader" and "ModLoaderMP 1.7.3 Unofficial v2" must be installed on the client.
2. Install "ModLoaderMp 1.7.3 Unofficial **Server** v2" on the server (extract the ModLoader's .zip contents into the minecraft_server.jar).
3. Download "server_DistantBeta-b1.7.3.jar".
4. Place the jar in the [server]\mods\ folder.
5. Single player DistantBeta mod is required to see the distant terrain.
6. Done.

## Features
- The mod generates a second layer of distant terrain beyond the render distance. How the terrain generates is fully customizable, from the quality and size of distant meshes, to animations and transparency.
- Any builds you have made are automatically loaded, and do not need you to load them with the mod enabled to render.
- While this depends on your hardware you can expect to increase your render distance by 16-64 chunks, at a considerably cheaper cost to regular terrain generation. Higher values increase distant terrain load times and lower framerate considerably (those values are more intended for screenshot taking).
- Allows you to customize fog and cloud settings, and disable the far plane that normally hides the terrain at high altitudes.
- Renders signs and paintings inside of the real terrain on the Normal and Far render distance, where it normally disappears.

THIS IS NOT a Distant Horizons port. It's not designed to increase the render distance by hundreds of chunks. It is meant as a lighter extension of the current render distance (no real terrain is generated in the distant terrain). The mod is still quite resource intensive to allow highly detailed functionality.
## Config
All settings can be found in-game in the 'Video Settings->Distant Beta' menu; or if you are using OptiFine, inside of 'Video Settings->Other->Distant Beta'. All changes are saved to 'DistantBeta.properties' and 'DistantBetaNether.properties', stored in the '.minecraft\config\\' folder (deleting these files restores the defaults).

Each setting has a hover-over text that displays after a short delay, explaining what each setting does, and its effect on performance.

The mod has an Extreme Distant Terrain toggle, that allows a render distance of up to 256 chunks. This is a very resource intensive setting, which requires up to 8GB of RAM, and can take upwards of 20 minutes to render the entire terrain. It is not recommended for regular play.

**WARNING**: Enabling 'Seeded' or 'Exact' setting in 'Nether Populate' slightly modifies how the Nether terrain is generated. Further information on button hover. This setting has no affect on terrain generated on a server regardless of the setting.

### Disabling the button & keybind functionality
The button can be disabled, and a keybind functionality can be enabled in the 'DistantBetaGui.properties' file, found in the '.minecraft\config\\' folder.
### Server config
You can find 'DistantBetaServer.properties' inside of the config folder on the server. Inside you can configure if the server should stream distant terrain to players, the maximum distance the server will stream data to, how many chunks of data are sent per second. Note that even if distantChunkStreaming is set to false, your client will still receive and save terrain within the server's view-distance (not your client's render distance; even if your render distance is set to tiny, you will still receive all chunks within the server's view-distance radius). If you don't want to store any terrain data disbale the Cache in your client.

If you are experiencing lag on the server consider reducing the streamChunksPerSecond, or setting distantChunkStreaming to false. Even if distant chunk streaming is disabled the client still saves any build it loads locally. This means any build you load with the mod on will be visible in the distant terrain.
## Recommended Game Settings
- Graphics: Fancy (fast graphics may cause visual bugs in the ice and water; use OptiFine if you want to change individual settings).
- Render Distance: Far or Normal (lower distances are supported, but may contain visual artefacts).
### OptiFine Settings
- World->Chunk Updates: 5 (more chunk updates per frame, reduces chance of pop in)
- Details->Clear Water: OFF (distant terrain does not support clear water; may lead to water shade to be cached incorrectly)
## FAQ
### There are holes in my distant terrain.
Try cycling your render distance, or turn the mod OFF and ON in the settings. If that doesn't help, you can try removing the DistantBetaCache folder inside of your world to let the generator create a fresh Cache.
### The terrain is loading very slowly.
This is normal. The first time you generate distant terrain in an area the mod may take some time to reach the maximum Radius. Previously revealed terrain is stored in the Cache (provided it is enabled), and will load much quicker. For a radius of 128 chunks a wait time of 5 minutes is expected. If you preffer faster load times reducing the Radius is the most effective way to do that (it takes roughly 4-5x less time to generate a radius of 64 compared to 128).
### My frame rate is very low & the terrain is very jittery
This usually happens if the mod fails to use the GPU, or GPU Render is set to OFF. The game uses the CPU as a fallback for rendering graphics leading to considerably lower frame rates. You can check if this is the case by opening the log.txt in ".minecraft\config\DistantBeta\logs\\". If the log contains "squeezing on the CPU" the mod is using the CPU; "GPU squeeze enabled", indicates the GPU is working correctly, and the low frame rate is likely a limitation of your PC.
### A gap keeps popping in between my render distance and the distant terrain when I move to a new chunk
This usually occurs when the real terrain generator can not keep up with the distant terrain generator. Here are a few things that can help:
- Lowering the render distance from Far to Normal (or lower).
- Increasing Boundary Smoothing.
- Lowering the Radius.
- Turning off water and ice transparency (if you are only seeing pop-in in the water/ice).
## Compatibility
- Compatible with [OptiFine_HD_G](https://mcarchive.net/mods/optifine?gvsn=b1.7.3), and (RECOMMENDED)[OptiFine_HD_S_G](https://optifine.net/adloadx?f=beta_OptiFine_1.7.3_HD_S_G.zip) for beta 1.7.3.
- Compatible with BetaTweaks 1.2.2
- Compatible with my other mod that increases build height [HeightsBeta](https://github.com/Asothin/MinecraftHeightsBeta).
- Compatible with any texture pack up to 64x64 resolution (128x128 textures and higher are not compatible with distant terrain).
- Not tested with mods that add new blocks.
- Likely not compatible with any shader mod.
## Limitations
- At far distances glass becomes opaque. This can be mitigated by increasing the High Detail Radius, with Exact Textures enabled.
- Lava fall locations aren't always exact, as the direction they fall may be affected by which chunk generates first.
## Attributions
The OptiFine patch was made with the use of: [OptiFine Jitter Patch](https://www.reddit.com/r/GoldenAgeMinecraft/comments/11y8872/optifine_hd_g_long_distance_jittery_patch_v2/). Due to how jar mods are handled, this mod requires the jitter fix to be packaged together with it as they modify the same class files. The jitter fix has been modified with the use of AI during packaging.
