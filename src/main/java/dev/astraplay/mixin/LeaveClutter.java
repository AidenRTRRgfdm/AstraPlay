package dev.astraplay.mixin;

import dev.astraplay.AstraPlay;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Stepping on a discarded stack would otherwise refill a bot's last slot. */
@Mixin(ItemEntity.class)
abstract class LeaveClutter {
    @Inject(method="playerTouch",at=@At("HEAD"),cancellable=true)
    private void astraplay$leaveSurplus(Player who,CallbackInfo callback) {
        if(AstraPlay.leaveSurplus(who,(ItemEntity)(Object)this))callback.cancel();
    }
}
