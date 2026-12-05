package com.scarasol.sona.mixin;

import com.scarasol.sona.accessor.IInfectionZoneManager;
import com.scarasol.sona.accessor.mixin.IChunkAccessor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.chunk.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * @author Scarasol
 */
@Mixin(ChunkAccess.class)
public abstract class ChunkAccessMixin implements BlockGetter, BiomeManager.NoiseBiomeSource, LightChunk, StructureAccess, IChunkAccessor {

    @Unique
    private CompoundTag sonaCompoundTag = new CompoundTag();

    @Unique
    private int[] sona$infectionCache = new int[0];

    @Unique
    private int sona$infectionCacheMinSectionY;

    @Unique
    private boolean sona$infectionCacheReady = false;

    @Unique
    private boolean sona$needSync = false;

    @Unique
    @Override
    public CompoundTag getSonaCompoundTag() {
        return sonaCompoundTag;
    }

    @Unique
    @Override
    public void setSonaCompoundTag(CompoundTag sonaCompoundTag) {
        this.sonaCompoundTag = sonaCompoundTag == null ? new CompoundTag() : sonaCompoundTag;
        this.sona$infectionCacheReady = false;
    }

    @Unique
    @Override
    public int getCachedZoneInfection(int sectionY) {
        sona$ensureInfectionCache();
        int index = sona$getInfectionCacheIndex(sectionY);
        return index >= 0 ? sona$infectionCache[index] : 0;
    }

    @Unique
    @Override
    public void setCachedZoneInfection(int sectionY, int infectionLevel, long gameTime) {
        int value = Math.max(0, Math.min(infectionLevel, 100));
        sona$ensureInfectionCache();
        int index = sona$getInfectionCacheIndex(sectionY);
        if (index >= 0) {
            sona$infectionCache[index] = value;
        }
        sonaCompoundTag.putInt(IInfectionZoneManager.INFECTION_TAG_NAME + sectionY, value);
        sonaCompoundTag.putLong(IInfectionZoneManager.INFECTION_TAG_TIME, gameTime);
        sona$needSync = true;
    }

    @Unique
    @Override
    public void rebuildInfectionCacheFromTag() {
        int minHeight = ((ChunkAccess)(Object)this).getMinBuildHeight();
        int maxHeight = ((ChunkAccess)(Object)this).getMaxBuildHeight();
        int sectionCount = Math.max(0, (maxHeight - minHeight) / 16);
        sona$infectionCacheMinSectionY = minHeight / 16;
        sona$infectionCache = new int[sectionCount];
        for (int index = 0; index < sectionCount; index++) {
            int sectionY = sona$infectionCacheMinSectionY + index;
            sona$infectionCache[index] = sonaCompoundTag.getInt(IInfectionZoneManager.INFECTION_TAG_NAME + sectionY);
        }
        sona$infectionCacheReady = true;
    }

    @Unique
    private void sona$ensureInfectionCache() {
        if (!sona$infectionCacheReady) {
            rebuildInfectionCacheFromTag();
        }
    }

    @Unique
    private int sona$getInfectionCacheIndex(int sectionY) {
        int index = sectionY - sona$infectionCacheMinSectionY;
        return index >= 0 && index < sona$infectionCache.length ? index : -1;
    }

    @Unique
    @Override
    public void setNeedSync(boolean needSync) {
        sona$needSync = needSync;
    }

    @Unique
    @Override
    public boolean isNeedSync() {
        return sona$needSync;
    }
}
