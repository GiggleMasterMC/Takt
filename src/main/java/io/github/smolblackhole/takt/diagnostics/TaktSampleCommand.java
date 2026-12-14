package io.github.smolblackhole.takt.diagnostics;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

public final class TaktSampleCommand {
    private TaktSampleCommand() {}

    public static LiteralArgumentBuilder<CommandSourceStack> create(
            List<Function<MinecraftServer, Component>> sampleContext) {
        var sample = Commands.literal("sample");
        sample.requires(source -> source.getServer() instanceof TickSampler.Source);
        var status =
                Commands.literal("status")
                        .executes(context -> showStatus(context.getSource(), sampleContext));
        var ticks =
                Commands.argument("ticks", IntegerArgumentType.integer(1, TickSampler.MAX_TICKS));
        ticks.executes(
                context ->
                        start(
                                context.getSource(),
                                IntegerArgumentType.getInteger(context, "ticks")));
        var stop = Commands.literal("stop").executes(context -> stop(context.getSource()));
        return sample.then(Commands.literal("start").then(ticks)).then(status).then(stop);
    }

    private static int start(CommandSourceStack source, int ticks) {
        if (!sampler(source).start(ticks)) {
            source.sendFailure(Component.literal("A Takt sample is already running"));
            return 0;
        }
        return reply(source, "Takt sample scheduled for " + ticks + " completed ticks");
    }

    private static int stop(CommandSourceStack source) {
        return switch (sampler(source).stop()) {
            case NOT_RUNNING -> {
                source.sendFailure(Component.literal("No Takt sample is running"));
                yield 0;
            }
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
                    "Takt sample "
                            + state
                            + ": "
                            + progress.recorded()
                            + "/"
                            + progress.target()
                            + " ticks");
        }
        if (report != null) {
            showReport(source, report);
        } else if (progress == null) {
            reply(source, "No Takt sample has been recorded");
        }
        return TaktStatusCommand.showStatus(source, sampleContext);
    }

    private static void showReport(CommandSourceStack source, TickSampler.Report report) {
        reply(
                source,
                String.format(
                        Locale.ROOT,
                        "Last Takt sample: %d ticks, %.2f TPS | mean %.2f ms, p95 %.2f ms, p99 %.2f ms, max %.2f ms",
                        report.ticks(),
                        report.ticksPerSecond(),
                        ms(report.meanNanos()),
                        ms(report.p95Nanos()),
                        ms(report.p99Nanos()),
                        ms(report.maxNanos())));
        if (report.processCpuNanos() >= 0) {
            reply(
                    source,
                    String.format(
                            Locale.ROOT, "Process CPU: %.2f ms", ms(report.processCpuNanos())));
        }
        if (report.serverAllocatedBytes() >= 0) {
            reply(
                    source,
                    String.format(
                            Locale.ROOT,
                            "Server-thread allocation: %,d bytes (%,d bytes/tick)",
                            report.serverAllocatedBytes(),
                            report.serverAllocatedBytes() / report.ticks()));
        }
        if (report.gcCollections() >= 0 && report.gcMillis() >= 0) {
            reply(
                    source,
                    "GC: "
                            + report.gcCollections()
                            + " collections, "
                            + report.gcMillis()
                            + " ms reported time");
        }
    }

    private static TickSampler sampler(CommandSourceStack source) {
        return ((TickSampler.Source) source.getServer()).takt$tickSampler();
    }

    private static double ms(double nanos) {
        return nanos / 1_000_000.0;
    }

    private static int reply(CommandSourceStack source, String message) {
        source.sendSuccess(() -> Component.literal(message), false);
        return 1;
    }
}
