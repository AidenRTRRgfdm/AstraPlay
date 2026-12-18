package dev.astraplay;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Runners keep room for loot. Every mode can make space for an incoming item.
 * Never discard from a real player, a kit, or an equipment slot. */
final class PackSpace {
    private static final String LEFT="astraplay_discard";
    private static final Set<Item> CLUTTER=Set.of(Items.ROTTEN_FLESH,Items.POISONOUS_POTATO,
            Items.WHEAT_SEEDS,Items.SNOWBALL,Items.BEETROOT_SEEDS,Items.LEAF_LITTER);
    private static final Set<Item> RUBBLE=Set.of(Items.DIRT,Items.COARSE_DIRT,Items.NETHERRACK,Items.ANDESITE,
            Items.DIORITE,Items.GRANITE,Items.TUFF,Items.STONE,Items.BASALT,Items.DEEPSLATE,
            Items.NETHER_BRICKS,Items.GRASS_BLOCK,Items.SOUL_SOIL,Items.SOUL_SAND);
    private static final Set<Item> STONE=Set.of(Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,Items.BLACKSTONE);
    private static final Set<Item> PROGRESS=Set.of(Items.BLAZE_ROD,Items.BLAZE_POWDER,
            Items.ENDER_PEARL,Items.ENDER_EYE,Items.OBSIDIAN);
    private static final int N=Inventory.INVENTORY_SIZE;
    // Use the physical pack's server clock. One hundred miners must not
    // perform one hundred cleanups of the same inventory in a single tick.
    static final class Schedule {
        int nextCheck,nextDrop;
        final Map<Item,Integer> nextPriority=new HashMap<>();
    }
    private final Schedule personal=new Schedule();
    private Schedule schedule(){
        return bag.bot instanceof Avatar actor && actor.shared!=null?actor.shared.cleanup:personal;
    }
    private int look,backoff;
    private final Bag bag;
    private final Inventory inv;
    PackSpace(Bag bag){this.bag=bag;inv=bag.inv;}
    static boolean left(ItemEntity entity){return entity.getTags().contains(LEFT);}
    private boolean eligible(){return bag.bot instanceof Avatar actor && !actor.practice && actor.isAlive() && !actor.isRemoved();}
    static boolean priority(ItemStack s){return PROGRESS.contains(s.getItem());}
    private static boolean clutter(ItemStack s){return CLUTTER.contains(s.getItem()) || s.is(ItemTags.LEAVES);}
    private static boolean plain(ItemStack s){return SupplyLink.simple(s) && s.isStackable();}
    private boolean compact(){
        boolean hasSpace=inv.getFreeSlot()>=0;
        for(int i=N-1;i>=0;i--){
            var stack=inv.getItem(i);
            if(i==inv.getSelectedSlot() || bag.busy(i) || !plain(stack) || stack.getCount()==stack.getMaxStackSize())continue;
            // An empty target would merely move this stack into the slot
            // we want to keep free. Only merge into existing stacks.
            if(hasSpace){
                int left=stack.getCount();
                for(int j=0;j<N && left>0;j++){
                    if(i==j || j==inv.getSelectedSlot() || bag.busy(j))continue;
                    var other=inv.getItem(j);
                    if(ItemStack.isSameItemSameComponents(stack,other))left-=other.getMaxStackSize()-other.getCount();
                }
                if(left>0)continue;
            }
            var move=new SupplyLink.StackMove(inv,i);
            if(move.tryStore(inv)){
                if(bag.link!=null)bag.link.dirty();
                return true;
            }
        }
        return false;
    }

    // Only a progression item warrants sacrificing duplicate basic supplies.
    // Count matching plain stacks, never equipment, named items or linked packs.
    private boolean spareBasic(ItemStack stack,ItemStack wanted) {
        int keep;
        if(stack.is(ItemTags.LOGS_THAT_BURN) || stack.is(ItemTags.COALS) || stack.is(Items.STICK))keep=16;
        else if(stack.is(ItemTags.PLANKS) || stack.is(Items.GRAVEL))keep=32;
        else if(stack.is(Items.CRAFTING_TABLE))keep=1;
        else if(stack.is(Items.FURNACE))keep=2;
        else if(wanted.is(Items.ENDER_EYE) && stack.is(Items.ENDER_PEARL))keep=Expedition.EYES;
        else if((wanted.is(Items.ENDER_EYE) || wanted.is(Items.ENDER_PEARL)) &&
                (stack.is(Items.BLAZE_POWDER) || stack.is(Items.BLAZE_ROD)))keep=32;
        else return false;
        for(var other:inv.getNonEquipmentItems()){
            if(other==stack || !other.is(stack.getItem()) || !plain(other))continue;
            keep-=other.getCount();
            if(keep<=0)return true;
        }
        return false;
    }

    private int disposable(ItemStack wanted) {
        boolean routine=wanted.isEmpty();
        boolean endStock=wanted.is(Items.END_STONE) && bag.bot.level().dimension()==net.minecraft.world.level.Level.END &&
                bag.link!=null && bag.link.running() && inv.countItem(Items.END_STONE)<24;
        int keepBlocks=routine?128:32,keepCrafting=routine?64:16;
        int blocks=0,stone=0,smooth=0,bricks=0;
        for(var s:inv.getNonEquipmentItems())if(plain(s)){
            if(STONE.contains(s.getItem())){stone+=s.getCount();blocks+=s.getCount();}
            else if(RUBBLE.contains(s.getItem()))blocks+=s.getCount();
            if(s.is(Items.STONE))smooth+=s.getCount();
            if(s.is(Items.NETHER_BRICKS))bricks+=s.getCount();
        }
        int best=-1,score=Integer.MAX_VALUE;
        for(int i=N-1;i>=0;i--){
            var s=inv.getItem(i);
            if(i==inv.getSelectedSlot() || bag.busy(i) || !plain(s) || s.is(wanted.getItem()))continue;
            int rank;
            if(clutter(s))rank=0;
            else if(s.is(Items.NETHER_BRICKS) && bricks-s.getCount()>=128)rank=1;
            else if(s.is(Items.STONE) && smooth-s.getCount()>=128)rank=1;
            else if(RUBBLE.contains(s.getItem()) && blocks-s.getCount()>=keepBlocks)rank=2;
            else if(STONE.contains(s.getItem()) && stone-s.getCount()>=keepCrafting && blocks-s.getCount()>=keepBlocks)rank=3;
            else if((priority(wanted) || endStock) && spareBasic(s,wanted))rank=priority(s)?5:4;
            else continue;
            int value=rank*100+s.getCount();
            if(value<score){score=value;best=i;}
        }
        return best;
    }

    // Only evict for supplies still needed. A pile of pearls on the floor
    // must leave space for the eyes we are about to craft from them.
    private boolean enough(ItemStack stack) {
        if(bag.link==null || !bag.link.running())return false;
        if(stack.is(Items.OBSIDIAN))return inv.countItem(Items.OBSIDIAN)>=10;
        int eyes=inv.countItem(Items.ENDER_EYE);
        if(stack.is(Items.ENDER_PEARL))return eyes+inv.countItem(Items.ENDER_PEARL)>=Expedition.EYES;
        if(stack.is(Items.BLAZE_ROD) || stack.is(Items.BLAZE_POWDER))
            return eyes+inv.countItem(Items.BLAZE_POWDER)>=Expedition.EYES;
        return eyes>=Expedition.EYES;
    }

    boolean makeRoom(ItemStack wanted){
        if(wanted.isEmpty() || inv.getFreeSlot()>=0 || inv.getSlotWithRemainingSpace(wanted)>=0)return true;
        if(!eligible() || clutter(wanted) || priority(wanted) && enough(wanted))return false;
        if(compact())return true;
        int slot=disposable(wanted);
        if(bag.link!=null && bag.link.active() && bag.link.mode()!=SupplyLink.Mode.FULL){
            if(slot>=0 && bag.link.store(bag,slot))return true;
            // Try a plain supply instead if there is no spare rubble.
            for(int i=N-1;i>=0;i--){
                var stack=inv.getItem(i);
                if(i==inv.getSelectedSlot() || !SupplyLink.supply(stack) || stack.is(wanted.getItem()))continue;
                if(bag.link.store(bag,i))return true;
                // A full group may still have a partial stack of some other item.
            }
        }
        return drop(slot,wanted);
    }

    private boolean drop(int slot,ItemStack wanted){
        var clock=schedule();
        int now=bag.bot.level().getServer().getTickCount();
        // A rod and a pearl may land in the same tick. Share a short
        // cooldown per goal item so neither blocks the other's pickup.
        boolean urgent=priority(wanted);
        if(slot<0 || now<(urgent?clock.nextPriority.getOrDefault(wanted.getItem(),0):clock.nextDrop))return false;
        ItemStack extra=inv.removeItemNoUpdate(slot);
        ItemEntity drop=bag.bot.drop(extra,false,false);
        if(drop==null){inv.setItem(slot,extra);inv.setChanged();return false;}
        // Follow mode looks straight at the owner. Cancel the forward throw
        // so the owner can decide whether to walk over and recover the stack.
        drop.setDeltaMovement(0,0,0);
        drop.addTag(LEFT);
        drop.setPickUpDelay(20);
        inv.setChanged();clock.nextDrop=now+18;
        if(urgent)clock.nextPriority.put(wanted.getItem(),now+4);
        if(bag.link!=null)bag.link.dirty();
        AstraPlay.note(bag.bot.getPlainTextName()+" • Dropped "+extra.getCount()+" "+extra.getItemName().getString()+
            (wanted.isEmpty()?" to make room":" for "+wanted.getItemName().getString()));
        return true;
    }

    private void reserveSpace(){
        if(bag.link==null || !bag.link.running())return;
        var clock=schedule();
        int now=bag.bot.level().getServer().getTickCount();
        if(now<clock.nextCheck || now<clock.nextDrop)return;
        clock.nextCheck=now+8;
        if(!compact())drop(disposable(ItemStack.EMPTY),ItemStack.EMPTY);
    }

    // Finish a targeted pickup in the same server tick that frees its
    // slot. Otherwise another miner's rubble can fill it before the next
    // inventory scan. Vanilla still checks pickup delay and ownership.
    boolean withinReach(ItemEntity entity) {
        return entity.level()==bag.bot.level() &&
                bag.bot.getBoundingBox().inflate(1,.5,1).intersects(entity.getBoundingBox());
    }
    boolean takePriority(ItemEntity entity) {
        if(!eligible() || !entity.isAlive() || entity.hasPickUpDelay() || left(entity) ||
                entity.isInLava() || !withinReach(entity))return false;
        var stack=entity.getItem();
        if(!priority(stack) || enough(stack) || !makeRoom(stack))return false;
        int count=stack.getCount();
        entity.playerTouch(bag.bot);
        return !entity.isAlive() || entity.getItem().getCount()<count;
    }

    void checkNearby(){
        if(!eligible() || look>bag.bot.tickCount)return;
        look=bag.bot.tickCount+8;
        int free=0;
        for(int i=0;i<N;i++)if(inv.getItem(i).isEmpty() && ++free>=2)return;
        var box=bag.bot.getBoundingBox();
        var nearby=bag.bot.level().getEntitiesOfClass(ItemEntity.class,box.inflate(1.25,.65,1.25));
        // Claim the freed slot before nearby rubble does. Only touch items
        // within normal player reach, respecting vanilla pickup ownership.
        var reach=box.inflate(1,.5,1);
        boolean urgent=false;
        for(var entity:nearby) {
            if(!entity.isAlive() || !priority(entity.getItem()) || entity.hasPickUpDelay() ||
                    left(entity) || entity.isInLava() || !reach.intersects(entity.getBoundingBox()))continue;
            if(enough(entity.getItem()))continue;
            urgent=true;
            takePriority(entity);
        }
        if(urgent)return;
        if(backoff>bag.bot.tickCount)return;
        reserveSpace();
        if(inv.getFreeSlot()>=0)return;
        for(var entity:nearby){
            if(!entity.isAlive() || entity.hasPickUpDelay() || left(entity) || entity.isInLava())continue;
            var stack=entity.getItem();
            if(stack.isEmpty() || priority(stack) || RUBBLE.contains(stack.getItem()) || STONE.contains(stack.getItem()) ||
                    clutter(stack) || inv.getSlotWithRemainingSpace(stack)>=0)continue;
            if(!SupplyLink.supply(stack) && !Bag.edible(stack) && !stack.isDamageableItem() && !stack.is(Items.WATER_BUCKET) &&
               !stack.is(Items.LAVA_BUCKET) && !stack.is(Items.BUCKET) && !stack.is(Items.EMERALD))continue;
            if(!makeRoom(stack))backoff=bag.bot.tickCount+24;
            return;
        }
    }
}
