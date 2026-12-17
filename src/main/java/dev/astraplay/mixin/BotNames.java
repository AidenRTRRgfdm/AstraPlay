package dev.astraplay.mixin;

import dev.astraplay.AstraPlay;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fill an empty exact-name selection after vanilla has checked permissions and real players. */
@Mixin(EntitySelector.class)
abstract class BotNames {
    @Shadow @Final private String playerName;
    @Inject(method={"findEntities","findPlayers"},at=@At("RETURN"),cancellable=true)
    private void astraplay$resolveName(CommandSourceStack src,CallbackInfoReturnable<List<ServerPlayer>> result) {
        if(playerName==null || !result.getReturnValue().isEmpty())return;
        ServerPlayer bot=AstraPlay.namedBot(src.getServer(),playerName);
        if(bot!=null)result.setReturnValue(List.of(bot));
    }
}
