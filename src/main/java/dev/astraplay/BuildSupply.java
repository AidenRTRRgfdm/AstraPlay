package dev.astraplay;

import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult;
import static dev.astraplay.Blueprint.Material;

/** Materials for one active job. Survival uses the actual inventory,
 * including when a teammate spends the last block in a shared slot. */
final class BuildSupply {
    private BuildSupply() {}

    // Palette IDs are part of the saved format. A plan can only select
    // ordinary building blocks, never arbitrary registry names or NBT.
    private static final Item[] PALETTE={
        Items.WHITE_CONCRETE,Items.ORANGE_CONCRETE,Items.MAGENTA_CONCRETE,Items.LIGHT_BLUE_CONCRETE,
        Items.YELLOW_CONCRETE,Items.LIME_CONCRETE,Items.PINK_CONCRETE,Items.GRAY_CONCRETE,
        Items.LIGHT_GRAY_CONCRETE,Items.CYAN_CONCRETE,Items.PURPLE_CONCRETE,Items.BLUE_CONCRETE,
        Items.BROWN_CONCRETE,Items.GREEN_CONCRETE,Items.RED_CONCRETE,Items.BLACK_CONCRETE,
        Items.STONE_BRICKS,Items.OAK_PLANKS,Items.GLASS,Items.OAK_LOG,Items.SPRUCE_PLANKS,
        Items.BRICKS,Items.COBBLESTONE,Items.GOLD_BLOCK,Items.GLOWSTONE
    };
    static Item paint(int code){
        if(code<1 || code>PALETTE.length)throw new IllegalArgumentException("Unknown building color");
        return PALETTE[code-1];
    }

    private static final Set<Item> STONE=Set.of(
        Items.COBBLESTONE,Items.STONE,Items.STONE_BRICKS,Items.CRACKED_STONE_BRICKS,
        Items.MOSSY_STONE_BRICKS,Items.MOSSY_COBBLESTONE,Items.SMOOTH_STONE,
        Items.COBBLED_DEEPSLATE,Items.DEEPSLATE,Items.DEEPSLATE_BRICKS,Items.DEEPSLATE_TILES,
        Items.ANDESITE,Items.DIORITE,Items.GRANITE,Items.TUFF,Items.BLACKSTONE,Items.BASALT,
        Items.SANDSTONE,Items.NETHER_BRICKS,Items.END_STONE,Items.BRICKS);

    static boolean suitable(Item item,Material material) {
        return material!=Material.WOOD && STONE.contains(item)
                || material!=Material.STONE && item.builtInRegistryHolder().is(ItemTags.PLANKS);
    }

    private static boolean matches(ItemStack stack,Material material) {
        return SupplyLink.simple(stack) && (material!=Material.WOOD && STONE.contains(stack.getItem())
                || material!=Material.STONE && stack.is(ItemTags.PLANKS));
    }

    static int availableCount(Bag bag,Material material) {
        return bag.count(s->matches(s,material));
    }

    static boolean creative(Worker w){
        return w.bot instanceof Avatar && w.bot.isCreative();
    }

    // Supply a temporary stack to vanilla's block item placement. It never
    // enters a hotbar slot that another member of the team might be using.
    static boolean useCreative(Worker w,Item item,BlockPos p,BlockHitResult hit){
        var bot=w.bot;
        var world=bot.level();
        if(!creative(w) || !world.getWorldBorder().isWithinBounds(p) || !world.mayInteract(bot,p))return false;
        if(hit==null){
            // Aim directly into a visible, replaceable cell for an overhang.
            // BlockItem still checks collisions and runs normal placement hooks.
            var target=Vec3.atCenterOf(p);
            if(bot.getEyePosition().distanceTo(target)>bot.blockInteractionRange() ||
                    Terrain.ray(bot,target).getType()!=HitResult.Type.MISS)return false;
            hit=new BlockHitResult(target,Direction.UP,p,false);
        }else if(!world.mayInteract(bot,hit.getBlockPos()))return false;
        var block=new ItemStack(item);
        var hand=InteractionHand.MAIN_HAND;
        Drive.look(bot,hit.getLocation());
        if(!block.useOn(new UseOnContext(world,bot,hand,block,hit)).consumesAction())return false;
        bot.swing(hand);
        return world.getBlockState(p).getBlock().asItem()==item;
    }

    // Only peek. Placement checks reach and the supporting face before
    // equipping, withdrawing or spending an item.
    static Item available(Worker w,Material material) {
        if(creative(w))return material==Material.WOOD?Items.OAK_PLANKS:Items.STONE_BRICKS;
        Bag bag=w.bag;
        for(var stack:bag.inv.getNonEquipmentItems())if(matches(stack,material))return stack.getItem();
        if(bag.link==null)return null;
        var source=bag.link.match(bag,s->matches(s,material),Map.of());
        return source==null?null:source.item().getItem();
    }

    static void gather(Worker w,Runner skills,Material material,BlockPos center,int radius) {
        Bag bag=w.bag;
        boolean rock=material==Material.STONE;
        boolean needPick=rock && bag.find(i->i.is(ItemTags.PICKAXES)
                && i.isCorrectToolForDrops(Blocks.STONE.defaultBlockState()))<0;
        // Use only nearby visible drops at foot level. The general pickup
        // routine may otherwise tunnel through a new wall to reach a drop.
        if(w.hands.digging==null && w.collect(s->matches(s,material) ||
                (!rock || needPick) && (s.is(ItemTags.LOGS_THAT_BURN) || s.is(ItemTags.PLANKS)),7,true))return;
        if(!rock || needPick) {
            if(needPick) {
                int planks=bag.count(ItemTags.PLANKS);
                if(bag.count(Items.STICK)<2) {
                    if(planks>=2){skills.make("Crafting sticks",1,ItemTags.PLANKS,ItemTags.PLANKS);return;}
                } else if(planks>=3 && (planks>=4 || bag.has(Items.CRAFTING_TABLE) || skills.station()!=null)) {
                    // A new workbench can be placed up to three blocks away.
                    if(clearance(w.bot.blockPosition(),center,radius)<=3){spread(w,center,radius);return;}
                    if(skills.bench()) {
                        var p=ItemTags.PLANKS;
                        skills.make("Crafting a builder’s pick",3,p,p,p,null,Items.STICK,null,null,Items.STICK,null);
                    }
                    return;
                }
            }
            if(bag.has(ItemTags.LOGS_THAT_BURN)){
                skills.make("Cutting planks for the build",1,ItemTags.LOGS_THAT_BURN);
                return;
            }
            harvest(w,center,radius,Survey.Find.LOG);
        } else harvest(w,center,radius,Survey.Find.STONE);
    }

    private static int clearance(BlockPos p,BlockPos center,int radius) {
        return Math.max(Math.abs(p.getX()-center.getX()),Math.abs(p.getZ()-center.getZ()))-radius;
    }

    private static void spread(Worker w,BlockPos center,int radius) {
        w.action="Scouting for building supplies";
        double angle=(w.bot.getId()+w.bot.tickCount/160)*Math.PI/4;
        int distance=radius+11;
        var goal=center.offset((int)Math.round(distance*Math.sin(angle)),0,(int)Math.round(distance*Math.cos(angle)));
        w.nav.go(goal,1.5);
    }

    // Keep the usual loaded-chunk search and real timed survival breaks.
    // Use walk-only routing so an obstructed resource never causes a builder
    // to dig into the structure or tunnel under its foundations.
    private static void harvest(Worker w,BlockPos center,int radius,Survey.Find find) {
        var bot=w.bot;
        var world=bot.level();
        boolean stone=find==Survey.Find.STONE;
        int margin=clearance(bot.blockPosition(),center,radius);
        if(stone && margin<3 || margin>36) {spread(w,center,radius);return;}
        w.action=stone?"Finding exposed stone":"Looking for trees";
        var p=w.survey.seek(find,stone?10:36,stone?3:9);
        if(p==null) {
            if(w.survey.done) {
                spread(w,center,radius);
                if((bot.tickCount/2+bot.getId())%12==0)w.survey.clear();
            }
            return;
        }
        if(!world.isLoaded(p) || !find.check.test(world.getBlockState(p))){w.survey.clear();return;}
        if(clearance(p,center,radius)<=0 || clearance(p,center,radius)>36 ||
                w.survey.team!=null && w.survey.team.taken(bot,p) || w.hands.unsafe(p)
                || stone && (p.getY()<center.getY()-2 || !Terrain.floor(world,p.below()))) {
            w.survey.skip(p);return;
        }
        w.action=stone?"Quarrying stone":"Cutting wood";
        if(w.hands.mine(p)){
            if(w.hands.digging==null)w.survey.clear();
            return;
        }
        if(!w.nav.approach(p,3,Vec3.atCenterOf(p),null))w.survey.skip(p);
    }
}
