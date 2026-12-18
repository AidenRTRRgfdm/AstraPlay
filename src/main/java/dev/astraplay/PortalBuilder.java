package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Construct a ten-block frame, using ordinary blocks in its corners. */
final class PortalBuilder {
    private static final int[][] FRAME={{0,-1},{1,-1},{-1,0},{2,0},{-1,1},{2,1},{-1,2},{2,2},{-1,3},{2,3},{0,3},{1,3}};
    private final Worker w;
    private final ServerPlayer bot;
    private final ServerLevel level;
    private final BlockPos center,stand;
    private final Direction front,right;
    private int failures,wait,supplyUntil;
    private static final List<Item> FILL=List.of(Items.DIRT,Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,
        Items.NETHERRACK,Items.ANDESITE,Items.DIORITE,Items.GRANITE,Items.STONE,Items.DEEPSLATE,Items.BLACKSTONE);
    boolean needsBlocks(){return supplyUntil>0;}
    private int missingSupports(){
        int n=0;
        for(int x:new int[]{-1,2}){
            if(!Terrain.floor(level,at(x,-1)))n++;
            if(!Terrain.floor(level,at(x,3)))n++;
        }
        return n;
    }
    boolean lit,stalled;
    private PortalBuilder(Worker worker,BlockPos stand,Direction front) {
        w=worker;bot=w.bot;level=bot.level();this.stand=stand;
        this.front=front;right=front.getClockWise();center=stand.relative(front,2);
    }

    CompoundTag saveTask(){
        var d=new CompoundTag();
        TaskState.put(d,"Stand",stand);d.putString("Front",front.name());
        d.putInt("Failures",failures);d.putInt("Wait",wait);
        TaskState.deadline(d,"Supply",bot.tickCount,supplyUntil);
        return d;
    }

    static PortalBuilder restore(Worker w,CompoundTag d){
        var stand=TaskState.pos(d,"Stand",w.bot,64);
        var front=TaskState.facing(d);
        if(stand==null || front==null)return null;
        var plan=new PortalBuilder(w,stand,front);
        plan.failures=TaskState.number(d,"Failures",86);
        plan.wait=TaskState.number(d,"Wait",2);
        plan.supplyUntil=TaskState.until(d,"Supply",w.bot.tickCount,410);
        // tick() reads the actual frame to find the next unplaced block.
        return plan;
    }

    static PortalBuilder plan(Worker w) {
        var b=w.bot;
        var base=BlockPos.containing(b.getX(),b.getY()+0.12,b.getZ());
        PortalBuilder choice=null; int best=1000;
        for(int r=0;r<=2;r++)for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++) {
            if(Math.max(Math.abs(dx),Math.abs(dz))!=r)continue;
            var anchor=base.offset(dx,0,dz);
            if(!Terrain.stand(b.level(),anchor) || !b.level().getFluidState(anchor).isEmpty())continue;
            for(Direction dir:Direction.Plane.HORIZONTAL) {
                var candidate=new PortalBuilder(w,anchor,dir);
                int cost=candidate.cost()+r*4;
                if (cost<best) {best=cost;choice=candidate;}
            }
        }
        return choice;
    }

    private int cost() {
        int score=0;
        for(int x=-1;x<=2;x++) {
            if(!Terrain.floor(level,at(x,-2)))return 2000;
            for(int y=-1;y<=3;y++) {
                BlockPos p=at(x,y);
                if(!level.isLoaded(p))return 2000;
                var s=level.getBlockState(p);
                if(!s.getFluidState().isEmpty() || Terrain.danger(s) || s.hasBlockEntity())return 2000;
                if(s.canBeReplaced())continue;
                if(y==-1 && (x==-1 || x==2))continue;
                if(s.is(Blocks.OBSIDIAN)) {
                    // Existing obsidian can form the rim, but the two by
                    // three opening must be clear when the frame is lit.
                    if((x==0 || x==1) && y>=0 && y<=2)return 2000;
                    continue;
                }
                if(!Hands.natural(s) || w.hands.unsafe(p))return 2000;
                score++;
            }
        }
        for(int y=0;y<4;y++)for(int dx=-1;dx<=2;dx++) {
            BlockPos q=stand.relative(front).relative(right,dx).above(y);
            if(!Terrain.open(level,q)) {
                if(!Hands.natural(level.getBlockState(q)))return 2000;
                score+=2;
            }
        }
        if(!Terrain.open(level,stand.above(2)) || !Terrain.open(level,stand.above(3)))score+=100;
        return score;
    }

    private BlockPos at(int x,int y) {return center.relative(right,x).above(y);}
    PortalBuilder resume(Worker next){return new PortalBuilder(next,stand,front);}
    PortalSite site(){return new PortalSite(bot,center,stand);}
    BlockPos entrance() {return center;}
    private Item spare() {
        for(Item i:FILL)
            if(w.bag.has(i)) return i;
        return null;
    }

    private boolean clear(BlockPos p) {
        var s=level.getBlockState(p);
        if(s.canBeReplaced())return true;
        if(Hands.natural(s) && w.hands.mine(p)) {failures=0;return false;}
        var hit=Terrain.ray(bot,Vec3.atCenterOf(p));
        if(hit.getType()==HitResult.Type.BLOCK && !p.equals(hit.getBlockPos()) && Hands.natural(level.getBlockState(hit.getBlockPos()))
                && w.hands.mine(hit.getBlockPos())) {failures=0;return false;}
        failures++;
        return false;
    }

    void tick() {
        w.action="Building Nether portal";
        if(level.getBlockState(center).is(Blocks.NETHER_PORTAL)) {lit=true;return;}
        if(failures>85) {stalled=true;w.action="Looking for a clearer build site";return;}
        if(wait>0){wait--;return;}
        if(w.bag.count(s->FILL.contains(s.getItem()))<missingSupports()) {
            if(supplyUntil==0){supplyUntil=bot.tickCount+410;w.reset();}
            if(bot.tickCount>supplyUntil){stalled=true;w.action="Missing corner blocks";return;}
            w.survey.protectedSite=site();
            try{w.gatherSupports();}finally{w.survey.protectedSite=null;}
            w.action="Gathering portal supports";return;
        }
        if(supplyUntil>0){w.reset();supplyUntil=failures=0;}
        Vec3 dir=Vec3.atBottomCenterOf(stand).subtract(bot.position());
        if(dir.horizontalDistance()>0.26) {
            if(dir.horizontalDistance()>1.5) {
                if (!w.travel(stand,0.2,false)) failures++;
            } else {
                Drive.look(bot,Vec3.atCenterOf(stand).add(0,1,0));Drive.steer(bot,dir,Math.min(0.65,dir.horizontalDistance()),false,false);
            }
            failures++;
            return;
        }
        // Clear the work space before placing any frame blocks.
        for(int dy=2;dy<=3;dy++)if(!clear(stand.above(dy)))return;
        for(int y=1;y>=0;y--)for(int x=0;x<=1;x++)
            if(!clear(stand.relative(front).relative(right,x).above(y)))return;
        for(int y=0;y<=2;y++)for(int x=0;x<=1;x++)if(!clear(at(x,y)))return;

        for(int[] cell:FRAME) {
            int x=cell[0],y=cell[1];
            BlockPos p=at(x,y);
            boolean corner=y==3 && (x==-1 || x==2);
            if(level.getBlockState(p).is(Blocks.OBSIDIAN) || corner && Terrain.floor(level,p))continue;
            if(!clear(p))return;
            if(y==0 && !Terrain.floor(level,p.below())) {
                Item fill=spare();
                if(fill==null || !w.hands.place(fill,p.below()))failures++;
                else failures=0;
                return;
            }
            Item material=corner?spare():Items.OBSIDIAN;
            if(material==null || !w.bag.has(material)) {w.action=corner?"Need scaffold blocks":"Need more obsidian";failures++;return;}
            if(w.hands.place(material,p)) {failures=0;wait=2;return;}
            if(y>=3 && Terrain.open(level,stand) && w.pillar()) {failures++;return;}
            if (bot.getEyeY()<p.getY()+0.05 && bot.onGround())Drive.jump(bot,true);
            failures++;return;
        }
        w.action="Lighting Nether portal";
        BlockPos bottom=at(0,-1);
        var hit=Terrain.see(bot,bottom);
        if(hit!=null && hit.getDirection()==Direction.UP && w.bag.equip(Items.FLINT_AND_STEEL)) {
            w.hands.use(hit);
            lit=level.getBlockState(center).is(Blocks.NETHER_PORTAL);
        }
        if (!lit)failures++;
    }
}
