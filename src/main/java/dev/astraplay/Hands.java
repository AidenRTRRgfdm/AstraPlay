package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Timed, reachable block interactions. Uses the survival game mode for drops, cost and placement. */
final class Hands {
    private final ServerPlayer bot;
    private final Bag bag;
    BlockPos digging;
    private float progress;
    private int lastCrack=-1, lastDig=-10;
    int mined;

    Hands(ServerPlayer bot, Bag bag) { this.bot=bot;this.bag=bag; }

    void stop() {
        if (digging!=null && bot.level().isLoaded(digging))
            bot.level().destroyBlockProgress(bot instanceof Avatar?bot.getId():Integer.MAX_VALUE-bot.getId(),digging,-1);
        digging=null; progress=0; lastCrack=-1;
    }

    float progress(){return progress;}
    void beforeTick() {
        if (digging!=null && bot.tickCount-lastDig>1) stop();
        if(lastDig>=0 && bot.tickCount-lastDig>3 && bot instanceof Avatar) {
            lastDig=-10;
            bag.readyPick();
        }
    }

    boolean unsafe(BlockPos p) {
        var w=bot.level();
        if (p.equals(bot.blockPosition().below()) || p.getY()<bot.getY() && bot.getY()-p.getY()<2.45 &&
                Math.abs(bot.getX()-p.getX()-.5)<.81 && Math.abs(bot.getZ()-p.getZ()-.5)<.81) {
            BlockPos floor=p.below();
            if (!Terrain.floor(w,floor)) return true;
        }
        for(Direction d:Direction.values()) {
            BlockPos q=p.relative(d);
            if (d!=Direction.DOWN && w.isLoaded(q) && w.getFluidState(q).is(FluidTags.LAVA)) return true;
        }
        return Terrain.burnsBelow(w,p);
    }

    static boolean natural(BlockState s) {
        return !s.hasBlockEntity() && (s.is(BlockTags.DIRT)||s.is(BlockTags.SAND)||s.is(Blocks.GRAVEL)
                ||s.is(BlockTags.LEAVES)||s.is(BlockTags.LOGS)||s.is(BlockTags.BASE_STONE_OVERWORLD)
                ||s.is(BlockTags.BASE_STONE_NETHER)||s.is(BlockTags.OVERWORLD_CARVER_REPLACEABLES)
                ||s.is(Blocks.END_STONE)||s.is(Blocks.SANDSTONE)||s.is(Blocks.NETHER_BRICKS)
                ||s.is(Blocks.SOUL_SAND)||s.is(Blocks.SOUL_SOIL)||s.is(Blocks.CLAY)||s.is(Blocks.SNOW_BLOCK)
                ||s.is(Blocks.STONE_BRICKS)||s.is(Blocks.CRACKED_STONE_BRICKS)||s.is(Blocks.MOSSY_STONE_BRICKS)
                ||s.is(Blocks.IRON_BARS)||s.is(Blocks.COBBLESTONE)||s.is(Blocks.COBBLED_DEEPSLATE)
                ||s.is(BlockTags.IRON_ORES)||s.is(BlockTags.COAL_ORES)||s.is(BlockTags.DIAMOND_ORES));
    }

    // Only after pathfinding has failed. A fence seen outside a generated
    // fortress is never a reason to start tunneling through a build.
    boolean openPassage(BlockPos goal) {
        var w=bot.level();
        if(w.dimension()!=net.minecraft.world.level.Level.NETHER || !bot.onGround() ||
                !(bot instanceof Avatar a) || a.practice || bot.isUsingItem())return false;
        BlockPos feet=bot.blockPosition();
        BlockPos choice=null;
        double best=feet.distSqr(goal);
        for(var dir:Direction.Plane.HORIZONTAL) {
            var step=feet.relative(dir);
            var beyond=step.relative(dir);
            if(step.distSqr(goal)>=best || !w.getWorldBorder().isWithinBounds(step) ||
                    !Terrain.floor(w,step.below()) || !Terrain.stand(w,beyond) ||
                    !w.getFluidState(beyond).isEmpty() || w.getBlockState(beyond).is(Blocks.NETHER_PORTAL) ||
                    w.getBlockState(step.above(2)).getBlock() instanceof FallingBlock)continue;
            BlockPos cut=null;
            boolean safe=true;
            for(int y=1;y>=0;y--) {
                var p=step.above(y);
                var state=w.getBlockState(p);
                if(state.isAir())continue;
                if(!(state.is(Blocks.NETHER_BRICK_FENCE) || state.is(Blocks.NETHER_BRICKS) || state.is(Blocks.NETHERRACK)) ||
                        unsafe(p) || !w.structureManager().getStructureWithPieceAt(p,s->s.is(BuiltinStructures.FORTRESS)).isValid()) {
                    safe=false;break;
                }
                if(cut==null && Terrain.see(bot,p)!=null)cut=p;
            }
            if(safe && cut!=null){choice=cut;best=step.distSqr(goal);}
        }
        return choice!=null && mine(choice);
    }

    boolean mine(BlockPos p) {return mine(p,false);}
    boolean mine(BlockPos p,boolean wantCobble) {
        var w=bot.level();
        if (!w.isLoaded(p) || bot.isUsingItem()) return false;
        var s=w.getBlockState(p);
        if(s.isAir() || s.hasBlockEntity() || s.getDestroySpeed(w,p)<0 || unsafe(p)) {
            if(p.equals(digging))stop();
            return false;
        }
        BlockHitResult hit=Terrain.see(bot,p);
        if(hit==null)return false;
        if(!bag.tool(s,wantCobble)){stop();return false;}
        if(s.requiresCorrectToolForDrops() && !bot.hasCorrectToolForDrops(s))return false;
        if(!p.equals(digging)) {
            stop(); digging=p.immutable();
            s.attack(w,p,bot);
        }
        // Plant our feet in shallow water for a stable break. Keep the
        // ordinary swim input when air is low or the floor drops away.
        if(bot.isInWater() && bot.getAirSupply()>180 && p.getY()<=bot.getY() &&
                Terrain.floor(w,bot.blockPosition().below()) &&
                w.getFluidState(bot.blockPosition().below()).isEmpty())Drive.jump(bot,false);
        Drive.look(bot,hit.getLocation());
        lastDig=bot.tickCount;
        if(bot.tickCount%4==0 || progress==0) bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
        progress+=s.getDestroyProgress(bot,w,p);
        int stage=(int)(progress*10);
        if(stage!=lastCrack && stage<10) {
            w.destroyBlockProgress(bot instanceof Avatar?bot.getId():Integer.MAX_VALUE-bot.getId(),p,stage);
            lastCrack=stage;
        }
        if(progress>=1) {
            stop();
            boolean ok=bot.gameMode.destroyBlock(p);
            if(ok) mined++;
            return ok;
        }
        return true;
    }

    boolean tap(Item item, BlockPos on) {
        BlockHitResult hit=Terrain.see(bot,on);
        if(hit==null || !bag.equip(item)) return false;
        return use(hit);
    }

    boolean use(BlockHitResult hit) {
        Drive.look(bot,hit.getLocation());
        var result=bot.gameMode.useItemOn(bot,bot.level(),bot.getMainHandItem(),InteractionHand.MAIN_HAND,hit);
        if(result.consumesAction()) bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
        return result.consumesAction();
    }

    boolean place(Item item, BlockPos at) {
        var w=bot.level();
        if(!w.isLoaded(at) || !w.getBlockState(at).canBeReplaced() || !bot.isWithinBlockInteractionRange(at,0)
                || !w.getFluidState(at).isEmpty() || !bag.has(item)) return false;
        if (bot.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(at))) return false;
        for(Direction d:Direction.values()) {
            BlockPos on=at.relative(d);
            if (!w.isLoaded(on) || w.getBlockState(on).canBeReplaced()) continue;
            Vec3 pt=Vec3.atCenterOf(on).relative(d.getOpposite(),0.499);
            if (bot.getEyePosition().distanceTo(pt)>bot.blockInteractionRange()) continue;
            BlockHitResult hit=Terrain.ray(bot,pt);
            if(hit.getType()!=HitResult.Type.BLOCK || !hit.getBlockPos().equals(on) || hit.getDirection()!=d.getOpposite()) continue;
            if (!bag.equip(item)) return false;
            Drive.sneak(bot,true);
            try {
                if (use(hit) && w.getBlockState(at).getBlock().asItem()==item) return true;
            } finally { Drive.sneak(bot,false); }
        }
        return false;
    }

    BlockPos station(Item item) {
        BlockPos base=bot.blockPosition();
        for (int d=1;d<=3;d++) for (int y:new int[]{0,-1,1}) {
            for (int x=-d;x<=d;x++) for (int z=-d;z<=d;z++) {
                if(Math.max(Math.abs(x),Math.abs(z))!=d)continue;
                BlockPos p=base.offset(x,y,z);
                if (Terrain.floor(bot.level(),p.below()) && Terrain.open(bot.level(),p) && place(item,p))return p;
            }
        }
        // In a two-block shaft there may be no open floor square beside the player.
        // A reachable one-block recess is enough for a workbench or a furnace.
        if(item!=Items.GRAVEL) {
            for(int y:new int[]{1,0})for(Direction d:Direction.Plane.HORIZONTAL) {
                BlockPos p=base.relative(d).above(y);
                if(!bot.level().isLoaded(p) || bot.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p)))continue;
                if(Terrain.open(bot.level(),p) && place(item,p))return p;
            }
            for(int y:new int[]{1,0})for(Direction d:Direction.Plane.HORIZONTAL) {
                BlockPos p=base.relative(d).above(y);
                if(!bot.level().isLoaded(p) || bot.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p)))continue;
                if(natural(bot.level().getBlockState(p)) && Terrain.floor(bot.level(),p.below()) && mine(p)) {
                    if(Terrain.open(bot.level(),p) && place(item,p))return p;
                    return null;
                }
            }
        }
        return null;
    }
}
