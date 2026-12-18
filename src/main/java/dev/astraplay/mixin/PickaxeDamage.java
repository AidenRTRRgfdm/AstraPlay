package dev.astraplay.mixin;

import dev.astraplay.FullInventory;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ItemStack.class)
abstract class PickaxeDamage {
    // Minecraft has already applied enchantments. Only adjust which miner pays
    // the resulting cost, leaving the actual stack and final break to vanilla.
    @ModifyVariable(method="applyDamage", at=@At("HEAD"), argsOnly=true, ordinal=0)
    private int astraplay$pickaxeWear(int next, int original, ServerPlayer miner, Consumer<Item> onBreak) {
        return FullInventory.damage((ItemStack)(Object)this,miner,next);
    }
}
