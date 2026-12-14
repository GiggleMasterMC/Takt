package io.github.smolblackhole.takt.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.smolblackhole.takt.diagnostics.TaktCommandRegistry;
import io.github.smolblackhole.takt.diagnostics.TickSampler;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.permissions.PermissionSet;

public final class DiagnosticsGameTests {
    @GameTest
    public void preservesCommandOwnershipAndPermissions(GameTestHelper helper) {
        var commands = new TaktCommandRegistry();
        commands.add("takt", context -> Commands.literal("status").executes(call -> 1));
        commands.add("probe_one", context -> Commands.literal("ping").executes(call -> 11));
        commands.add("probe_one", context -> Commands.literal("ping").executes(call -> 12));
        commands.add(
                "broken_probe",
                context -> {
                    throw new IllegalStateException("Test command factory failure");
                });
        commands.add("probe_two", context -> Commands.literal("ping").executes(call -> 21));

        var dispatcher = new CommandDispatcher<CommandSourceStack>();
        var server = helper.getLevel().getServer();
        commands.register(dispatcher, Commands.createValidationContext(server.registryAccess()));
        var operator =
                server.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS);
        var unprivileged = operator.withPermission(PermissionSet.NO_PERMISSIONS);

        helper.assertValueEqual(run(dispatcher, operator, "takt status"), 1, "Built-in command");
        helper.assertValueEqual(
                run(dispatcher, operator, "takt extensions probe_one ping"),
                11,
                "The first contributor keeps the literal");
        helper.assertValueEqual(
                run(dispatcher, operator, "takt extensions probe_two ping"),
                21,
                "Another mod can reuse the literal after an unrelated factory failure");
        helper.assertTrue(
                dispatcher
                        .parse("takt extensions probe_one ping", unprivileged)
                        .getContext()
                        .getNodes()
                        .isEmpty(),
                "The root excludes a source without operator permission");
        helper.succeed();
    }

    @GameTest
    public void measuresCompletedTicksAndStopsAtABoundary(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var dispatcher = server.getCommands().getDispatcher();
        var operator =
                server.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS);
        if (!(server instanceof TickSampler.Source source)) {
            helper.assertTrue(
                    dispatcher.parse("takt sample status", operator).getContext().getNodes().size()
                            == 1,
                    "The diagnostics option hides the sampler command");
            helper.succeed();
            return;
        }

        var sampler = source.takt$tickSampler();
        int fixedTicks = 2;
        helper.assertValueEqual(
                run(dispatcher, operator, "takt sample start " + fixedTicks),
                1,
                "Start a fixed sample");
        helper.assertValueEqual(sampler.progress().recorded(), 0, "Skip the command tick");
        helper.assertValueEqual(
                run(dispatcher, operator, "takt sample start 3"),
                0,
                "Reject an overlapping sample");

        // Wait one tick to arm, two to sample and one to observe the completed result
        helper.runAfterDelay(
                fixedTicks + 2,
                () -> {
                    var report = sampler.report();
                    helper.assertTrue(report != null, "The bounded sample completes");
                    helper.assertValueEqual(
                            report.ticks(), fixedTicks, "Exactly the requested ticks");
                    helper.assertTrue(
                            report.meanNanos() > 0
                                    && report.p95Nanos() <= report.p99Nanos()
                                    && report.p99Nanos() <= report.maxNanos(),
                            "Tick durations and percentiles are valid");

                    run(dispatcher, operator, "takt sample start 20");
                    run(dispatcher, operator, "takt sample stop");
                    helper.assertTrue(sampler.progress() == null, "Stop cancels an empty window");
                    helper.assertValueEqual(
                            sampler.report(), report, "Cancel keeps the preceding result");

                    run(dispatcher, operator, "takt sample start 20");
                    helper.runAfterDelay(
                            3, () -> stopAtNextTick(helper, sampler, dispatcher, operator));
                });
    }

    private static void stopAtNextTick(
            GameTestHelper helper,
            TickSampler sampler,
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack operator) {
        int recorded = sampler.progress().recorded();
        helper.assertTrue(recorded > 0, "The larger window has recorded ticks");
        run(dispatcher, operator, "takt sample stop");
        helper.assertTrue(sampler.progress().finishing(), "Stop waits for the next boundary");
        helper.runAfterDelay(
                2,
                () -> {
                    helper.assertTrue(sampler.progress() == null, "The requested stop completes");
                    helper.assertValueEqual(
                            sampler.report().ticks(), recorded + 1, "Finish on a completed tick");
                    helper.succeed();
                });
    }

    private static int run(
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack source,
            String command) {
        try {
            return dispatcher.execute(command, source);
        } catch (CommandSyntaxException failure) {
            throw new IllegalStateException("Could not run test command " + command, failure);
        }
    }
}
