/**
 * Replaces the vanilla particle renderer (Minecraft.j). EntityRenderer calls b(Entity,float)
 * right after the opaque terrain + entities have been drawn and before water/clouds/hand, so the
 * depth buffer still holds the real world: a perfect point to draw distant terrain.
 */
public class DBEffects extends dn {
    public DBEffects(fd world, ji renderEngine) {
        super(world, renderEngine);
    }

    public void b(sn viewer, float partial) {
        super.b(viewer, partial);
        mod_DistantBeta.renderLods(partial);
    }
}
