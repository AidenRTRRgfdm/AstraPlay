package dev.astraplay.mixin;

import dev.astraplay.FullInventory;
import java.util.EnumMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityEquipment;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityEquipment.class)
abstract class EquipmentSlots implements FullInventory.Equipment {
    @Shadow @Final @Mutable private EnumMap<EquipmentSlot,ItemStack> items;

    @Override public void astraplay$equipment(EnumMap<EquipmentSlot,ItemStack> slots){items=slots;}

    @Inject(method="tick",at=@At("HEAD"),cancellable=true)
    private void astraplay$once(Entity wearer,CallbackInfo ci) {
        if(FullInventory.alreadyTicked(wearer,true))ci.cancel();
    }
}
