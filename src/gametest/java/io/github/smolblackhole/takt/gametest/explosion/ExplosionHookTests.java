package io.github.smolblackhole.takt.gametest.explosion;

import io.github.smolblackhole.takt.features.tnt.ExplosionHooks;
import java.io.IOException;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.ServerExplosion;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class ExplosionHookTests {
    private static final String MIXINS = "io.github.smolblackhole.takt.features.tnt.mixins.";

    @GameTest
    public void leaveForeignCallbacksInTheInstalledLoop(GameTestHelper test) throws IOException {
        checkLoop(
                test, "ExplosionVisibilityMixin", "hurtEntities", "takt$linkedHits", "hurtServer");
        checkLoop(
                test,
                "ExplosionDropsMixin",
                "interactWithBlocks",
                "takt$linkedBlocks",
                "onExplosionHit");
        checkLoop(
                test,
                "ExplosionRaysMixin",
                "calculateExplodedPositions",
                "takt$linkedRays",
                "shouldBlockExplode");
        test.succeed();
    }

    private static void checkLoop(
            GameTestHelper test, String mixin, String name, String flag, String callback)
            throws IOException {
        // Transform a private copy of the vanilla bytecode. The loaded server class stays untouched
        var owner = new ClassNode();
        try (var bytes = ServerExplosion.class.getResourceAsStream("ServerExplosion.class")) {
            new ClassReader(bytes).accept(owner, ClassReader.SKIP_DEBUG);
        }
        var gate = new MethodNode(Opcodes.ACC_PRIVATE, flag, "()Z", null, null);
        gate.instructions.add(new InsnNode(Opcodes.ICONST_0));
        gate.instructions.add(new InsnNode(Opcodes.IRETURN));
        owner.methods.add(gate);
        var loop =
                owner.methods.stream()
                        .filter(method -> method.name.equals(name))
                        .findFirst()
                        .orElseThrow();
        for (var instruction : loop.instructions) {
            if (!(instruction instanceof MethodInsnNode call) || !call.name.equals(callback))
                continue;
            var extra =
                    new MethodInsnNode(
                            Opcodes.INVOKESTATIC, "other/Mod", "beforeHit", "()V", false);
            loop.instructions.insertBefore(call, extra);
            ExplosionHooks.link(owner, MIXINS + mixin);
            test.assertValueEqual(
                    gate.instructions.getFirst().getOpcode(),
                    Opcodes.ICONST_0,
                    name + " with hook");
            loop.instructions.remove(extra);
            ExplosionHooks.link(owner, MIXINS + mixin);
            test.assertValueEqual(
                    gate.instructions.getFirst().getOpcode(), Opcodes.ICONST_1, name + " clean");
            return;
        }
        test.fail("Missing original callback " + callback);
    }
}
