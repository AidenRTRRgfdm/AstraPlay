package dev.astraplay;

import java.util.ArrayList;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Vanilla five-row container backed by the real bot equipment and inventory slots.
 * Both directions, including shift-click and dragging, use vanilla transfer transactions.
 * No copy of a player's items is retained when a window closes.
 */
final class BotPack extends AbstractContainerMenu implements PackWindow {
    private static final int END=45;
    private final Session session;
    private final Avatar actor;
    private final boolean spectator;
    private final SimpleContainer divider=new SimpleContainer(4);

    @Override public boolean belongs(Session s){return session==s;}
    static void open(Session s,String name) {open(s,name,false);}
    static void open(Session s,String name,boolean all) {
        ServerPlayer bot=s.named(name);
        if(!(bot instanceof Avatar a) || !bot.isAlive()) {s.message("Select a live bot from Edit bots.");return;}
        boolean readOnly=s.owner.isSpectator();
        if(s.owner.containerMenu!=s.owner.inventoryMenu) {s.message("Close the other inventory first.");return;}
        if(!readOnly)s.preparePack();
        var title=Component.literal((all?"All bots":a.getPlainTextName())+(readOnly?"  /  View only":a.shared==null?"  /  Gear and pack":"  /  Shared"));
        var menu=new SimpleMenuProvider((id,inv,who)->new BotPack(id,inv,s,a),title);
        if(s.owner.openMenu(menu).isPresent())AstraPlay.note("Opened "+a.getPlainTextName()+" inventory");
    }

    private BotPack(int id,Inventory owner,Session session,Avatar avatar) {
        super(MenuType.GENERIC_9x5,id);
        this.session=session;this.actor=avatar;this.spectator=session.owner.isSpectator();
        EquipmentSlot[] gear={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
        for(int x=0;x<4;x++)botSlot(gear[x].getIndex(Inventory.INVENTORY_SIZE),x,0,gear[x]);
        for(int x=0;x<4;x++) {
            ItemStack pane=new ItemStack(Items.GRAY_STAINED_GLASS_PANE);
            pane.set(DataComponents.CUSTOM_NAME,Component.literal("← Armor    •    Offhand →"));
            divider.setItem(x,pane);
            addSlot(new Slot(divider,x,8+18*(x+4),18){
                @Override public boolean mayPlace(ItemStack stack){return false;}
                @Override public boolean mayPickup(Player player){return false;}
            });
        }
        botSlot(Inventory.SLOT_OFFHAND,8,0,EquipmentSlot.OFFHAND);
        for(int row=1;row<=3;row++)for(int x=0;x<9;x++)botSlot(9*row+x,x,row,null);
        for(int x=0;x<9;x++)botSlot(x,x,4,null);
        addStandardInventorySlots(owner,8,121);
        updatePicks();
    }

    // This locked pane can report the selected miner's uses without sending
    // a different, withdrawable pickaxe to each client.
    private void updatePicks() {
        if(actor.shared==null)return;
        var lines=new ArrayList<Component>();
        var inv=actor.getInventory();
        for(int i=0;i<Inventory.INVENTORY_SIZE;i++) {
            var tool=inv.getItem(i);
            if(!tool.is(ItemTags.PICKAXES) || !tool.isDamageableItem())continue;
            int max=tool.getMaxDamage(),left=max-actor.shared.used(actor,tool);
            var label=Component.literal((i<9?"Hotbar "+(i+1):"Pack "+(i-8))+" · ")
                    .append(tool.getHoverName()).append(" · "+(left>0?left+" / "+max:"Broken"));
            lines.add(label.withStyle(left>0?ChatFormatting.WHITE:ChatFormatting.RED));
        }
        var pane=new ItemStack(lines.isEmpty()?Items.GRAY_STAINED_GLASS_PANE:Items.CYAN_STAINED_GLASS_PANE);
        pane.set(DataComponents.CUSTOM_NAME,Component.literal(lines.isEmpty()?"← Armor    •    Offhand →":
                actor.getPlainTextName()+" · Pickaxe durability"));
        if(!lines.isEmpty())pane.set(DataComponents.LORE,new ItemLore(lines));
        divider.setItem(0,pane);
    }
    @Override public void clicked(int index,int button,ClickType type,Player player) {
        var pack=actor.shared;
        if(pack==null){super.clicked(index,button,type,player);return;}
        var cursor=getCarried();
        var slot=index>=0 && index<END?getSlot(index):null;
        var from=slot==null?ItemStack.EMPTY:slot.getItem();
        super.clicked(index,button,type,player);
        if(slot!=null && type==ClickType.PICKUP) {
            pack.moved(from,getCarried());
            pack.moved(cursor,slot.getItem());
        }
        updatePicks();
    }
    @Override public void broadcastChanges() {
        if(spectator && actor.tickCount%10==0)updatePicks();
        super.broadcastChanges();
    }

    private void botSlot(int index,int x,int row,EquipmentSlot equipment) {
        addSlot(new Slot(actor.getInventory(),index,8+18*x,18+row*18) {
            private boolean locked(){return actor.practice && Bag.isPractice(getItem());}
            @Override public boolean mayPickup(Player who) {return !spectator && !locked() && who==session.owner;}
            @Override public boolean mayPlace(ItemStack stack) {
                return !spectator && !locked() && !Bag.isPractice(stack) && (equipment==null || equipment==EquipmentSlot.OFFHAND ||
                    actor.getEquipmentSlotForItem(stack)==equipment);
            }
            @Override public int getMaxStackSize(){return equipment!=null && equipment!=EquipmentSlot.OFFHAND?1:super.getMaxStackSize();}
        });
    }
    @Override public boolean stillValid(Player player) {
        return player==session.owner && player.isSpectator()==spectator && actor.isAlive() && !actor.isRemoved() && player.isAlive() &&
                AstraPlay.namedBot(actor.level().getServer(),actor.getPlainTextName())==actor;
    }
    @Override public ItemStack quickMoveStack(Player who,int index) {
        if(spectator || !stillValid(who) || index<0 || index>=slots.size())return ItemStack.EMPTY;
        Slot from=slots.get(index);
        if(!from.hasItem() || !from.mayPickup(who))return ItemStack.EMPTY;
        ItemStack stack=from.getItem(),original=stack.copy();
        if(index<END) {
            if(!moveItemStackTo(stack,END,slots.size(),true))return ItemStack.EMPTY;
        } else {
            if(Bag.isPractice(stack))return ItemStack.EMPTY;
            boolean outfitted=false;
            if(!stack.isStackable())for(int i=0;i<4;i++) {
                Slot equip=slots.get(i);
                if(!equip.hasItem() && equip.mayPlace(stack)) {outfitted=moveItemStackTo(stack,i,i+1,false);break;}
            }
            if(!outfitted && !moveItemStackTo(stack,9,END,false))return ItemStack.EMPTY;
        }
        if(stack.isEmpty())from.setByPlayer(ItemStack.EMPTY);
        else from.setChanged();
        from.onTake(who,stack);
        return original;
    }
    @Override public void removed(Player player) {
        super.removed(player);
        actor.getInventory().setChanged();
        if(!spectator)session.afterPack();
    }
}
