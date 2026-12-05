package com.scarasol.sona.compat;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("sona")
@PrefixGameTestTemplate(false)
public final class GunCompatibilityGameTests {
    @GameTest(template = "rot_empty")
    public static void serverGunMixinsLoad(GameTestHelper helper) throws ClassNotFoundException {
        // Force transformation even if no test fires a gun or sends a vehicle packet.
        for (String name : new String[]{
                "com.atsuishio.superbwarfare.item.gun.GunItem",
                "com.atsuishio.superbwarfare.network.message.send.VehicleFireMessage",
                "com.tacz.guns.item.ModernKineticGunScriptAPI"
        }) {
            Class.forName(name);
        }
        helper.succeed();
    }
}
