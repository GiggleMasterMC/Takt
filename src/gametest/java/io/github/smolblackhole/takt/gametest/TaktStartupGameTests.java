package io.github.smolblackhole.takt.gametest;

import io.github.smolblackhole.takt.autosave.AutosaveStatus;
import io.github.smolblackhole.takt.autosave.PlayerAutosaves;
import io.github.smolblackhole.takt.config.TaktConfig;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;

public final class TaktStartupGameTests {

    @GameTest
    public void switchesAutosaveMixinsAndDiagnosticsTogether(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        boolean hasAutosaveMixins = server instanceof PlayerAutosaves.Source;
        // The status provider casts the server to Source, so both sides need the same switch
        boolean hasAutosaveStatus = TaktConfig.get().hasExtension(AutosaveStatus.class.getName());

        helper.assertTrue(
                hasAutosaveMixins == hasAutosaveStatus, "Autosave status and mixins must agree");
        helper.succeed();
    }
}
