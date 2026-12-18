package dev.astraplay;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

/**
 * One backing store for a group's bot inventories. Each player still has their
 * own inventory object, menus, selected hotbar index, animation and attributes.
 * Only the stored stacks and the equipment map are shared.
 */
public final class FullInventory {
    public interface Storage {
        void astraplay$storage(NonNullList<ItemStack> slots);
    }
    public interface Equipment {
        void astraplay$equipment(EnumMap<EquipmentSlot,ItemStack> slots);
    }

    private final Set<Avatar> members=new LinkedHashSet<>();
    private NonNullList<ItemStack> items=empty();
    private EnumMap<EquipmentSlot,ItemStack> worn=new EnumMap<>(EquipmentSlot.class);
    private int itemTick=Integer.MIN_VALUE,gearTick=Integer.MIN_VALUE;

    private static NonNullList<ItemStack> empty() {
        return NonNullList.withSize(Inventory.INVENTORY_SIZE,ItemStack.EMPTY);
    }

    // During a live switch, simulate the entire merge before rebinding any
    // containers. Keep the leader's layout. Store spare equipment in the pack.
    boolean merge(List<Avatar> team) {
        for(var bot:team) {
            var inv=bot.getInventory();
            for(int i=0;i<items.size();i++) {
                var stack=inv.getItem(i);
                if(stack.isEmpty())continue;
                if(bot==team.getFirst())items.set(i,stack.copy());
                else if(!store(stack.copy(),i))return false;
            }
            for(var entry:Inventory.EQUIPMENT_SLOT_MAPPING.int2ObjectEntrySet()){
                var stack=inv.getItem(entry.getIntKey());
                if(stack.isEmpty())continue;
                if(!worn.containsKey(entry.getValue()))worn.put(entry.getValue(),stack.copy());
                else if(!store(stack.copy(),-1))return false;
            }
        }
        for(var bot:team)attach(bot);
        return true;
    }
    private boolean store(ItemStack stack,int preferred) {
        int free=preferred>=0 && items.get(preferred).isEmpty()?preferred:-1;
        for(int i=0;i<items.size();i++) {
            var existing=items.get(i);
            if(existing.isEmpty()){if(free<0)free=i;continue;}
            if(!ItemStack.isSameItemSameComponents(existing,stack))continue;
            int move=Math.min(stack.getCount(),existing.getMaxStackSize()-existing.getCount());
            if(move<=0)continue;
            existing.grow(move);stack.shrink(move);
            if(stack.isEmpty())return true;
        }
        if(free<0)return false;
        items.set(free,stack);return true;
    }

    void attach(Avatar bot) {
        if(bot.practice || bot.shared==this)return;
        if(bot.shared!=null)throw new IllegalStateException("Bot already shares an inventory");
        members.add(bot);
        bot.bind(this,items,worn);
    }

    // The final holder retains the actual contents for vanilla death drops or
    // normal dismissal. A departing helper must not spill another bot's gear.
    void leave(Avatar bot) {
        if(!members.remove(bot))return;
        if(members.isEmpty()){
            bot.shared=null;
            items=empty();
            worn=new EnumMap<>(EquipmentSlot.class);
        } else bot.bind(null,empty(),new EnumMap<>(EquipmentSlot.class));
    }
    void unlink(Entity leader) {
        if(members.isEmpty())return;
        var keeper=leader instanceof Avatar a && members.contains(a)?a:members.iterator().next();
        for(var bot:List.copyOf(members))if(bot!=keeper)leave(bot);
        keeper.stopUsingItem();
        leave(keeper);
    }

    // Inventory and equipment each receive one vanilla item tick per server tick.
    public static boolean alreadyTicked(Entity entity,boolean equipment) {
        if(!(entity instanceof Avatar bot) || bot.shared==null)return false;
        var pack=bot.shared;
        int now=bot.level().getServer().getTickCount();
        if(equipment) {
            if(pack.gearTick==now)return true;
            pack.gearTick=now;
        } else {
            if(pack.itemTick==now)return true;
            pack.itemTick=now;
        }
        return false;
    }

    boolean inUse(int slot) {
        if(!Inventory.isHotbarSlot(slot))return false;
        for(var bot:members)if(bot.isUsingItem() && bot.getInventory().getSelectedSlot()==slot)return true;
        return false;
    }
}
