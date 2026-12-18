package dev.astraplay;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A short straight crossing with a known landing. Build from the last solid edge. */
final class NetherBridge {
    // Non-falling, full blocks only. Silk Touch returns plain stone and deepslate.
    static final List<Item> BLOCKS=List.of(Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,
            Items.BLACKSTONE,Items.NETHERRACK,Items.DIRT,Items.END_STONE,Items.ANDESITE,Items.GRANITE,Items.DIORITE,
            Items.NETHER_BRICKS,Items.STONE,Items.DEEPSLATE,Items.TUFF,Items.BASALT,Items.COARSE_DIRT,
            Items.GRASS_BLOCK,Items.SOUL_SOIL,Items.SANDSTONE,Items.STONE_BRICKS,Items.CRACKED_STONE_BRICKS,
            Items.MOSSY_STONE_BRICKS);
    static Item material(Bag bag) {
        // A full inventory may have no slot to withdraw the team's first choice.
        int best=BLOCKS.size();
        for(var stack:bag.inv.getNonEquipmentItems())if(!stack.isEmpty()) {
            int index=BLOCKS.indexOf(stack.getItem());
            if(index>=0 && index<best)best=index;
        }
        if(best<BLOCKS.size())return BLOCKS.get(best);
        if(bag.link!=null && bag.link.active() && bag.link.mode()!=SupplyLink.Mode.FULL)
            for(var block:BLOCKS)if(bag.has(block))return block;
        return null;
    }
    private final Worker worker;
    private BlockPos support,landing;
    private Direction direction;
    private int last,started;
    NetherBridge(Worker w){worker=w;}
    void clear(){support=landing=null;}
    boolean busy(){return support!=null && worker.bot.tickCount-last<=4;}

    private boolean plan(BlockPos goal) {
        var a=worker.bot;
        var world=a.level();
        if(!a.onGround() || a.isUsingItem() || !Terrain.stand(world,a.blockPosition()))return false;
        var start=a.blockPosition();
        int x=goal.getX()-start.getX(),z=goal.getZ()-start.getZ();
        if(Math.max(Math.abs(x),Math.abs(z))<2 || Math.abs(goal.getY()-start.getY())>8)return false;
        var along=Math.abs(x)>=Math.abs(z)?(x>0?Direction.EAST:Direction.WEST):(z>0?Direction.SOUTH:Direction.NORTH);
        if(Terrain.landing(world,start.relative(along),3)!=null || !world.getFluidState(start.below()).isEmpty())return false;
        int distance=Math.min(13,Math.max(Math.abs(x),Math.abs(z))+1);
        for(int i=1;i<=distance;i++) {
            var feet=start.relative(along,i);
            if(!world.getWorldBorder().isWithinBounds(feet) || !Terrain.open(world,feet) ||
                    !Terrain.open(world,feet.above()) || PortalTransit.lit(world,feet))return false;
            var floor=feet.below();
            if(!world.getFluidState(floor).isEmpty())return false;
            if(Terrain.floor(world,floor)) {
                if(i==1 || feet.distSqr(goal)>=start.distSqr(goal))return false;
                int available=worker.bag.count(stack->BLOCKS.contains(stack.getItem()));
                if(available<i-1)return false;
                var team=worker.survey.team;
                if(team!=null && !team.canBuildHere(worker))return false;
                support=start.below();landing=floor;direction=along;started=a.tickCount;
                return true;
            }
            if(!world.getBlockState(floor).isAir())return false;
        }
        return false;
    }

    boolean tryCross(BlockPos goal) {
        return worker.bot.level().dimension()==Level.NETHER && cross(goal);
    }
    boolean tryStronghold(BlockPos goal) {
        return worker.bot.level().dimension()==Level.OVERWORLD && cross(goal);
    }
    private boolean cross(BlockPos goal) {
        if(!(worker.bot instanceof Avatar a) || a.practice)return false;
        if(!busy())clear();
        if(support==null && !plan(goal))return false;
        var world=a.level();
        last=a.tickCount;
        if(last-started>260 || a.isUsingItem() || !a.onGround() || !Terrain.floor(world,support) ||
                !Terrain.floor(world,landing) || support.above().distSqr(a.blockPosition())>3) {
            clear();return false;
        }
        var next=support.relative(direction);
        var feet=next.above();
        if(!Terrain.open(world,feet) || !Terrain.open(world,feet.above()) || !world.getFluidState(next).isEmpty()) {
            clear();return false;
        }
        a.crossing();
        Drive.sneak(a,true);
        var delta=Vec3.atBottomCenterOf(feet).subtract(a.position());
        if(Terrain.floor(world,next)) {
            worker.action="Crossing bridge";
            if(delta.horizontalDistance()<.23) {
                support=next;
                if(next.equals(landing)){clear();worker.nav.reset();}
            } else Drive.step(a,delta,.42,false);
            return true;
        }
        if(!world.getBlockState(next).isAir()){clear();return false;}
        worker.action="Bridging to solid ground";
        Drive.look(a,Vec3.atCenterOf(support).relative(direction,.5));
        var block=material(worker.bag);
        if(block!=null) {
            boolean placed=worker.hands.place(block,next);
            Drive.sneak(a,true);
            // A player must peek over the edge to see its side. Never step
            // beyond the sneaking margin while the next tile is missing.
            if(!placed && delta.horizontalDistance()>.39)Drive.step(a,delta,.22,false);
            if(placed)worker.nav.reset();
            return true;
        }
        clear();return false;
    }
}
