package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import java.util.Comparator;

/** Equips actual survival stacks and keeps the old piece, even in a full pack. */
final class Gear {
    enum Mode { AUTO, FULL, MANUAL }
    private static final EquipmentSlot[] SLOTS={EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.HEAD,EquipmentSlot.FEET};
    final Worker w;
    final ServerPlayer bot;
    final Bag bag;
    Mode mode=Mode.AUTO;
    private int nextScan, nextLook, chaseUntil;
    private ItemEntity chasing;

    Gear(Worker w){this.w=w;bot=w.bot;bag=w.bag;}

    static boolean locked(ItemStack s) {
        return !s.isEmpty() && (Bag.isPractice(s) || EnchantmentHelper.has(s,EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE));
    }

    private static EquipmentSlot type(ItemStack s) {
        if(s.is(ItemTags.HEAD_ARMOR))return EquipmentSlot.HEAD;
        if(s.is(ItemTags.CHEST_ARMOR))return EquipmentSlot.CHEST;
        if(s.is(ItemTags.LEG_ARMOR))return EquipmentSlot.LEGS;
        if(s.is(ItemTags.FOOT_ARMOR))return EquipmentSlot.FEET;
        return null;
    }

    private double score(ItemStack stack,EquipmentSlot slot) {
        if(stack.isEmpty())return 0;
        double[] points={0.1};
        stack.forEachModifier(slot,(attribute,modifier)->{
            if(attribute.equals(Attributes.ARMOR))points[0]+=modifier.amount();
            if(attribute.equals(Attributes.ARMOR_TOUGHNESS))points[0]+=0.32*modifier.amount();
            if(attribute.equals(Attributes.KNOCKBACK_RESISTANCE))points[0]+=modifier.amount();
        });
        if(stack.isEnchanted())points[0]+=0.7;
        if(stack.isDamageableItem())points[0]+=0.05*(stack.getMaxDamage()-stack.getDamageValue())/stack.getMaxDamage();
        return points[0];
    }

    private boolean mayChange(EquipmentSlot slot) {
        var old=bot.getItemBySlot(slot);
        return old.isEmpty() || bot instanceof Avatar && type(old)==slot && !locked(old);
    }

    private boolean wants(ItemStack candidate) {
        if(candidate.getCount()!=1 || locked(candidate))return false;
        if(candidate.is(Items.SHIELD))return bot.getOffhandItem().isEmpty();
        var slot=type(candidate);
        return slot!=null && mayChange(slot) && bot.getEquipmentSlotForItem(candidate)==slot &&
                score(candidate,slot)>score(bot.getItemBySlot(slot),slot)+0.001;
    }

    void tick() {
        if(mode==Mode.MANUAL || bot.tickCount<nextScan || bot.isUsingItem())return;
        nextScan=bot.tickCount+10;
        equip();
    }

    void equip() {
        if(mode==Mode.MANUAL || bot.isUsingItem())return;
        for(var slot:SLOTS) {
            if(!mayChange(slot))continue;
            int best=-1;
            var old=bot.getItemBySlot(slot);
            double top=score(old,slot);
            for(int i=0;i<Inventory.INVENTORY_SIZE;i++) {
                ItemStack s=bag.inv.getItem(i);
                if(s.getCount()!=1 || type(s)!=slot || locked(s) || bot.getEquipmentSlotForItem(s)!=slot)continue;
                double value=score(s,slot);
                if(value>top+0.001) {top=value;best=i;}
            }
            if(best<0)continue;
            ItemStack next=bag.inv.removeItem(best,1);
            bot.setItemSlot(slot,next);
            if(!old.isEmpty())bag.inv.setItem(best,old);
            bag.inv.setChanged();
            AstraPlay.note((bot instanceof Avatar?bot.getPlainTextName():"You")+" equipped "+next.getItemName().getString());
        }
        if(bot.getOffhandItem().isEmpty()) {
            int i=bag.find(s->s.is(Items.SHIELD) && !locked(s));
            if(i>=0){bot.setItemSlot(EquipmentSlot.OFFHAND,bag.inv.removeItem(i,1));bag.inv.setChanged();}
        }
    }

    /** Walk over reachable drops. Never break terrain to get a dropped upgrade. */
    boolean nearby() {
        if(mode==Mode.MANUAL || !(bot instanceof Avatar a) || a.practice || bot.isUsingItem())return false;
        int t=bot.tickCount;
        if(chasing!=null && (!chasing.isAlive() || chasing.level()!=bot.level() || !wants(chasing.getItem())
            || bot.distanceToSqr(chasing)>49 || t>chaseUntil)) {chasing=null;nextLook=t+32;}
        if(chasing==null && t>=nextLook) {
            nextLook=t+10;
            chasing=bot.level().getEntitiesOfClass(ItemEntity.class,bot.getBoundingBox().inflate(5,1.2,5),
                e->e.isAlive() && !e.isInLava() && wants(e.getItem()) && bot.hasLineOfSight(e))
                .stream().min(Comparator.comparingDouble(e->bot.distanceToSqr(e))).orElse(null);
            chaseUntil=t+52;
        }
        if(chasing==null)return false;
        if(!chasing.hasPickUpDelay() && bot.distanceToSqr(chasing)<5 && !bag.makeRoom(chasing.getItem())){
            chasing=null;nextLook=t+24;return false;
        }
        w.action="Picking up "+chasing.getItem().getItemName().getString();
        if(bot.distanceToSqr(chasing)<0.65)return true;
        if(w.nav.go(chasing.blockPosition(),0.25))return true;
        chasing=null;nextLook=t+50;return false;
    }
}
