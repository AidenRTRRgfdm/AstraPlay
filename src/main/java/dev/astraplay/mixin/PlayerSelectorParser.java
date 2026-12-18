package dev.astraplay.mixin;

import com.mojang.brigadier.StringReader;
import dev.astraplay.AllPlayersSelector;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.commands.arguments.selector.EntitySelectorParser;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntitySelectorParser.class)
abstract class PlayerSelectorParser {
    @Shadow @Final private StringReader reader;
    @Shadow private int startPosition;

    @Inject(method="parse",at=@At("RETURN"))
    private void astraplay$rememberAllPlayers(CallbackInfoReturnable<EntitySelector> result) {
        String command=reader.getString();
        int end=startPosition+2;
        if(command.startsWith("@a",startPosition) &&
                (reader.getCursor()==end || command.startsWith("[",end))) {
            ((AllPlayersSelector)(Object)result.getReturnValue()).astraplay$markAllPlayers();
        }
    }
}
