package com.starwings.swordnurture.client.sound;

import com.starwings.swordnurture.entity.SwordMountEntity;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.MathHelper;

/**
 * 御剑飞行动态风声（复用原版 {@link SoundEvents#ITEM_ELYTRA_FLYING}）：
 * 悬停静止时近乎无声，随飞剑当前实时速度动态调整风声音量与音调。
 */
@Environment(EnvType.CLIENT)
public class SwordFlightSoundInstance extends MovingSoundInstance {
    private final ClientPlayerEntity player;
    private int tickCount;

    public SwordFlightSoundInstance(ClientPlayerEntity player) {
        super(SoundEvents.ITEM_ELYTRA_FLYING, SoundCategory.PLAYERS, SoundInstance.createRandom());
        this.player = player;
        this.repeat = true;
        this.repeatDelay = 0;
        this.volume = 0.01f;
        this.pitch = 0.85f;
    }

    @Override
    public void tick() {
        this.tickCount++;
        if (this.player.isRemoved() || !(this.player.getVehicle() instanceof SwordMountEntity mount)) {
            this.setDone();
            return;
        }

        this.x = (float) this.player.getX();
        this.y = (float) this.player.getY();
        this.z = (float) this.player.getZ();

        float speed = mount.getDisplaySpeed(1.0f);
        float norm = MathHelper.clamp((speed - 0.06f) / 1.65f, 0.0f, 1.0f);
        float fadeIn = Math.min(1.0f, this.tickCount / 12.0f);

        if (norm > 0.01f) {
            this.volume = MathHelper.clamp((0.12f + norm * norm * 0.83f) * fadeIn, 0.0f, 0.95f);
            this.pitch = MathHelper.lerp(norm, 0.85f, 1.38f);
        } else {
            this.volume = 0.0f;
            this.pitch = 0.85f;
        }
    }
}
