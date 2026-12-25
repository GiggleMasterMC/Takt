package io.github.smolblackhole.takt.features.diagnostics;

import io.github.smolblackhole.takt.api.TaktExtension;
import io.github.smolblackhole.takt.extensions.ExtensionRegistry.BuiltinRegistration;

public final class DiagnosticsExtension implements TaktExtension {
    @Override
    public void register(Registration registration) {
        if (!(registration instanceof BuiltinRegistration builtIn)) {
            throw new IllegalArgumentException("Diagnostics requires Takt's sample context");
        }
        builtIn.commandWithContext((context, samples) -> TaktSampleCommand.create(samples));
    }
}
