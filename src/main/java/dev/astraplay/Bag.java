package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

final class Bag {
    final ServerPlayer bot;
    final Inventory inv;

    SupplyLink link;
    final PackSpace space;
    Bag(ServerPlayer bot) { this.bot=bot; this.inv=bot.getInventory();space=new PackSpace(this); }
    boolean makeRoom(ItemStack incoming){return space.makeRoom(incoming);}

    private boolean broken(ItemStack stack) {
        return bot instanceof Avatar a && a.shared!=null && a.shared.broken(a,stack);
    }
    private int uses(ItemStack stack) {
        int used=bot instanceof Avatar a && a.shared!=null?a.shared.used(a,stack):stack.getDamageValue();
        return Math.max(0,stack.getMaxDamage()-used);
    }

    int count(Predicate<ItemStack> filter) {
        int n=0;
        for (ItemStack s:inv.getNonEquipmentItems()) if(!s.isEmpty() && filter.test(s) && !broken(s)) n+=s.getCount();
        return n+(link==null?0:link.count(this,filter));
    }
    int count(Item item) { return count(s->s.is(item)); }
    int count(TagKey<Item> tag) { return count(s->s.is(tag)); }
    boolean has(Item item) { return count(item)>0; }
    boolean has(TagKey<Item> tag) { return count(tag)>0; }
    boolean busy(int slot) {
        return bot instanceof Avatar a && a.shared!=null && a.shared.inUse(slot);
    }
    int find(Predicate<ItemStack> filter) {
        for (int i=0;i<Inventory.INVENTORY_SIZE;i++) if (!inv.getItem(i).isEmpty() && filter.test(inv.getItem(i)) && !broken(inv.getItem(i)) && !busy(i))return i;
        return link==null?-1:link.withdraw(this,filter);
    }

    boolean equip(int slot) {
        if (slot<0 || slot>=Inventory.INVENTORY_SIZE || broken(inv.getItem(slot))) return false;
        if (Inventory.isHotbarSlot(slot)) inv.setSelectedSlot(slot);
        else {
            int sel=inv.getSelectedSlot();
            if(bot instanceof Avatar actor && actor.shared!=null) {
                int free=actor.shared.swapSlot(actor);
                if(free<0)return false;
                inv.setSelectedSlot(sel=free);
            }
            ItemStack held=inv.getItem(sel);
            inv.setItem(sel,inv.getItem(slot));
            inv.setItem(slot,held);
        }
        return true;
    }

    boolean equip(Item item) {
        int index=find(s->s.is(item));
        if(index<0)return false;
        // Vanilla checks the local player inventory for arrows.
        if(item==Items.BOW && link!=null && link.includes(bot) && find(s->s.is(Items.ARROW))<0)return false;
        return equip(index);
    }

    void wear(Item item, EquipmentSlot slot) {
        if (!bot.getItemBySlot(slot).isEmpty()) return;
        int i=find(s->s.is(item));
        if (i>=0) bot.setItemSlot(slot,inv.removeItem(i,1));
    }

    void give(ItemStack stack) {
        if(stack.isEmpty())return;
        inv.add(stack);
        if(!stack.isEmpty() && makeRoom(stack))inv.add(stack);
        if(!stack.isEmpty()) {
            var drop=bot.drop(stack,false);
            // Keep overflow by the bot instead of throwing it across a ledge.
            if(drop!=null && bot instanceof Avatar)drop.setDeltaMovement(0,0,0);
        }
        if(link!=null)link.dirty();
    }

    int remaining(Item item) {
        int durability=0;
        for(int i=0;i<Inventory.INVENTORY_SIZE;i++){
            ItemStack s=inv.getItem(i);
            if(s.is(item))durability+=uses(s);
        }
        return durability;
    }
    // A Silk Touch tool returns the block itself. For flint or ore drops,
    // rank usable tools by Fortune first and mining speed second.
    private static int yieldRank(ItemStack stack) {
        int fortune=0;
        if(stack.isEnchanted())for(var enchantment:stack.getEnchantments().entrySet()) {
            if(enchantment.getKey().is(Enchantments.SILK_TOUCH))return -1;
            if(enchantment.getKey().is(Enchantments.FORTUNE))fortune=enchantment.getIntValue();
        }
        return fortune;
    }
    boolean hasYieldPick(BlockState state) {
        for(var stack:inv.getNonEquipmentItems())
            if(stack.is(ItemTags.PICKAXES) && !broken(stack) && stack.isCorrectToolForDrops(state) &&
                    yieldRank(stack)>=0)return true;
        return false;
    }

    // Read the candidate's own main-hand modifiers before switching slots.
    // The equipped player's attribute still describes the previous tool.
    private static double miningSpeed(ItemStack stack,BlockState state) {
        double speed=stack.getDestroySpeed(state);
        if(speed<=1 || !stack.isEnchanted())return speed;
        double[] bonus={0};
        stack.forEachModifier(EquipmentSlot.MAINHAND,(key,modifier)->{
            if(key.equals(Attributes.MINING_EFFICIENCY))bonus[0]+=modifier.amount();
        });
        return speed+bonus[0];
    }

    boolean tool(BlockState state){return tool(state,false);}
    // After a specialized break (e.g. obsidian), ready the faster tunnel
    // pick again if it is already on the bar. Do not shuffle idle packs.
    void readyPick() {
        ItemStack held=bot.getMainHandItem();
        if(!held.is(ItemTags.PICKAXES) || bot.isUsingItem())return;
        var rock=Blocks.DEEPSLATE.defaultBlockState();
        double speed=miningSpeed(held,rock);
        int best=-1;
        for(int i=0;i<Inventory.SELECTION_SIZE;i++) {
            var stack=inv.getItem(i);
            if(!stack.is(ItemTags.PICKAXES) || broken(stack))continue;
            double v=miningSpeed(stack,rock);
            if(v>speed){speed=v;best=i;}
        }
        if(best>=0)equip(best);
    }

    boolean tool(BlockState state,boolean wantCobble) {
        boolean gravel=state.is(Blocks.GRAVEL);
        boolean ore=state.is(BlockTags.DIAMOND_ORES) || state.is(BlockTags.IRON_ORES) || state.is(BlockTags.COAL_ORES);
        boolean rock=wantCobble && (state.is(Blocks.STONE) || state.is(Blocks.DEEPSLATE));
        int best=-1,bestRank=-1,empty=-1,plain=-1,other=-1;
        double speed=1;
        for(int i=0;i<Inventory.INVENTORY_SIZE;i++) {
            ItemStack stack=inv.getItem(i);
            if(stack.isEmpty()){if(empty<0)empty=i;continue;}
            if(broken(stack) || state.requiresCorrectToolForDrops() && !stack.isCorrectToolForDrops(state))continue;
            int rank=gravel || ore || rock?yieldRank(stack):0;
            if(gravel) {
                if(rank<0 || busy(i))continue;
                if(plain<0 && !stack.isDamageableItem())plain=i;
                if(other<0)other=i;
            }
            // Both raw iron and a Silk Touch iron ore block smelt to one ingot.
            // A true Fortune drop still beats both. Silk Touch overrides Fortune.
            if(rank<0 && state.is(BlockTags.IRON_ORES))rank=0;
            // Fortune never increases cobblestone drops.
            if(rock && rank>0)rank=0;
            double v=miningSpeed(stack,state);
            if(v<=1 && rank<=0)continue;
            if(rank>bestRank || rank==bestRank && v>speed){best=i;speed=v;bestRank=rank;}
        }
        if(best>=0 && equip(best))return true;
        if(gravel) {
            // Even an unenchanted fist is better than repeatedly picking up
            // the same gravel. Never spend the team's last Silk Touch tool.
            return empty>=0 && equip(empty) || plain>=0 && equip(plain) || other>=0 && equip(other);
        }
        if(bot.getMainHandItem().isDamageableItem())
            for(int i=0;i<Inventory.INVENTORY_SIZE;i++)if(!inv.getItem(i).isDamageableItem() && equip(i))break;
        return true;
    }

    void combatItem(boolean axe) {
        if(axe)for(Item i:List.of(Items.NETHERITE_AXE,Items.DIAMOND_AXE,Items.IRON_AXE,Items.STONE_AXE,Items.COPPER_AXE,Items.WOODEN_AXE,Items.GOLDEN_AXE))
            if(equip(i))return;
        for (Item i:List.of(Items.NETHERITE_SWORD,Items.DIAMOND_SWORD,Items.IRON_SWORD,Items.DIAMOND_AXE,Items.NETHERITE_AXE,Items.STONE_SWORD,Items.COPPER_SWORD,
                Items.IRON_AXE,Items.STONE_AXE,Items.WOODEN_SWORD,Items.STONE_PICKAXE,Items.WOODEN_PICKAXE))
            if (equip(i)) return;
    }

    static boolean edible(ItemStack s) {
        return s.has(DataComponents.FOOD) && !s.is(Items.ROTTEN_FLESH) && !s.is(Items.SPIDER_EYE)
                && !s.is(Items.PUFFERFISH) && !s.is(Items.POISONOUS_POTATO) && !s.is(Items.SUSPICIOUS_STEW);
    }

    boolean eat() {
        if (bot.isUsingItem()) return edible(bot.getUseItem());
        int food=bot.getFoodData().getFoodLevel();
        if (food>=20 || food>15 && bot.getHealth()>=18) return false;
        float best=-1; int slot=-1;
        for(int i=0;i<Inventory.INVENTORY_SIZE;i++) {
            ItemStack s=inv.getItem(i);
            if (!edible(s)) continue;
            FoodProperties f=s.get(DataComponents.FOOD);
            float v=f.saturation()+Math.min(20-food,f.nutrition());
            if (s.is(Items.CHICKEN)) v=0.1f;
            if(v>best) { best=v; slot=i; }
        }
        if(slot<0 && link!=null)slot=link.withdraw(this,Bag::edible);
        if (!equip(slot)) return false;
        bot.gameMode.useItem(bot,bot.level(),bot.getMainHandItem(),InteractionHand.MAIN_HAND);
        return bot.isUsingItem();
    }

    /** Build a real crafting input before spending anything. Null cells are empty.
     * Inputs can be items or tags. The caller checks workbench access for 3x3 recipes. */
    boolean craft(int width, Object... cells) {
        var take=new java.util.LinkedHashMap<SupplyLink.Source,Integer>();
        List<ItemStack> grid=new ArrayList<>();
        for (Object need:cells) {
            if (need==null) { grid.add(ItemStack.EMPTY); continue; }
            SupplyLink.Source source=null;
            for(int i=0;i<Inventory.INVENTORY_SIZE;i++) {
                ItemStack s=inv.getItem(i);
                if(s.isEmpty() || !matches(s,need) || busy(i))continue;
                var here=new SupplyLink.Source(inv,i);
                if(s.getCount()>take.getOrDefault(here,0)){source=here;break;}
            }
            if(source==null && link!=null)source=link.match(this,s->matches(s,need),take);
            if(source==null)return false;
            grid.add(source.item().copyWithCount(1));take.merge(source,1,Integer::sum);
        }
        CraftingInput input=CraftingInput.of(width,cells.length/width,grid);
        var recipe=bot.level().getServer().getRecipeManager().getRecipeFor(RecipeType.CRAFTING,input,bot.level());
        if (recipe.isEmpty()) return false;
        CraftingRecipe r=recipe.get().value();
        ItemStack product=r.assemble(input,bot.level().registryAccess());
        if(product.isEmpty()) return false;
        var remainder=r.getRemainingItems(input);
        // All ingredient checks and the vanilla recipe must succeed before
        // spending the first item, including recipes split across backpacks.
        int shared=0;
        for(var part:take.entrySet()) {
            var src=part.getKey();
            src.take(part.getValue());
            if(src.inventory()!=inv)shared+=part.getValue();
        }
        if(shared>0)link.consumed(this,shared);
        give(product);
        for (ItemStack s:remainder) if(!s.isEmpty()) give(s);
        bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
        return true;
    }

    @SuppressWarnings("unchecked")
    private boolean matches(ItemStack s, Object need) {
        return need instanceof Item item ? s.is(item) : s.is((TagKey<Item>)need);
    }

    private ItemStack kit(Item item) {
        ItemStack stack=new ItemStack(item);
        CustomData.update(DataComponents.CUSTOM_DATA,stack,t->t.putBoolean("astraplay_kit",true));
        return stack;
    }
    static boolean isPractice(ItemStack s) {
        return s.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getBooleanOr("astraplay_kit",false);
    }
    void lightKit() {
        if (!(bot instanceof Avatar fake) || !fake.practice) throw new IllegalStateException("Practice gear only");
        bot.setItemSlot(EquipmentSlot.MAINHAND,kit(Items.WOODEN_SWORD));
        bot.setItemSlot(EquipmentSlot.CHEST,kit(Items.LEATHER_CHESTPLATE));
        bot.setItemSlot(EquipmentSlot.FEET,kit(Items.LEATHER_BOOTS));
    }

    void practiceKit() {
        if (!(bot instanceof Avatar fake) || !fake.practice) throw new IllegalStateException("Practice gear only");
        bot.setItemSlot(EquipmentSlot.MAINHAND,kit(Items.IRON_SWORD));
        bot.setItemSlot(EquipmentSlot.OFFHAND,kit(Items.SHIELD));
        bot.setItemSlot(EquipmentSlot.HEAD,kit(Items.IRON_HELMET));
        bot.setItemSlot(EquipmentSlot.CHEST,kit(Items.IRON_CHESTPLATE));
        bot.setItemSlot(EquipmentSlot.LEGS,kit(Items.IRON_LEGGINGS));
        bot.setItemSlot(EquipmentSlot.FEET,kit(Items.IRON_BOOTS));
        give(kit(Items.IRON_AXE));
    }
}
