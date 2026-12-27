package taktbench.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import taktbench.ProbeMixin;

@ProbeMixin("tracking")
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public interface TrackerAccessor {
    @Accessor("entity")
    Entity taktbench$entity();
}
