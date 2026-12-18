package dev.astraplay;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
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
    final PackSpace.Schedule cleanup=new PackSpace.Schedule();
    private NonNullList<ItemStack> items=empty();
    private EnumMap<EquipmentSlot,ItemStack> worn=new EnumMap<>(EquipmentSlot.class);
    private int itemTick=Integer.MIN_VALUE,gearTick=Integer.MIN_VALUE;

    // ItemStack uses object identity. Moving a tool between hotbar slots
    // preserves its ledger. A replacement of the same type starts its own.
    // Keep no strong reference to items that have left the pack.
    private final Map<ItemStack,Wear> picks=new WeakHashMap<>();
    private static final class Wear {
        final int initial;
        final Map<UUID,Integer> miners=new HashMap<>();
        int shown;
        Wear(int damage){initial=shown=damage;}
        int used(Avatar bot){return miners.getOrDefault(bot.getUUID(),initial);}
    }

    int used(Avatar bot,ItemStack stack) {
        Wear record=picks.get(stack);
        if(record==null || record.shown!=stack.getDamageValue())return stack.getDamageValue();
        return record.used(bot);
    }
    boolean broken(Avatar bot,ItemStack stack) {
        if(picks.isEmpty() || stack.isEmpty())return false;
        Wear record=picks.get(stack);
        return record!=null && record.shown==stack.getDamageValue() && record.used(bot)>=stack.getMaxDamage();
    }
    public static int damage(ItemStack tool,ServerPlayer player,int next) {
        if(!(player instanceof Avatar bot) || bot.shared==null || !tool.is(ItemTags.PICKAXES)
                || !tool.isDamageableItem())return next;
        return bot.shared.wear(tool,bot,next);
    }
    private int wear(ItemStack tool,Avatar bot,int next) {
        int current=tool.getDamageValue(),cost=next-current,max=tool.getMaxDamage();
        if(cost<=0 || tool!=bot.getInventory().getSelectedItem())return next;
        Wear record=picks.get(tool);
        if(record==null || record.shown!=current) {
            record=new Wear(current);
            picks.put(tool,record);
        }
        int used=Math.min(max,record.used(bot)+cost);
        record.miners.put(bot.getUUID(),used);
        if(used==max) {
            boolean exhausted=true;
            for(var member:members)if(record.used(member)<max){exhausted=false;break;}
            if(exhausted){picks.remove(tool);return max;}
        }
        // The real, withdrawable item's bar records the most wear by one
        // miner. Keep a final use until the last miner is out as well.
        record.shown=Math.min(max-1,Math.max(current,used));
        return record.shown;
    }
    // Normal inventory clicks split a one-item stack into a new object.
    void moved(ItemStack before,ItemStack after) {
        if(before==after || !before.isEmpty() || after.isEmpty() || !after.is(ItemTags.PICKAXES))return;
        var record=picks.remove(before);
        if(record!=null && record.shown==after.getDamageValue())picks.put(after,record);
    }

    // The actor save already contains the stacks. Slot numbers identify those
    // exact picks across a reload, even if two have identical components.
    CompoundTag saveWear(Inventory inv) {
        var saved=new CompoundTag();
        for(int slot=0;slot<inv.getContainerSize();slot++) {
            var stack=inv.getItem(slot);
            var wear=picks.get(stack);
            if(wear==null || !stack.is(ItemTags.PICKAXES) || wear.shown!=stack.getDamageValue())continue;
            var tool=new CompoundTag();
            tool.putString("item",BuiltInRegistries.ITEM.getKey(stack.getItem()).toString());
            tool.putInt("initial",wear.initial);
            tool.putInt("shown",wear.shown);
            var miners=new CompoundTag();
            wear.miners.forEach((id,damage)->miners.putInt(id.toString(),damage));
            tool.put("miners",miners);
            saved.put(Integer.toString(slot),tool);
        }
        return saved;
    }

    void loadWear(Inventory inv,CompoundTag saved) {
        for(int slot=0;slot<inv.getContainerSize();slot++) {
            var stack=inv.getItem(slot);
            if(!stack.is(ItemTags.PICKAXES) || !stack.isDamageableItem())continue;
            var tool=saved.getCompoundOrEmpty(Integer.toString(slot));
            int initial=tool.getIntOr("initial",-1),shown=tool.getIntOr("shown",-1),max=stack.getMaxDamage();
            if(initial<0 || initial>shown || shown>=max || shown!=stack.getDamageValue() ||
                    !BuiltInRegistries.ITEM.getKey(stack.getItem()).toString().equals(tool.getStringOr("item","")))continue;
            var wear=new Wear(initial);
            wear.shown=shown;
            var miners=tool.getCompoundOrEmpty("miners");
            for(var key:miners.keySet()) {
                int damage=miners.getIntOr(key,-1);
                // One miner can be out of uses while others still hold the last physical use.
                if(damage<initial || damage>shown && !(damage==max && shown==max-1))continue;
                try {wear.miners.put(UUID.fromString(key),damage);}
                catch(IllegalArgumentException ignored) {}
            }
            if(!wear.miners.isEmpty())picks.put(stack,wear);
        }
    }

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

    // A miner doesn't count as "using" its pick in vanilla. Preserve other
    // hands when pulling a tool into the common hotbar. One pass per swap.
    int swapSlot(Avatar requester) {
        int selected=0,locked=0;
        for(var member:members) {
            int bit=1<<member.getInventory().getSelectedSlot();
            if(member!=requester)selected|=bit;
            if(member.isUsingItem())locked|=bit;
        }
        int best=-1,lowest=Integer.MAX_VALUE;
        for(int i=0;i<Inventory.SELECTION_SIZE;i++) {
            if((locked&(1<<i))!=0)continue;
            ItemStack held=items.get(i);
            int cost=(selected&(1<<i))!=0?16:0;
            if(!held.isEmpty())cost+=held.isDamageableItem()?8:2;
            if(i!=requester.getInventory().getSelectedSlot())cost++;
            if(cost<lowest){lowest=cost;best=i;}
        }
        return best;
    }

    boolean inUse(int slot) {
        if(!Inventory.isHotbarSlot(slot))return false;
        for(var bot:members)if(bot.isUsingItem() && bot.getInventory().getSelectedSlot()==slot)return true;
        return false;
    }
}
