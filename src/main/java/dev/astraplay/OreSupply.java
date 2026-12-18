package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Match the actual drops of a Silk Touch tool. Never turn a block into a
 * resource in inventory. Iron still goes through an ordinary furnace. */
final class OreSupply {
    private OreSupply() {}

    static boolean iron(ItemStack s) {
        return s.is(Items.RAW_IRON) || s.is(Items.IRON_ORE) || s.is(Items.DEEPSLATE_IRON_ORE);
    }
    static boolean coalOre(ItemStack s) {
        return s.is(Items.COAL_ORE) || s.is(Items.DEEPSLATE_COAL_ORE);
    }
    static boolean diamondOre(ItemStack s) {
        return s.is(Items.DIAMOND_ORE) || s.is(Items.DEEPSLATE_DIAMOND_ORE);
    }
    static boolean ore(ItemStack s) {
        return s.is(Items.IRON_ORE) || s.is(Items.DEEPSLATE_IRON_ORE) || coalOre(s) || diamondOre(s);
    }
    static int ironStock(Bag bag) {return bag.count(OreSupply::iron)+bag.count(Items.IRON_INGOT);}

    // Reuse the ordinary placement, targeting and timed break path. Check
    // the replacement pick first, or Silk Touch will just return the block.
    static BlockPos placeForMining(Worker w,Survey.Find job){
        Bag bag=w.bag;
        Item item=switch(job){
            case COAL -> available(bag,Items.COAL_ORE,Items.DEEPSLATE_COAL_ORE);
            case DIAMOND -> available(bag,Items.DIAMOND_ORE,Items.DEEPSLATE_DIAMOND_ORE);
            case STONE -> available(bag,Items.STONE,Items.DEEPSLATE);
            default -> null;
        };
        if(item==null || !bag.hasYieldPick(Block.byItem(item).defaultBlockState()))return null;
        var bot=w.bot;
        var world=bot.level();
        if(!bot.onGround() || bot.isUsingItem())return null;
        for(Direction d:Direction.Plane.HORIZONTAL){
            var pos=bot.blockPosition().relative(d);
            if(!world.isLoaded(pos) || !world.getWorldBorder().isWithinBounds(pos) ||
                    !world.getBlockState(pos).isAir() || !Terrain.floor(world,pos.below()) ||
                    w.hands.unsafe(pos) || w.survey.team!=null && w.survey.team.taken(bot,pos))continue;
            if(w.hands.place(item,pos))return pos;
        }
        return null;
    }
    private static Item available(Bag bag,Item regular,Item deep){
        return bag.has(regular)?regular:bag.has(deep)?deep:null;
    }
}
