package io.github.smolblackhole.takt.config;

import io.github.smolblackhole.takt.features.tnt.ExplosionHooks;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

public final class TaktMixinPlugin implements IMixinConfigPlugin {

    private List<String> mixins;

    @Override
    public void onLoad(String mixinPackage) {
        mixins = TaktConfig.get().mixinsIn(mixinPackage);
    }

    @Override
    public List<String> getMixins() {
        return mixins;
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public void preApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {}

    @Override
    public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
        if (targetClassName.equals("net.minecraft.world.level.ServerExplosion")) {
            ExplosionHooks.link(targetClass, mixinClassName);
        }
    }
}
