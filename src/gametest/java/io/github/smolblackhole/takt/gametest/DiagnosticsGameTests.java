package io.github.smolblackhole.takt.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.smolblackhole.takt.diagnostics.TaktCommandRegistry;
import io.github.smolblackhole.takt.diagnostics.TickSampler;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;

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
                    sampleTemplateLoads(helper, sampler, dispatcher, operator);
                });
    }

    private static void sampleTemplateLoads(
            GameTestHelper helper,
            TickSampler sampler,
            CommandDispatcher<CommandSourceStack> dispatcher,
            CommandSourceStack operator) {
        var old = Identifier.fromNamespaceAndPath("takt_gametest", "old_template_sample");
        var current = Identifier.fromNamespaceAndPath("takt_gametest", "current_template_sample");
        int version = SharedConstants.getCurrentVersion().dataVersion().version();
        Path oldFile = writeTemplate(operator, old, version - 1);
        Path currentFile = writeTemplate(operator, current, version);
        var manager = operator.getServer().getStructureTemplateManager();
        manager.remove(old);
        manager.remove(current);

        helper.assertValueEqual(
                run(dispatcher, operator, "takt sample start 12 templates"),
                1,
                "Enable template counters for this sample");
        helper.runAfterDelay(
                3,
                () -> {
                    var first = manager.getOrCreate(old);
                    helper.assertTrue(
                            first == manager.getOrCreate(old),
                            "Cache hit returns the same template");
                    manager.remove(old);
                    helper.assertTrue(
                            first != manager.getOrCreate(old),
                            "Explicit removal reloads the template");
                    manager.getOrCreate(current);
                    run(dispatcher, operator, "takt sample stop");
                    helper.runAfterDelay(
                            2,
                            () -> {
                                var report = sampler.report().templates();
                                var oldCounts =
                                        report.templates().stream()
                                                .filter(entry -> entry.id().equals(old))
                                                .findFirst()
                                                .orElseThrow();
                                var currentCounts =
                                        report.templates().stream()
                                                .filter(entry -> entry.id().equals(current))
                                                .findFirst()
                                                .orElseThrow();
                                helper.assertValueEqual(
                                        oldCounts.loads(),
                                        2L,
                                        "Count loads but skip the cache hit");
                                helper.assertValueEqual(
                                        oldCounts.conversions(),
                                        2L,
                                        "Count both old-format conversions");
                                helper.assertValueEqual(
                                        currentCounts.loads(), 1L, "Count the current-format load");
                                helper.assertValueEqual(
                                        currentCounts.conversions(),
                                        0L,
                                        "Current format avoids conversion");
                                helper.assertValueEqual(
                                        report.removals(), 1L, "Record the explicit eviction");
                                helper.assertValueEqual(
                                        run(dispatcher, operator, "takt sample templates"),
                                        1,
                                        "Read per-template counts");
                                manager.remove(old);
                                manager.getOrCreate(old);
                                helper.assertValueEqual(
                                        oldCounts.loads(),
                                        2L,
                                        "Completed reports ignore later loads");
                                deleteTemplates(oldFile, currentFile);
                                helper.succeed();
                            });
                });
    }

    private static Path writeTemplate(CommandSourceStack source, Identifier id, int version) {
        var resource = StructureTemplateManager.WORLD_STRUCTURE_LISTER.idToFile(id);
        var file =
                source.getServer()
                        .getWorldPath(LevelResource.GENERATED_DIR)
                        .resolve(resource.getNamespace())
                        .resolve(resource.getPath());
        var tag = new StructureTemplate().save(new CompoundTag());
        tag.putInt("DataVersion", version);
        try {
            Files.createDirectories(file.getParent());
            NbtIo.writeCompressed(tag, file);
            return file;
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static void deleteTemplates(Path old, Path current) {
        try {
            Files.delete(old);
            Files.delete(current);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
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
