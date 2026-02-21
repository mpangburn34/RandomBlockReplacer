package com.randomblockreplacer;

import com.randomblockreplacer.command.ModCommands;
import com.randomblockreplacer.config.ModConfig;
import com.randomblockreplacer.region.RegionManager;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public class RandomBlockReplacer implements ModInitializer {
    public static final String MOD_ID = "random-block-replacer";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    private ModConfig config;
    private RegionManager regionManager;
    private ReplacerEngine engine;

    @Override
    public void onInitialize() {
        Path configDir = FabricLoader.getInstance().getConfigDir();

        config = new ModConfig(configDir);
        regionManager = new RegionManager(configDir);
        engine = new ReplacerEngine(config, regionManager);

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                ModCommands.register(dispatcher, registryAccess, regionManager, config)
        );

        ServerTickEvents.END_SERVER_TICK.register(engine::tick);

        LOGGER.info("Random Block Replacer initialized! Use /rbr to manage regions.");
    }
}
