package dev.astraplay.mixin;

import dev.astraplay.FullInventory;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Inventory.class)
abstract class InventorySlots implements FullInventory.Storage {
    @Shadow @Final @Mutable private NonNullList<ItemStack> items;

    @Override public void astraplay$storage(NonNullList<ItemStack> slots){items=slots;}

    @Inject(method="tick",at=@At("HEAD"),cancellable=true)
    private void astraplay$once(CallbackInfo ci) {
        if(FullInventory.alreadyTicked(((Inventory)(Object)this).player,false))ci.cancel();
    }
}
