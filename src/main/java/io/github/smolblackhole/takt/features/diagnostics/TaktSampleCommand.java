package io.github.smolblackhole.takt.features.diagnostics;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.github.smolblackhole.takt.commands.CommandOutput;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class TaktSampleCommand {
    private static final int TEMPLATES_PER_PAGE = 12;

    private TaktSampleCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(
            List<Function<MinecraftServer, Component>> sampleContext) {
        var sample = Commands.literal("sample");
        sample.requires(source -> source.getServer() instanceof TickSampler.Source);
        var status = Commands.literal("status");
        status.executes(ctx -> showStatus(ctx.getSource(), sampleContext));
        var stop = Commands.literal("stop");
        stop.executes(ctx -> stop(ctx.getSource()));

        sample.then(createStart());
        sample.then(status);
        sample.then(stop);
        return sample.then(createTemplates());
    }

    private static LiteralArgumentBuilder<CommandSourceStack> createStart() {
        var ticks =
                Commands.argument("ticks", IntegerArgumentType.integer(1, TickSampler.MAX_TICKS));
        ticks.executes(
                ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "ticks"), false));
        var templates = Commands.literal("templates");
        templates.executes(
                ctx -> start(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "ticks"), true));
        ticks.then(templates);
        return Commands.literal("start").then(ticks);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> createTemplates() {
        var templates = Commands.literal("templates");
        templates.executes(ctx -> showTemplates(ctx.getSource(), 1));
        var page = Commands.argument("page", IntegerArgumentType.integer(1));
        page.executes(
                ctx -> showTemplates(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")));
        return templates.then(page);
    }

    private static int start(CommandSourceStack source, int ticks, boolean templates) {
        if (!sampler(source).start(ticks, templates)) {
            return fail(source, "A Takt sample is already running");
        }
        return reply(source, "Takt sample scheduled for %d completed ticks", ticks);
    }

    private static int stop(CommandSourceStack source) {
        return switch (sampler(source).stop()) {
            case NOT_RUNNING -> fail(source, "No Takt sample is running");
            case CANCELLED -> reply(source, "Takt sample cancelled before recording a tick");
            case FINISHING -> reply(source, "Takt sample will end after the next completed tick");
        };
    }

    private static int showStatus(
            CommandSourceStack source, List<Function<MinecraftServer, Component>> sampleContext) {
        var sampler = sampler(source);
        var progress = sampler.progress();
        var report = sampler.report();
        if (progress != null) {
            var state = progress.finishing() ? "finishing" : "recording";
            reply(
                    source,
                    "Takt sample %s: %d/%d ticks",
                    state,
                    progress.recorded(),
                    progress.target());
        }
        if (report != null) {
            showReport(source, report);
        } else if (progress == null) {
            reply(source, "No Takt sample has been recorded");
        }
        return CommandOutput.showContributions(source, sampleContext);
    }

    private static void showReport(CommandSourceStack source, TickSampler.Report report) {
        reply(
                source,
                "Last Takt sample: %d ticks, %.2f TPS | mean %.2f ms, p95 %.2f ms, p99 %.2f ms, max %.2f ms",
                report.ticks(),
                report.ticksPerSecond(),
                ms(report.meanNanos()),
                ms(report.p95Nanos()),
                ms(report.p99Nanos()),
                ms(report.maxNanos()));
        if (report.processCpuNanos() >= 0) {
            reply(source, "Process CPU: %.2f ms", ms(report.processCpuNanos()));
        }
        if (report.serverAllocatedBytes() >= 0) {
            long bytes = report.serverAllocatedBytes();
            reply(
                    source,
                    "Server-thread allocation: %,d bytes (%,d bytes/tick)",
                    bytes,
                    bytes / report.ticks());
        }
        if (report.gcCollections() >= 0 && report.gcMillis() >= 0) {
            reply(
                    source,
                    "GC: %d collections, %d ms reported time",
                    report.gcCollections(),
                    report.gcMillis());
        }
        if (report.templates() != null) {
            showTemplateSummary(source, report.templates());
        }
    }

    private static int showTemplates(CommandSourceStack source, int page) {
        var lastSample = sampler(source).report();
        if (lastSample == null || lastSample.templates() == null) {
            return fail(source, "The last completed sample has no structure template data");
        }
        return renderTemplatePage(source, lastSample.templates(), page);
    }

    static int renderTemplatePage(
            CommandSourceStack source, TemplateLoadSample.Report report, int page) {
        var entries = report.templates();
        int pages = Math.max(1, Math.ceilDiv(entries.size(), TEMPLATES_PER_PAGE));
        if (page > pages) {
            return fail(source, "Structure template report has " + pages + " page(s)");
        }
        showTemplateSummary(source, report);
        if (entries.isEmpty()) {
            return 1;
        }
        reply(source, "Structure templates %d/%d", page, pages);
        int start = (page - 1) * TEMPLATES_PER_PAGE;
        int end = Math.min(start + TEMPLATES_PER_PAGE, entries.size());
        for (var entry : entries.subList(start, end)) {
            reply(
                    source,
                    "  %s: %d loads, %d conversions, %d unsuccessful",
                    entry.id(),
                    entry.loads(),
                    entry.conversions(),
                    entry.unsuccessful());
        }
        return 1;
    }

    private static void showTemplateSummary(
            CommandSourceStack source, TemplateLoadSample.Report report) {
        int reloaded = 0;
        int reconverted = 0;
        for (var entry : report.templates()) {
            if (entry.loads() > 1) {
                reloaded++;
            }
            if (entry.conversions() > 1) {
                reconverted++;
            }
        }
        reply(
                source,
                "Structure templates: %d loads, %d conversions, %d unsuccessful, "
                        + "%d IDs loaded repeatedly, %d converted repeatedly",
                report.loads(),
                report.conversions(),
                report.unsuccessful(),
                reloaded,
                reconverted);
        reply(
                source,
                "Template cache: %d resource reloads, %d explicit removals",
                report.reloads(),
                report.removals());
        if (report.unlistedAttempts() > 0) {
            reply(
                    source,
                    "Template ID limit reached: %d attempts omitted from per-ID counts",
                    report.unlistedAttempts());
        }
    }

    private static TickSampler sampler(CommandSourceStack source) {
        return ((TickSampler.Source) source.getServer()).takt$tickSampler();
    }

    private static double ms(double nanos) {
        return nanos / 1_000_000.0;
    }

    private static int fail(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }

    private static int reply(CommandSourceStack source, String format, Object... args) {
        source.sendSuccess(
                () -> Component.literal(String.format(Locale.ROOT, format, args)), false);
        return 1;
    }
}
