package com.example.kinwright;

import com.example.kinwright.chunk.KinChunks;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;

/**
 * Entry point of the mod. NeoForge creates this class once when the game starts.
 *
 * Kinwright is a director for Mobwright NPCs that live like players ("kin"). Where things live:
 *  - kin/       which NPCs are kin (config/kinwright/kin.json), and what is remembered about each one
 *  - director/  scoring what each one could do next, sharing the work out, and carrying it out
 *  - chunk/     keeping the chunks around a busy kin loaded
 *  - achieve/   the achievements kin earn (config/kinwright/achievements.json), and keeping count
 *  - command/   /kin
 */
@Mod(KinwrightMod.MODID)
public class KinwrightMod {
    public static final String MODID = "kinwright";
    public static final Logger LOGGER = LogUtils.getLogger();

    public KinwrightMod(IEventBus modEventBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, KinwrightConfig.SPEC);
        modEventBus.addListener(KinChunks::register);
    }

    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(MODID, path); }
}
