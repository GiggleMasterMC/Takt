package io.github.smolblackhole.takt.config;

import java.io.IOException;
import java.nio.file.Path;

public interface RuleSettings {
    interface Loader {
        RuleSettings load(Path configDir) throws IOException;
    }
}
