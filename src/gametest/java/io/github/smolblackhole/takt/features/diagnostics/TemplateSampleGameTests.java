package io.github.smolblackhole.takt.features.diagnostics;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

public final class TemplateSampleGameTests {
    @GameTest
    public void ignoresWorkerFinishingInNextSample(GameTestHelper test) {
        var active = new AtomicReference<TemplateLoadSample>();
        var first = new TemplateLoadSample(active::set);
        var id = Identifier.fromNamespaceAndPath("takt", "late_load");
        first.recordRemoval();
        var entered = new CompletableFuture<Void>();
        var resume = new CompletableFuture<Void>();
        Supplier<Optional<StructureTemplate>> load =
                () -> {
                    entered.complete(null);
                    resume.join();
                    TemplateLoadSample.recordConversion();
                    return Optional.empty();
                };
        var worker =
                CompletableFuture.runAsync(
                        () -> active.get().observe(id, load), Thread::startVirtualThread);
        try {
            entered.orTimeout(5, TimeUnit.SECONDS).join();
            first.close();
            test.assertTrue(active.get() == null, "Detach the closed window");
            var closed = first.report();
            test.assertValueEqual(closed.removals(), 1L, "Preserve earlier activity");
            test.assertTrue(closed.templates().isEmpty(), "Exclude the in-flight load");

            var next = new TemplateLoadSample(active::set);
            resume.complete(null);
            worker.orTimeout(5, TimeUnit.SECONDS).join();
            first.recordReload();
            first.recordRemoval();
            test.assertValueEqual(
                    first.report(), closed, "Late callbacks leave the old window unchanged");
            test.assertTrue(active.get() == next, "The new window still owns the source");
            next.recordReload();
            next.close();
            var result = next.report();
            test.assertValueEqual(
                    result,
                    new TemplateLoadSample.Report(0, 0, 0, 0, 1, 0, List.of()),
                    "Only the new reload belongs to the second window");
        } finally {
            resume.complete(null);
        }
        test.succeed();
    }

    @GameTest
    public void paginatesCompletedTemplateReports(GameTestHelper test) {
        var output = new Messages();
        var source = test.getLevel().getServer().createCommandSourceStack().withSource(output);
        var lines = output.lines;

        test.assertValueEqual(
                TaktSampleCommand.renderTemplatePage(source, report(0), 1), 1, "Empty report");
        test.assertValueEqual(lines.size(), 2, "Only the summary and cache counts");
        test.assertTrue(
                lines.getFirst().startsWith("Structure templates: 0 loads"), "Empty summary");

        lines.clear();
        TaktSampleCommand.renderTemplatePage(source, report(12), 1);
        test.assertValueEqual(lines.get(2), "Structure templates 1/1", "Exactly one full page");
        test.assertValueEqual(lines.size(), 15, "Summary, header and twelve rows");
        test.assertTrue(
                lines.getLast().startsWith("  takt:entry_12:"), "Last row on the first page");

        lines.clear();
        var partial = report(13);
        TaktSampleCommand.renderTemplatePage(source, partial, 2);
        test.assertValueEqual(lines.get(2), "Structure templates 2/2", "Last page");
        test.assertValueEqual(lines.size(), 4, "One remaining row");
        test.assertValueEqual(
                lines.getLast(),
                "  takt:entry_13: 1 loads, 0 conversions, 0 unsuccessful",
                "No repeated row");

        lines.clear();
        test.assertValueEqual(
                TaktSampleCommand.renderTemplatePage(source, partial, 3), 0, "Reject past end");
        test.assertValueEqual(
                lines, List.of("Structure template report has 2 page(s)"), "Only the error");
        test.succeed();
    }

    private static TemplateLoadSample.Report report(int size) {
        var entries = new ArrayList<TemplateLoadSample.Template>(size);
        for (int i = 1; i <= size; i++) {
            var id = Identifier.fromNamespaceAndPath("takt", "entry_" + i);
            entries.add(new TemplateLoadSample.Template(id, 1, 0, 0));
        }
        return new TemplateLoadSample.Report(size, 0, 0, 0, 0, 0, List.copyOf(entries));
    }

    private static final class Messages implements CommandSource {
        private final List<String> lines = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component message) {
            lines.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }
}
