package io.github.smolblackhole.takt.gametest;

import com.mojang.brigadier.CommandDispatcher;
import io.github.smolblackhole.takt.api.TaktExtension;
import io.github.smolblackhole.takt.commands.TaktCommandRegistry;
import io.github.smolblackhole.takt.features.diagnostics.TemplateLoadSample;
import io.github.smolblackhole.takt.features.diagnostics.TickSampler;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;

public final class DiagnosticsGameTests {
    private static boolean failedProviderCalled;
    private static boolean statusRead;
    private static boolean sampleContextRead;

    public static final class FailingExtension implements TaktExtension {
        @Override
        public void register(Registration registration) {
            registration.command(ctx -> Commands.literal("partial").executes(call -> 1));
            registration.status(server -> leakedContribution());
            registration.sampleContext(server -> leakedContribution());
            throw new IllegalStateException("Expected test extension registration failure");
        }

        private static Component leakedContribution() {
            failedProviderCalled = true;
            return Component.literal("Partial contribution");
        }
    }

    public static final class WorkingExtension implements TaktExtension {
        @Override
        public void register(Registration registration) {
            registration.command(ctx -> Commands.literal("ready").executes(call -> 1));
            registration.status(
                    server -> {
                        statusRead = true;
                        return Component.literal("Test status");
                    });
            registration.sampleContext(
                    server -> {
                        sampleContextRead = true;
                        return Component.literal("Test sample context");
                    });
        }
    }

    @GameTest
    public void discardsFailedExtensionAndIncludesLaterProviders(GameTestHelper helper) {
        failedProviderCalled = false;
        statusRead = false;
        sampleContextRead = false;
        var server = helper.getLevel().getServer();
        var live = TestCommands.live(server);
        var root = live.dispatcher().getRoot().getChild("takt");
        var namespace = root.getChild("extensions").getChild("takt_gametest");
        helper.assertTrue(namespace.getChild("partial") == null, "Discard partial command");
        helper.assertValueEqual(
                live.run("takt extensions takt_gametest ready"), 1, "Register the next extension");
        live.run("takt status");
        helper.assertTrue(statusRead, "Read the later status provider");
        if (server instanceof TickSampler.Source) {
            live.run("takt sample status");
            helper.assertTrue(sampleContextRead, "Read the later sample provider");
        }
        helper.assertTrue(!failedProviderCalled, "Discard partial status and sample providers");
        helper.succeed();
    }

    @GameTest
    public void preservesCommandOwnershipAndPermissions(GameTestHelper helper) {
        var commands = new TaktCommandRegistry();
        commands.add("takt", context -> Commands.literal("status").executes(call -> 1));
        commands.add("takt", context -> Commands.literal("status").executes(call -> 2));
        commands.add("takt", context -> Commands.literal("extensions").executes(call -> 3));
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
        var context = Commands.createValidationContext(server.registryAccess());
        commands.register(dispatcher, context);
        var isolated = new TestCommands(server, dispatcher);
        var unprivileged = isolated.operator().withPermission(PermissionSet.NO_PERMISSIONS);

        var extensions = dispatcher.getRoot().getChild("takt").getChild("extensions");
        helper.assertTrue(extensions.getCommand() == null, "Reserve the extensions namespace");
        helper.assertTrue(extensions.getChild("broken_probe") == null, "Skip failed factories");
        helper.assertValueEqual(isolated.run("takt status"), 1, "Keep the first built-in command");
        helper.assertValueEqual(
                isolated.run("takt extensions probe_one ping"),
                11,
                "The first contributor keeps the literal");
        helper.assertValueEqual(
                isolated.run("takt extensions probe_two ping"),
                21,
                "Another mod can reuse the literal after an unrelated factory failure");
        helper.assertTrue(
                dispatcher
                        .parse("takt extensions probe_one ping", unprivileged)
                        .getContext()
                        .getNodes()
                        .isEmpty(),
                "The root excludes a source without operator permission");

        var occupied = new CommandDispatcher<CommandSourceStack>();
        var original = occupied.register(Commands.literal("takt").executes(call -> 42));
        commands.register(occupied, context);
        helper.assertTrue(original.getChildren().isEmpty(), "Never merge into a foreign root");
        helper.assertValueEqual(
                new TestCommands(server, occupied).run("takt"), 42, "Keep the original command");
        helper.succeed();
    }

    @GameTest
    public void measuresCompletedTicksAndStopsAtABoundary(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        var commands = TestCommands.live(server);
        if (!(server instanceof TickSampler.Source source)) {
            var root = commands.dispatcher().getRoot().getChild("takt");
            helper.assertTrue(
                    root.getChild("sample") == null, "Diagnostics removes the sampler command");
            helper.succeed();
            return;
        }

        new Sampling(helper, commands, source.takt$tickSampler()).run();
    }

    private static final class Sampling {
        private static final int FIXED_TICKS = 2;
        private static final Identifier OLD =
                Identifier.fromNamespaceAndPath("takt_gametest", "old_template_sample");
        private static final Identifier CURRENT =
                Identifier.fromNamespaceAndPath("takt_gametest", "current_template_sample");

        private final GameTestHelper test;
        private final TestCommands commands;
        private final TickSampler sampler;
        private final MinecraftServer server;
        private final StructureTemplateManager templates;
        private final int version = SharedConstants.getCurrentVersion().dataVersion().version();
        private int recorded;

        Sampling(GameTestHelper test, TestCommands commands, TickSampler sampler) {
            this.test = test;
            this.commands = commands;
            this.sampler = sampler;
            server = test.getLevel().getServer();
            templates = server.getStructureTemplateManager();
        }

        void run() {
            startFixedSample();
            test.startSequence()
                    .thenExecuteAfter(FIXED_TICKS + 2, this::checkFixedSample)
                    .thenExecute(this::cancelEmptySample)
                    .thenExecute(() -> commands.run("takt sample start 20"))
                    .thenExecuteAfter(3, this::requestStop)
                    .thenExecuteAfter(2, this::checkStop)
                    .thenExecute(this::startTemplateSample)
                    .thenExecuteAfter(3, this::loadTemplates)
                    .thenExecuteAfter(2, this::checkTemplateReport)
                    .thenSucceed();
        }

        private void startFixedSample() {
            test.assertValueEqual(
                    commands.run("takt sample start " + FIXED_TICKS), 1, "Start a fixed sample");
            test.assertValueEqual(sampler.progress().recorded(), 0, "Skip the command tick");
            test.assertValueEqual(
                    commands.run("takt sample start 3"), 0, "Reject an overlapping sample");
        }

        private void checkFixedSample() {
            var report = sampler.report();
            test.assertTrue(report != null, "The bounded sample completes");
            test.assertValueEqual(commands.run("takt sample templates"), 0, "No template counters");
            var invalid =
                    commands.dispatcher().parse("takt sample templates 0", commands.operator());
            test.assertTrue(invalid.getReader().canRead(), "Reject page zero during parsing");
            test.assertValueEqual(report.ticks(), FIXED_TICKS, "Exactly the requested ticks");
            test.assertTrue(
                    report.meanNanos() > 0
                            && report.p95Nanos() <= report.p99Nanos()
                            && report.p99Nanos() <= report.maxNanos(),
                    "Tick durations and percentiles are valid");
        }

        private void cancelEmptySample() {
            var previous = sampler.report();
            commands.run("takt sample start 20");
            commands.run("takt sample stop");
            test.assertTrue(sampler.progress() == null, "Stop cancels an empty window");
            test.assertValueEqual(sampler.report(), previous, "Cancel keeps the preceding result");
        }

        private void requestStop() {
            var progress = sampler.progress();
            test.assertTrue(progress != null, "Sample is running");
            recorded = progress.recorded();
            test.assertTrue(recorded > 0, "The larger window has recorded ticks");
            commands.run("takt sample stop");
            test.assertTrue(sampler.progress().finishing(), "Stop waits for the next boundary");
        }

        private void checkStop() {
            test.assertTrue(sampler.progress() == null, "The requested stop completes");
            test.assertValueEqual(
                    sampler.report().ticks(), recorded + 1, "Finish on a completed tick");
        }

        private void startTemplateSample() {
            templates.remove(OLD);
            templates.remove(CURRENT);
            test.assertValueEqual(
                    commands.run("takt sample start 12 templates"),
                    1,
                    "Enable template counters for this sample");
        }

        private void loadTemplates() {
            try (var files = new TemplateFiles(server)) {
                files.write(OLD, version - 1);
                files.write(CURRENT, version);
                var first = templates.getOrCreate(OLD);
                test.assertTrue(
                        first == templates.getOrCreate(OLD), "Cache hit returns the same template");
                templates.remove(OLD);
                test.assertTrue(
                        first != templates.getOrCreate(OLD),
                        "Explicit removal reloads the template");
                templates.getOrCreate(CURRENT);
            } catch (RuntimeException failure) {
                sampler.cancel();
                templates.remove(OLD);
                templates.remove(CURRENT);
                throw failure;
            }
            commands.run("takt sample stop");
        }

        private void checkTemplateReport() {
            try {
                var report = sampler.report().templates();
                test.assertTrue(report != null, "Template counts are available");
                var old = counts(report, OLD);
                var current = counts(report, CURRENT);
                test.assertValueEqual(old.loads(), 2L, "Count loads but skip the cache hit");
                test.assertValueEqual(old.conversions(), 2L, "Count both old-format conversions");
                test.assertValueEqual(current.loads(), 1L, "Count the current-format load");
                test.assertValueEqual(
                        current.conversions(), 0L, "Current format avoids conversion");
                test.assertValueEqual(report.removals(), 1L, "Record the explicit eviction");
                test.assertValueEqual(
                        commands.run("takt sample templates"), 1, "Read per-template counts");
                test.assertValueEqual(
                        commands.run("takt sample templates 1"), 1, "Explicit first page");
                test.assertValueEqual(
                        commands.run("takt sample templates 2147483647"),
                        0,
                        "Reject oversized pages");

                try (var files = new TemplateFiles(server)) {
                    files.write(OLD, version - 1);
                    templates.remove(OLD);
                    templates.getOrCreate(OLD);
                }
                test.assertValueEqual(
                        counts(sampler.report().templates(), OLD).loads(),
                        2L,
                        "Completed reports ignore later loads");
            } finally {
                templates.remove(OLD);
                templates.remove(CURRENT);
            }
        }

        private TemplateLoadSample.Template counts(
                TemplateLoadSample.Report report, Identifier id) {
            for (var entry : report.templates()) {
                if (entry.id().equals(id)) {
                    return entry;
                }
            }
            throw test.assertionException("Missing template counts for " + id);
        }
    }
}
