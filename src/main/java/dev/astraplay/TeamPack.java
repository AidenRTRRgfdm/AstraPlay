package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A vanilla chest screen, with four rows backed directly by the real inventory
 * slots of the selected team. Sorting rearranges addresses, never the items.
 * The host inventory is shown once at the bottom and never mirrored above. */
final class TeamPack extends AbstractContainerMenu implements PackWindow {
    private static final int ROWS=36,END=45;
    private final Session session;
    private final boolean spectator;
    private final List<ServerPlayer> members;
    private final SimpleContainer buttons=new SimpleContainer(9);
    private final List<SupplyLink.Source> cells=new ArrayList<>();
    private int page;
    private boolean individual;

    @Override public boolean belongs(Session s){return s==session;}
    static void open(Session s){
        if(s.mode.duel()){s.message("Open each practice pack separately.");return;}
        var team=s.actors().stream().filter(p->p instanceof Avatar a && !a.practice && a.isAlive() && !p.isRemoved() && p!=s.owner).toList();
        if(team.isEmpty()){s.message("Add a living teammate first.");return;}
        if(s.supplies.mode()==SupplyLink.Mode.FULL){BotPack.open(s,team.getFirst().getPlainTextName(),true);return;}
        if(s.owner.containerMenu!=s.owner.inventoryMenu){s.message("Close the other inventory first.");return;}
        if(!s.owner.isSpectator())s.preparePack();
        String title="All packs • "+(s.owner.isSpectator()?"View only":s.supplies.mode().label);
        var menu=new SimpleMenuProvider((id,inv,who)->new TeamPack(id,inv,s,team),Component.literal(title));
        if(s.owner.openMenu(menu).isPresent())AstraPlay.note("Opened "+team.size()+" packs");
    }

    private TeamPack(int id,Inventory owner,Session group,List<ServerPlayer> actors) {
        super(MenuType.GENERIC_9x5,id);
        session=group;members=actors;spectator=group.owner.isSpectator();
        order(false);
        for(int i=0;i<ROWS;i++)addSlot(cell(i));
        for(int i=0;i<9;i++)addSlot(new Slot(buttons,i,8+i*18,90){
            @Override public boolean mayPlace(ItemStack s){return false;}
            @Override public boolean mayPickup(Player p){return false;}
        });
        addStandardInventorySlots(owner,8,121);
        drawBar();
    }

    private void order(boolean byBot){
        individual=byBot;page=0;cells.clear();
        var empty=new ArrayList<SupplyLink.Source>();
        for(var bot:members)for(int i=0;i<ROWS;i++){
            var slot=new SupplyLink.Source(bot.getInventory(),(i+9)%ROWS);
            if(!byBot && slot.item().isEmpty())empty.add(slot);
            else cells.add(slot);
        }
        cells.addAll(empty);
    }
    private Slot cell(int n){
        var src=cells.get(page*ROWS+n);
        return new Slot(src.inventory(),src.slot(),8+(n%9)*18,18+(n/9)*18){
            @Override public boolean mayPickup(Player p){return !spectator && p==session.owner && !Bag.isPractice(getItem());}
            @Override public boolean mayPlace(ItemStack s){return !spectator && !Bag.isPractice(s) && !Bag.isPractice(getItem());}
        };
    }
    private void button(int n,Item item,String label){
        var icon=new ItemStack(item);
        icon.set(DataComponents.CUSTOM_NAME,Component.literal(label));
        buttons.setItem(n,icon);
    }
    private void drawBar(){
        int last=members.size()-1;
        button(0,page>0?Items.SPECTRAL_ARROW:Items.GRAY_STAINED_GLASS_PANE,"First page");
        button(1,page>0?Items.PAPER:Items.GRAY_STAINED_GLASS_PANE,"Back 10 pages");
        button(2,page>0?Items.ARROW:Items.GRAY_STAINED_GLASS_PANE,"Previous page");
        button(3,Items.CHEST,"Show all items first • Refresh");
        button(4,Items.COMPASS,(individual?members.get(page).getPlainTextName():"All items")+" • Page "+(page+1)+" / "+members.size());
        button(5,Items.PLAYER_HEAD,"Show one bot per page");
        button(6,page<last?Items.ARROW:Items.GRAY_STAINED_GLASS_PANE,"Next page");
        button(7,page<last?Items.PAPER:Items.GRAY_STAINED_GLASS_PANE,"Forward 10 pages");
        button(8,page<last?Items.SPECTRAL_ARROW:Items.GRAY_STAINED_GLASS_PANE,"Last page");
    }
    private void navigate(int key){
        int last=members.size()-1;
        switch(key){
            case 0 -> page=0;
            case 1 -> page=Math.max(0,page-10);
            case 2 -> page=Math.max(0,page-1);
            case 3 -> order(false);
            case 5 -> order(true);
            case 6 -> page=Math.min(last,page+1);
            case 7 -> page=Math.min(last,page+10);
            case 8 -> page=last;
        }
        for(int i=0;i<ROWS;i++){
            Slot replacement=cell(i);
            replacement.index=i;
            slots.set(i,replacement);
        }
        drawBar();
        // Repair the vanilla client's predicted click on the navigation icon
        // without closing the window or losing its real carried stack.
        broadcastFullState();
    }
    @Override public void clicked(int n,int button,ClickType kind,Player who) {
        if(!stillValid(who))return;
        if(n>=ROWS && n<END) {
            if(kind==ClickType.PICKUP || kind==ClickType.QUICK_MOVE)navigate(n-ROWS);
            return;
        }
        if(!spectator)super.clicked(n,button,kind,who);
    }
    @Override public boolean canTakeItemForPickAll(ItemStack stack,Slot slot) {
        return slot.container!=buttons && super.canTakeItemForPickAll(stack,slot);
    }
    @Override public boolean canDragTo(Slot slot){return slot.container!=buttons && super.canDragTo(slot);}
    @Override public boolean stillValid(Player player){
        if(player!=session.owner || player.isSpectator()!=spectator || !player.isAlive() || player.isRemoved())return false;
        for(var member:members)if(member.isRemoved() || !member.isAlive())return false;
        return true;
    }
    @Override public ItemStack quickMoveStack(Player player,int n){
        if(spectator || !stillValid(player) || n<0 || n>=slots.size() || n>=ROWS && n<END)return ItemStack.EMPTY;
        Slot from=slots.get(n);
        if(!from.hasItem() || !from.mayPickup(player))return ItemStack.EMPTY;
        ItemStack stack=from.getItem();
        if(Bag.isPractice(stack))return ItemStack.EMPTY;
        ItemStack before=stack.copy();
        if(!(n<ROWS?moveItemStackTo(stack,END,slots.size(),true):moveItemStackTo(stack,0,ROWS,false)))return ItemStack.EMPTY;
        if(stack.isEmpty())from.setByPlayer(ItemStack.EMPTY);
        else from.setChanged();
        from.onTake(player,stack);
        return before;
    }
    @Override public void removed(Player player){
        super.removed(player);
        if(!spectator){
            for(var p:members)p.getInventory().setChanged();
            session.afterPack();
        }
    }
}
