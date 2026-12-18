package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/**
 * A group can share the inventories it already owns. Nothing is cloned into
 * a second storage area. A reference is only an address, and every withdrawal
 * rechecks the actual stack on the server thread.
 */
final class SupplyLink {
    enum Mode {
        OFF("Separate","off"), BOTS("Bots only","bots"), ALL("Bots + me","all"), FULL("One inventory","full");
        final String label,verb;
        Mode(String label,String verb){this.label=label;this.verb=verb;}
    }
    record Source(Inventory inventory,int slot) {
        ItemStack item(){return inventory.getItem(slot);}
        ItemStack take(int count){
            var taken=inventory.removeItem(slot,count);
            inventory.setChanged();
            return taken;
        }
    }

    private static final Set<Item> MATERIALS=Set.of(
        Items.STICK,Items.IRON_INGOT,Items.RAW_IRON,Items.FLINT,Items.GRAVEL,Items.DIAMOND,
        Items.OBSIDIAN,Items.ENDER_PEARL,Items.ENDER_EYE,Items.BLAZE_ROD,Items.BLAZE_POWDER,
        Items.FEATHER,Items.STRING,Items.ARROW,Items.WHEAT,Items.HAY_BLOCK,Items.CRAFTING_TABLE,
        Items.FURNACE,Items.DIRT,Items.NETHERRACK,Items.STONE,Items.TUFF,Items.ANDESITE,Items.GRANITE,
        Items.DIORITE,Items.SAND,Items.SANDSTONE,Items.GOLD_INGOT,Items.RAW_GOLD,Items.GOLD_NUGGET);
    static final Mode DEFAULT=Mode.FULL;
    final FortressRoute fortresses=new FortressRoute();
    final StrongholdTravel.Search strongholds=new StrongholdTravel.Search();
    private final Session group;
    private Mode mode=Mode.OFF;
    private FullInventory full;
    private Gear.Mode sharedGear=Gear.Mode.AUTO;

    void joined(Avatar bot,Gear gear) {
        if(full==null)return;
        full.attach(bot);gear.mode=sharedGear;
    }
    void gear(Gear.Mode mode) {
        sharedGear=mode;
        for(var bot:group.actors())if(bot instanceof Avatar a && a.shared==full)group.gear(bot).mode=mode;
    }
    private final List<Source> index=new ArrayList<>();
    private int indexedAt=Integer.MIN_VALUE;
    private int spent;
    SupplyLink(Session group){this.group=group;}
    Mode mode(){return mode;}
    // Short lease for a shared furnace job. A fallen or reassigned worker
    // cannot hold up the team, and separate inventories stay independent.
    private ServerPlayer smelter;
    private Smelting batch;
    private int smeltUntil;
    // Jobs load before the shared pack. Reserve a restored batch for its worker.
    void restoreSmelt(ServerPlayer bot,Smelting job){
        if(full==null && batch==null && bot instanceof Avatar){
            smelter=bot;batch=job;smeltUntil=bot.level().getServer().getTickCount()+45;
        }
    }
    boolean claimSmelt(ServerPlayer bot,Smelting job) {
        if(full==null || !includes(bot))return true;
        int now=bot.level().getServer().getTickCount();
        if(smelter!=null && smelter!=bot && now<smeltUntil && smelter.isAlive() && !smelter.isRemoved())return false;
        // Give a nearby runner the first chance, even if a distant runner ticks first.
        // A missing or unreachable furnace must not hold the group indefinitely.
        if(batch!=null && batch!=job && batch.busy() &&
                (job.busy() || !job.takeOver(batch)) && now<smeltUntil+40)return false;
        smelter=bot;batch=job;smeltUntil=now+45;return true;
    }
    boolean running(){return group.runner!=null;}
    boolean active(){return mode!=Mode.OFF;}
    int spent(){return spent;}
    private List<Avatar> participants() {
        return group.actors().stream().filter(p->p!=group.owner && p instanceof Avatar a && !a.practice &&
                a.isAlive() && !a.isRemoved()).map(Avatar.class::cast).toList();
    }
    CompoundTag saveLink() {
        var tag=new CompoundTag();
        tag.putString("mode",mode.name());
        tag.putString("gear",sharedGear.name());
        tag.putInt("spent",spent);
        if(full!=null)for(var keeper:participants())if(keeper.shared==full) {
            tag.store("keeper",UUIDUtil.CODEC,keeper.getUUID());
            tag.put("wear",full.saveWear(keeper.getInventory()));
            break;
        }
        return tag;
    }
    void loadLink(CompoundTag tag) {
        var saved=TaskState.choice(tag,"mode",Mode.class,tag.contains("keeper")?Mode.FULL:Mode.OFF);
        sharedGear=TaskState.choice(tag,"gear",Gear.Mode.class,Gear.Mode.AUTO);
        spent=TaskState.number(tag,"spent",Integer.MAX_VALUE);
        if(group.mode.duel() || saved==Mode.ALL && AstraPlay.otherPack(group))saved=Mode.OFF;
        if(saved==Mode.FULL) {
            var bots=participants();
            full=new FullInventory();
            // Only the keeper's player data contains the shared pack.
            // Attach every other actor to that storage without merging copies.
            if(!bots.isEmpty()) {
                var id=tag.read("keeper",UUIDUtil.CODEC).orElseThrow();
                var keeper=bots.stream().filter(b->b.getUUID().equals(id)).findFirst().orElseThrow();
                if(!full.merge(List.of(keeper)))throw new IllegalStateException("Could not restore shared inventory");
                for(var bot:bots)if(bot!=keeper)full.attach(bot);
                full.loadWear(keeper.getInventory(),tag.getCompoundOrEmpty("wear"));
                gear(sharedGear);
            }
        }
        // Loading must not reset work or paths via the live link-switch menu.
        if(full==null){smelter=null;batch=null;smeltUntil=0;}
        mode=saved;dirty();
    }
    void set(Mode value) {
        if(group.mode.duel()){group.message("Practice and duel inventories stay separate.");return;}
        if(value==Mode.ALL && !survival()){
            group.message("Use Survival to share your backpack.");return;
        }
        if(value==Mode.ALL && AstraPlay.otherPack(group)){
            group.message("Disconnect your backpack from the other group first.");return;
        }
        if(value!=mode && (value==Mode.FULL || mode==Mode.FULL)) {
            if(group.owner.containerMenu instanceof PackWindow window && window.belongs(group)) {
                group.message("Close the bot inventory before changing its link.");return;
            }
            if(value==Mode.FULL) {
                var actors=participants();
                var pack=new FullInventory();
                if(!pack.merge(actors)) {
                    group.message("Not enough space for one inventory. Free some slots first. Nothing moved.");return;
                }
                full=pack;
                gear(actors.isEmpty()?Gear.Mode.AUTO:group.gear(actors.getFirst()).mode);
            } else {
                full.unlink(group.a);full=null;
            }
            smelter=null;batch=null;smeltUntil=0;
            group.afterPack();
        }
        mode=value;dirty();
        group.message("Inventories • "+mode.label);
    }
    void dirty(){index.clear();indexedAt=Integer.MIN_VALUE;}
    private boolean survival(){
        return group.owner.isAlive() && !group.owner.isRemoved() &&
            group.owner.gameMode.getGameModeForPlayer()==GameType.SURVIVAL;
    }
    private boolean hostOpen(){
        return mode==Mode.ALL && survival() && group.owner.containerMenu==group.owner.inventoryMenu;
    }
    boolean includes(ServerPlayer bot){
        return active() && (bot instanceof Avatar a && !a.practice && bot!=group.owner || bot==group.owner && hostOpen());
    }
    static boolean simple(ItemStack s){
        return !s.isEmpty() && s.getComponentsPatch().isEmpty() && !s.isEnchanted();
    }
    static boolean supply(ItemStack s) {
        return simple(s) && s.isStackable() && (MATERIALS.contains(s.getItem()) || OreSupply.ore(s) ||
            s.is(ItemTags.LOGS_THAT_BURN) || s.is(ItemTags.PLANKS) || s.is(ItemTags.COALS) ||
            s.is(ItemTags.STONE_TOOL_MATERIALS) || Bag.edible(s) && !s.is(Items.GOLDEN_APPLE)
                && !s.is(Items.ENCHANTED_GOLDEN_APPLE));
    }
    private boolean usable(Source s) {
        Inventory inv=s.inventory();
        if(!(inv.player instanceof ServerPlayer p) || !p.isAlive() || p.isRemoved())return false;
        if(p==group.owner && (!hostOpen() || Inventory.isHotbarSlot(s.slot())))return false;
        if(p.isUsingItem() && (inv.getSelectedSlot()==s.slot() ||
                p.getUseItem().is(Items.BOW) && s.item().is(Items.ARROW)))return false;
        return supply(s.item());
    }

    private void scan(ServerPlayer actor) {
        if(!includes(actor) || !actor.isAlive() || actor.isRemoved())return;
        var inv=actor.getInventory();
        for(int i=actor==group.owner?9:0;i<Inventory.INVENTORY_SIZE;i++)
            if(supply(inv.getItem(i)))index.add(new Source(inv,i));
    }
    private void ensureIndex(){
        int now=group.owner.level().getServer().getTickCount();
        if(now==indexedAt)return;
        index.clear();
        for(var p:group.actors())if(p!=group.owner)scan(p);
        if(hostOpen())scan(group.owner);
        indexedAt=now;
    }
    int count(Bag bag,Predicate<ItemStack> wanted){
        if(full!=null || !includes(bag.bot))return 0;
        ensureIndex();
        int total=0;
        for(var s:index)if(s.inventory()!=bag.inv && !s.item().isEmpty() && wanted.test(s.item()) && usable(s))
            total+=s.item().getCount();
        return total;
    }
    Source match(Bag bag,Predicate<ItemStack> wanted,Map<Source,Integer> held) {
        if(full!=null || !includes(bag.bot))return null;
        ensureIndex();
        for(var s:index){
            if(s.inventory()==bag.inv || s.item().isEmpty() || !wanted.test(s.item()) || !usable(s))continue;
            if(s.item().getCount()>held.getOrDefault(s,0))return s;
        }
        return null;
    }
    void consumed(Bag bag,int n){
        if(n>0) {
            spent+=n;
            if(spent<=8 || spent%64<n)AstraPlay.note(bag.bot.getPlainTextName()+" • Used "+n+" shared items");
        }
        dirty();
    }

    // Called for physical interactions, e.g. eating, placing or loading a
    // furnace. Recipes can instead consume the inputs at their original slots.
    int withdraw(Bag bag,Predicate<ItemStack> wanted){
        if(!includes(bag.bot))return -1;
        Source src=match(bag,wanted,Map.of());
        if(src==null)return -1;
        ItemStack input=src.item();
        int target=destination(bag.inv,input,1);
        if(target<0 && bag.makeRoom(input))target=destination(bag.inv,input,1);
        if(target<0 || !usable(src) || src.item()!=input)return -1;
        int amount=OreSupply.iron(input)?Math.min(8,input.getCount()):1;
        var existing=bag.inv.getItem(target);
        if(!existing.isEmpty())amount=Math.min(amount,existing.getMaxStackSize()-existing.getCount());
        if(amount<1)return -1;
        var part=src.take(amount);
        if(existing.isEmpty())bag.inv.setItem(target,part);
        else existing.grow(part.getCount());
        bag.inv.setChanged();consumed(bag,amount);
        return target;
    }

    private static int destination(Inventory inv,ItemStack stack,int count){
        int empty=-1;
        for(int i=0;i<Inventory.INVENTORY_SIZE;i++){
            var here=inv.getItem(i);
            if(here.isEmpty()){if(empty<0)empty=i;continue;}
            if(here.getMaxStackSize()-here.getCount()>=count && ItemStack.isSameItemSameComponents(stack,here))return i;
        }
        return empty;
    }
    // Several partial stacks may have enough room together. Collect addresses
    // first so a failed move never leaves a half-emptied source slot.
    static final class StackMove {
        private final Source from;
        private final List<Source> slots=new ArrayList<>();
        private int missing;

        StackMove(Inventory inventory,int slot) {
            from=new Source(inventory,slot);
            missing=from.item().getCount();
        }

        boolean tryStore(Inventory target) {
            var stack=from.item();
            int empty=-1;
            for(int i=0;i<Inventory.INVENTORY_SIZE;i++){
                if(target==from.inventory() && i==from.slot())continue;
                if(i==target.getSelectedSlot() && (target==from.inventory() || target.player.isUsingItem()))continue;
                var old=target.getItem(i);
                if(old.isEmpty()){if(empty<0)empty=i;continue;}
                int room=old.getMaxStackSize()-old.getCount();
                if(room<=0 || !ItemStack.isSameItemSameComponents(stack,old))continue;
                slots.add(new Source(target,i));
                missing-=room;
                if(missing<=0)break;
            }
            if(missing>0){
                if(empty<0)return false;
                slots.add(new Source(target,empty));
            }
            var moving=from.inventory().removeItemNoUpdate(from.slot());
            for(var slot:slots){
                var old=slot.item();
                if(old.isEmpty())slot.inventory().setItem(slot.slot(),moving);
                else {
                    int amount=Math.min(moving.getCount(),old.getMaxStackSize()-old.getCount());
                    old.grow(amount);
                    moving.shrink(amount);
                }
                slot.inventory().setChanged();
            }
            from.inventory().setChanged();
            return true;
        }
    }

    // Never fill the host's free slots with the bots' overflow.
    boolean store(Bag from,int slot){
        if(full!=null || !includes(from.bot))return false;
        ItemStack stack=from.inv.getItem(slot);
        if(stack.isEmpty() || from.bot.isUsingItem() && from.bot.getUseItem().is(Items.BOW) && stack.is(Items.ARROW))return false;
        var move=new StackMove(from.inv,slot);
        var label=stack.getItemName();
        for(var p:group.actors()){
            if(!(p instanceof Avatar) || p==from.bot || p==group.owner || !p.isAlive() || p.isRemoved())continue;
            if(!move.tryStore(p.getInventory()))continue;
            dirty();
            AstraPlay.note(from.bot.getPlainTextName()+" • Moved "+label.getString()+" into linked packs");
            return true;
        }
        return false;
    }
}
