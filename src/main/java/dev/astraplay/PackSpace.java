package dev.astraplay;

import java.util.Set;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Make space only on demand in a full bot pack. Never discard from a
 * real player, a kit, or an equipment slot. Drops are actual world items. */
final class PackSpace {
    private static final String LEFT="astraplay_discard";
    private static final Set<Item> CLUTTER=Set.of(Items.ROTTEN_FLESH,Items.POISONOUS_POTATO,
            Items.WHEAT_SEEDS,Items.SNOWBALL,Items.BEETROOT_SEEDS);
    private static final Set<Item> RUBBLE=Set.of(Items.DIRT,Items.NETHERRACK,Items.ANDESITE,
            Items.DIORITE,Items.GRANITE,Items.TUFF,Items.STONE,Items.BASALT,Items.DEEPSLATE);
    private static final Set<Item> STONE=Set.of(Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,Items.BLACKSTONE);
    private static final int N=Inventory.INVENTORY_SIZE;
    private int nextDrop,look,backoff;
    private final Bag bag;
    private final Inventory inv;
    PackSpace(Bag bag){this.bag=bag;inv=bag.inv;}
    static boolean left(ItemEntity entity){return entity.getTags().contains(LEFT);}
    private boolean eligible(){return bag.bot instanceof Avatar actor && !actor.practice && actor.isAlive() && !actor.isRemoved();}
    private static boolean plain(ItemStack s){return SupplyLink.simple(s) && s.isStackable();}
    private boolean compact(){
        for(int i=N-1;i>=0;i--){
            var stack=inv.getItem(i);
            if(i==inv.getSelectedSlot() || bag.busy(i) || !plain(stack) || stack.getCount()==stack.getMaxStackSize())continue;
            var move=new SupplyLink.StackMove(inv,i);
            if(move.tryStore(inv)){
                if(bag.link!=null)bag.link.dirty();
                return true;
            }
        }
        return false;
    }

    private int disposable(ItemStack wanted) {
        int blocks=0,stone=0;
        for(var s:inv.getNonEquipmentItems())if(plain(s)){
            if(STONE.contains(s.getItem())){stone+=s.getCount();blocks+=s.getCount();}
            else if(RUBBLE.contains(s.getItem()))blocks+=s.getCount();
        }
        int best=-1,score=Integer.MAX_VALUE;
        for(int i=N-1;i>=0;i--){
            var s=inv.getItem(i);
            if(i==inv.getSelectedSlot() || bag.busy(i) || !plain(s) || s.is(wanted.getItem()))continue;
            int rank;
            if(CLUTTER.contains(s.getItem()))rank=0;
            else if(RUBBLE.contains(s.getItem()) && blocks-s.getCount()>=32)rank=1;
            else if(STONE.contains(s.getItem()) && stone-s.getCount()>=16 && blocks-s.getCount()>=32)rank=2;
            else continue;
            int value=rank*100+s.getCount();
            if(value<score){score=value;best=i;}
        }
        return best;
    }

    boolean makeRoom(ItemStack wanted){
        if(wanted.isEmpty() || inv.getFreeSlot()>=0 || inv.getSlotWithRemainingSpace(wanted)>=0)return true;
        if(!eligible() || CLUTTER.contains(wanted.getItem()))return false;
        if(compact())return true;
        int slot=disposable(wanted);
        if(bag.link!=null && bag.link.active()){
            if(slot>=0 && bag.link.store(bag,slot))return true;
            // Try a plain supply instead if there is no spare rubble.
            for(int i=N-1;i>=0;i--){
                var stack=inv.getItem(i);
                if(i==inv.getSelectedSlot() || !SupplyLink.supply(stack) || stack.is(wanted.getItem()))continue;
                if(bag.link.store(bag,i))return true;
                // A full group may still have a partial stack of some other item.
            }
        }
        if(slot<0 || bag.bot.tickCount<nextDrop)return false;
        ItemStack extra=inv.removeItemNoUpdate(slot);
        ItemEntity drop=bag.bot.drop(extra,false,false);
        if(drop==null){inv.setItem(slot,extra);inv.setChanged();return false;}
        // Follow mode looks straight at the owner. Cancel the forward throw
        // so the owner can decide whether to walk over and recover the stack.
        drop.setDeltaMovement(0,0,0);
        drop.addTag(LEFT);
        drop.setPickUpDelay(20);
        inv.setChanged();nextDrop=bag.bot.tickCount+18;
        if(bag.link!=null)bag.link.dirty();
        AstraPlay.note(bag.bot.getPlainTextName()+" • Dropped "+extra.getCount()+" "+extra.getItemName().getString()+
            " for "+wanted.getItemName().getString());
        return true;
    }

    void checkNearby(){
        if(!eligible() || look>bag.bot.tickCount || backoff>bag.bot.tickCount)return;
        look=bag.bot.tickCount+8;
        if(inv.getFreeSlot()>=0)return;
        for(var entity:bag.bot.level().getEntitiesOfClass(ItemEntity.class,bag.bot.getBoundingBox().inflate(1.25,.65,1.25))){
            if(!entity.isAlive() || entity.hasPickUpDelay() || left(entity) || entity.isInLava())continue;
            var stack=entity.getItem();
            if(stack.isEmpty() || RUBBLE.contains(stack.getItem()) || STONE.contains(stack.getItem()) ||
                    CLUTTER.contains(stack.getItem()) || inv.getSlotWithRemainingSpace(stack)>=0)continue;
            if(!SupplyLink.supply(stack) && !Bag.edible(stack) && !stack.isDamageableItem() && !stack.is(Items.WATER_BUCKET) &&
               !stack.is(Items.LAVA_BUCKET) && !stack.is(Items.BUCKET) && !stack.is(Items.EMERALD))continue;
            if(!makeRoom(stack))backoff=bag.bot.tickCount+24;
            return;
        }
    }
}
