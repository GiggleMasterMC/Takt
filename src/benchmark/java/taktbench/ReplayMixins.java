package taktbench;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Load only the hooks that belong to this replay */
public final class ReplayMixins implements IMixinConfigPlugin {
    private String scope;

    @Override
    public void onLoad(String mixinPackage) {
        scope = mixinPackage;
    }

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        String scenario = System.getProperty("taktbench.replay", "");
        return switch (scope) {
            case "taktbench.pistons.mixin" ->
                    mixin.endsWith(".PistonTraceMixin")
                            ? scenario.equals("pistons")
                            : Boolean.getBoolean("taktbench.pistonFarm");
            case "taktbench.tnt.mixin" -> scenario.equals("tnt");
            case "taktbench.entities.mixin" -> scenario.equals("tracking");
            case "taktbench.players.mixin" ->
                    scenario.equals("inventory") || scenario.equals("save-phase");
            default -> throw new IllegalStateException(scope);
        };
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> other) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {}

    @Override
    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {}
}
