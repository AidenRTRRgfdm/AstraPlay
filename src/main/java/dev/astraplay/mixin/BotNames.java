package dev.astraplay.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.astraplay.AllPlayersSelector;
import dev.astraplay.AstraPlay;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Keep vanilla permission checks, predicates, ordering and limits for player commands. */
@Mixin(EntitySelector.class)
abstract class BotNames implements AllPlayersSelector {
    @Shadow @Final private String playerName;
    @Unique private boolean astraplay$allPlayers;

    @Override public void astraplay$markAllPlayers() { astraplay$allPlayers=true; }

    // Distance and box selectors already use ServerLevel's list, which contains the bots.
    @ModifyExpressionValue(method="findPlayers",at=@At(value="INVOKE",
        target="Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
    private List<ServerPlayer> astraplay$includeBots(List<ServerPlayer> online,CommandSourceStack src) {
        return astraplay$allPlayers ? AstraPlay.selectorPlayers(src.getServer(),online) : online;
    }

    // Exact names still prefer a connected player with that name.
    @Inject(method={"findEntities","findPlayers"},at=@At("RETURN"),cancellable=true)
    private void astraplay$resolveName(CommandSourceStack src,CallbackInfoReturnable<List<ServerPlayer>> result) {
        if(playerName==null || !result.getReturnValue().isEmpty())return;
        ServerPlayer bot=AstraPlay.namedBot(src.getServer(),playerName);
        if(bot!=null)result.setReturnValue(List.of(bot));
    }
}
