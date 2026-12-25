package io.github.smolblackhole.takt.rules.netherfarm.mixins;

import io.github.smolblackhole.takt.config.TaktConfig;
import io.github.smolblackhole.takt.rules.netherfarm.FarmSettings;
import io.github.smolblackhole.takt.rules.netherfarm.FarmSpawns;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin implements FarmSpawns.Source {
    @Unique private FarmSpawns takt$farms;

    @Override
    public FarmSpawns takt$farmSpawns() {
        if (takt$farms == null) {
            var level = (ServerLevel) (Object) this;
            var settings = TaktConfig.get().settings(FarmSettings.class);
            takt$farms = new FarmSpawns(settings, level.dimension());
        }
        return takt$farms;
    }
}
