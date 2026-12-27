package io.github.smolblackhole.takt.features.pistonmovement.mixins;

import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockEventData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(ServerLevel.class)
public interface PendingEventsAccessor {
    @Accessor("blockEvents")
    ObjectLinkedOpenHashSet<BlockEventData> takt$blockEvents();
}
