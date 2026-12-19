package com.scarasol.sona;

import com.mojang.logging.LogUtils;
import com.scarasol.sona.configuration.CommonConfig;
import com.scarasol.sona.configuration.HudLayoutConfig;
import com.scarasol.sona.client.renderer.HudLayoutScreen;
import net.minecraftforge.api.distmarker.Dist;
import com.scarasol.sona.init.SonaEntities;
import com.scarasol.sona.init.SonaMobEffects;
import com.scarasol.sona.init.SonaSounds;
import com.scarasol.sona.manager.RotTransactions;
import com.scarasol.sona.network.NetworkHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import net.minecraftforge.fml.loading.FMLEnvironment;
import org.slf4j.Logger;

// The value here should match an entry in the META-INF/mods.toml file
@Mod(SonaMod.MODID)
public class SonaMod
{
    // Directly reference a slf4j logger
    public static final Logger LOGGER = LogUtils.getLogger();
    public static final String MODID = "sona";
    private static final int HANDLER_OBSERVATION_ABI = 2;
    private static final String HANDLER_SERVICE_REQUIRED =
            "Sona handler observation did not initialize. Reinstall the complete Sona jar.";

    public SonaMod()
    {
        try {
            if (RotTransactions.class.getDeclaredField("sona$handlerObservationAbi").getInt(null)
                    != HANDLER_OBSERVATION_ABI) {
                throw new IllegalStateException(HANDLER_SERVICE_REQUIRED + " Handler observation ABI mismatch.");
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(HANDLER_SERVICE_REQUIRED, failure);
        } catch (IllegalArgumentException failure) {
            throw new IllegalStateException(HANDLER_SERVICE_REQUIRED + " Invalid handler observation marker.", failure);
        }
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CommonConfig.SPEC, "sona-common.toml");
        ModLoadingContext.get().registerConfig(ModConfig.Type.CLIENT, HudLayoutConfig.SPEC, "sona-hud-layout.toml");
        if (FMLEnvironment.dist == Dist.CLIENT) {
            HudLayoutScreen.registerFactory();
        }
        SonaSounds.REGISTRY.register(FMLJavaModLoadingContext.get().getModEventBus());
        SonaMobEffects.REGISTRY.register(FMLJavaModLoadingContext.get().getModEventBus());
        SonaEntities.REGISTRY.register(FMLJavaModLoadingContext.get().getModEventBus());
        // Register the enqueueIMC method for modloading
        // Register ourselves for server and other game events we are interested in
        MinecraftForge.EVENT_BUS.register(this);
        NetworkHandler.addNetworkMessage();
//        Mixins.addConfiguration("sona.mixins.json");
    }
}
