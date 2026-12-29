package io.github.smolblackhole.takt.features.tnt;

import java.util.List;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

// The plugin runs before Minecraft classes can load. Only inspect the code between the two loop
// boundaries
public final class ExplosionHooks {
    private static final String MIXINS = "io.github.smolblackhole.takt.features.tnt.mixins.";
    private static final List<String> TARGETS =
            List.of(
                    "hasNext",
                    "next",
                    "ignoreExplosion",
                    "distanceToSqr",
                    "sqrt",
                    "position",
                    "getEyePosition",
                    "subtract",
                    "normalize",
                    "shouldDamageEntity",
                    "getKnockbackMultiplier",
                    "getSeenPercent",
                    "doTeamsAllowDamage",
                    "getEntityDamageAmount",
                    "hurtServer",
                    "getAttributeValue",
                    "scale",
                    "pushFromExplosion",
                    "is",
                    "getEntity",
                    "setOwner",
                    "isSpectator",
                    "isCreative",
                    "getAbilities",
                    "put",
                    "onExplosionHit");
    private static final List<String> BLOCKS =
            List.of("hasNext", "next", "getBlockState", "onExplosionHit", "iterator");
    private static final List<String> RAYS =
            List.of(
                    "sqrt",
                    "nextFloat",
                    "containing",
                    "getBlockState",
                    "getFluidState",
                    "isInWorldBounds",
                    "getBlockExplosionResistance",
                    "isPresent",
                    "get",
                    "floatValue",
                    "shouldBlockExplode",
                    "add",
                    "<init>");

    private ExplosionHooks() {}

    public static void link(ClassNode owner, String mixin) {
        switch (mixin) {
            case MIXINS + "ExplosionVisibilityMixin" ->
                    linkLoop(owner, "hurtEntities", "takt$linkedHits", TARGETS);
            case MIXINS + "ExplosionDropsMixin" ->
                    linkLoop(owner, "interactWithBlocks", "takt$linkedBlocks", BLOCKS);
            case MIXINS + "ExplosionRaysMixin" ->
                    linkLoop(owner, "calculateExplodedPositions", "takt$linkedRays", RAYS);
        }
    }

    private static void linkLoop(
            ClassNode owner, String method, String flag, List<String> expected) {
        var loop = find(owner, method);
        var gate = find(owner, flag);
        if (loop == null || gate == null || hasDeferredWrapper(owner)) return;

        MethodInsnNode push = null;
        MethodInsnNode hit = null;
        int index = -1;
        for (var instruction : loop.instructions) {
            if (!(instruction instanceof MethodInsnNode call)) continue;
            if (index < 0) {
                if (expected == RAYS
                        ? call.owner.equals("java/util/HashSet") && call.name.equals("<init>")
                        : call.owner.equals("java/util/List") && call.name.equals("iterator"))
                    index = 0;
                continue;
            }
            String name = call.name;
            if (call.owner.equals(owner.name)) {
                if (name.endsWith("$takt$processTargets")
                        || name.endsWith("$takt$shouldDamageTarget")
                        || name.endsWith("$takt$processBlocks")
                        || name.endsWith("$takt$traceRays")) continue;
                if (name.endsWith("$takt$mirrorHit")) name = "hurtServer";
                else if (name.endsWith("$takt$mirrorPush")) name = "pushFromExplosion";
                else if (name.endsWith("$takt$mirrorBlock")) name = "onExplosionHit";
                else if (name.contains("$takt$mirror")) continue;
                else if (name.endsWith("$takt$checkVisibility")) name = "getSeenPercent";
                else if (name.endsWith("$carpet$setVelocityAndUpdateLogging")) {
                    push = call;
                    name = "pushFromExplosion";
                } else if (name.endsWith("$carpet$onEntityHit")) {
                    hit = call;
                    name = "onExplosionHit";
                }
            }
            if (!expected.get(index).equals(name)) return;
            if (++index == expected.size()) {
                if (expected == TARGETS) {
                    var next = instruction.getNext();
                    while (next != null && next.getOpcode() < 0) next = next.getNext();
                    if (next == null || next.getOpcode() != Opcodes.GOTO) return;
                }
                if (push != null && !bind(find(owner, "takt$push"), push)) return;
                if (hit != null && !bind(find(owner, "takt$hit"), hit)) return;
                if (hit != null) linkOutcome(owner, hit);
                enable(gate);
                return;
            }
        }
    }

    // MixinExtras can finish wrapping an operation after postApply. Only Takt's own paired probes
    // and its fallback handlers are also represented in the replacement loops
    private static boolean hasDeferredWrapper(ClassNode owner) {
        for (var method : owner.methods) {
            String name = method.name;
            if ((name.startsWith("wrapOperation$") || name.startsWith("wrapWithCondition$"))
                    && !name.contains("$takt$mirror")
                    && !name.endsWith("$takt$checkVisibility")
                    && !name.endsWith("$takt$mergeCandidates")) return true;
        }
        return false;
    }

    private static void enable(MethodNode gate) {
        gate.instructions.clear();
        gate.localVariables = null;
        gate.instructions.add(new InsnNode(Opcodes.ICONST_1));
        gate.instructions.add(new InsnNode(Opcodes.IRETURN));
    }

    private static MethodNode find(ClassNode owner, String name) {
        for (var method : owner.methods) {
            if (method.name.equals(name)) return method;
        }
        return null;
    }

    // Only expose the list if Carpet's installed hit handler reads it on this explosion
    private static void linkOutcome(ClassNode owner, MethodInsnNode hit) {
        var getter = find(owner, "takt$carpetOutcome");
        var handler = find(owner, hit.name);
        if (getter == null || handler == null || !getter.desc.equals("()Ljava/util/List;")) return;
        for (var instruction : handler.instructions) {
            if (instruction instanceof FieldInsnNode field
                    && field.getOpcode() == Opcodes.GETFIELD
                    && field.owner.equals(owner.name)
                    && field.name.equals("affectedEntities")
                    && field.desc.equals("Ljava/util/List;")) {
                getter.instructions.clear();
                getter.localVariables = null;
                getter.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                getter.instructions.add(field.clone(null));
                getter.instructions.add(new InsnNode(Opcodes.ARETURN));
                return;
            }
        }
    }

    // Invoke Carpet's actual redirects on the original explosion, including its logger and result
    // list
    private static boolean bind(MethodNode bridge, MethodInsnNode handler) {
        if (bridge == null
                || !bridge.desc.equals(handler.desc)
                || handler.getOpcode() != Opcodes.INVOKEVIRTUAL) return false;
        bridge.instructions.clear();
        bridge.localVariables = null;
        for (int slot = 0; slot < 3; slot++)
            bridge.instructions.add(new VarInsnNode(Opcodes.ALOAD, slot));
        bridge.instructions.add(handler.clone(null));
        bridge.instructions.add(new InsnNode(Opcodes.RETURN));
        bridge.maxStack = 3;
        return true;
    }
}
