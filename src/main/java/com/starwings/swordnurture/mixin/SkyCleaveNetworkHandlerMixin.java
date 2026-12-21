package com.starwings.swordnurture.mixin;

import com.starwings.swordnurture.combat.SkyCleaveManager;
import com.starwings.swordnurture.combat.SpaceArtsManager;
import com.starwings.swordnurture.combat.VoidWalkManager;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 防止「裂穹一剑」或空间系神通（瞬身斩/斩破虚空）滞空位移期间触发原版服务端反飞行踢出。
 */
@Mixin(ServerPlayNetworkHandler.class)
public class SkyCleaveNetworkHandlerMixin {
    @Shadow
    public ServerPlayerEntity player;

    @Shadow
    private boolean floating;

    @Shadow
    private int floatingTicks;

    @Inject(method = "tick", at = @At("HEAD"))
    private void swordnurture$preventSkyCleaveFlightKick(CallbackInfo ci) {
        if (SkyCleaveManager.isCharging(this.player)
                || SkyCleaveManager.hasFallImmunity(this.player)
                || SpaceArtsManager.isDashing(this.player)
                || SpaceArtsManager.hasFallImmunity(this.player)
                || VoidWalkManager.isVoidWalking(this.player)
                || VoidWalkManager.hasFallImmunity(this.player)) {
            this.floating = false;
            this.floatingTicks = 0;
        }
    }
}
