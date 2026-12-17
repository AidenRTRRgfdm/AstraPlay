package dev.astraplay.mixin;

import dev.astraplay.AstraPlay;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** These local avatars have no remote client. A small expiring ticket follows them instead
 * of duplicating a human player's potentially very large simulation radius. */
@Mixin(ChunkMap.class)
abstract class CompactBots {
    // Simulation tickets keep the terrain active. Synthetic connections don't
    // consume chunk packets, so leave their client tracking view empty.
    @Inject(method="updateChunkTracking",at=@At("HEAD"),cancellable=true)
    private void astraplay$noSyntheticView(ServerPlayer player,CallbackInfo ci) {
        if(AstraPlay.compact(player))ci.cancel();
    }
    @Inject(method="skipPlayer",at=@At("HEAD"),cancellable=true)
    private void astraplay$smallRadius(ServerPlayer player,CallbackInfoReturnable<Boolean> result) {
        if(AstraPlay.compact(player))result.setReturnValue(true);
    }
}
