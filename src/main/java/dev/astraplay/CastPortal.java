package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * A single-bucket lava pool route. Every material comes from the runner's
 * inventory. Vanilla bucket use, fluid ticks and fire build and activate the frame.
 */
final class CastPortal {
    // For each water column, cast only cells next to that column. The final
    // corner source lets us close the second lintel and retain our water.
    private static final int[][][] POURS={
        {{-1,0},{-1,1},{-1,2},{0,-1}},
        {{0,3},{2,0},{2,1},{2,2},{1,-1}},
        {{1,3}}
    };
    private static final List<Item> BLOCKS=List.of(Items.COBBLESTONE,Items.COBBLED_DEEPSLATE,
            Items.DIRT,Items.NETHERRACK,Items.ANDESITE,Items.GRANITE,Items.DIORITE,Items.STONE,Items.DEEPSLATE,Items.BLACKSTONE);
    private final Worker w;
    private final ServerPlayer bot;
    private final ServerLevel world;
    private final BlockPos stand,base;
    private final Direction front,right;
    private final ArrayList<BlockPos> sources=new ArrayList<>();
    private int started;
    private int phase,index,lastStep,needed,tries;
    private BlockPos pouredWater,lastScoop;
    private boolean cleared,backed,drained,ready,aborting;
    boolean lit,stalled;
    int poured;
    String reason="";
    CastPortal(Worker worker,BlockPos stand,Direction front) {
        this.stand=stand;this.front=front;right=front.getClockWise();
        w=worker;bot=w.bot;world=bot.level();
        base=stand.relative(front,2);started=lastStep=bot.tickCount;
    }
    CompoundTag saveTask(){
        var d=new CompoundTag();
        TaskState.put(d,"Stand",stand);d.putString("Front",front.name());
        d.putLongArray("Sources",sources.stream().mapToLong(BlockPos::asLong).toArray());
        d.putInt("Phase",phase);d.putInt("Index",index);d.putInt("Needed",needed);
        d.putInt("Age",bot.tickCount-started);d.putInt("Idle",bot.tickCount-lastStep);d.putInt("Tries",tries);
        d.putBoolean("Water",pouredWater!=null);TaskState.put(d,"Scoop",lastScoop);
        d.putBoolean("Cleared",cleared);d.putBoolean("Backed",backed);d.putBoolean("Drained",drained);
        d.putBoolean("Ready",ready);d.putBoolean("Aborting",aborting);
        return d;
    }

    static CastPortal restore(Worker w,CompoundTag d){
        var stand=TaskState.pos(d,"Stand",w.bot,64);
        var front=TaskState.facing(d);
        if(stand==null || front==null)return null;
        var plan=new CastPortal(w,stand,front);
        // The original bank is no longer pristine. Keep the source list, but only
        // allow cells in the original search strip and recheck lava on every scoop.
        long[] sources=d.getLongArray("Sources").orElse(null);
        if(sources==null || sources.length<10 || sources.length>28)return null;
        for(long encoded:sources){
            var p=BlockPos.of(encoded);
            int dx=p.getX()-stand.getX(),dz=p.getZ()-stand.getZ();
            int depth=-dx*front.getStepX()-dz*front.getStepZ();
            int x=dx*plan.right.getStepX()+dz*plan.right.getStepZ();
            if(p.getY()!=stand.getY()-1 || depth<1 || depth>4 || Math.abs(x)>3 || plan.sources.contains(p))return null;
            plan.sources.add(p);
        }
        plan.phase=d.getIntOr("Phase",-1);plan.index=d.getIntOr("Index",-1);
        if(plan.phase<0 || plan.phase>POURS.length || plan.index<0 ||
                plan.index>(plan.phase==POURS.length?0:POURS[plan.phase].length))return null;
        if(d.getBooleanOr("Water",false)){
            if(plan.phase>=POURS.length)return null;
            plan.pouredWater=plan.cell(plan.phase,3);
        }
        plan.lastScoop=TaskState.pos(d,"Scoop",w.bot,72);
        if(plan.lastScoop!=null && !plan.sources.contains(plan.lastScoop))return null;
        plan.needed=d.getIntOr("Needed",0);
        if(plan.needed<3 || plan.needed>19)return null;
        plan.started-=TaskState.number(d,"Age",1401);plan.lastStep-=TaskState.number(d,"Idle",261);
        plan.tries=TaskState.number(d,"Tries",461);
        plan.cleared=d.getBooleanOr("Cleared",false);plan.backed=d.getBooleanOr("Backed",false);
        plan.drained=d.getBooleanOr("Drained",false);plan.ready=d.getBooleanOr("Ready",false);
        plan.aborting=d.getBooleanOr("Aborting",false);
        plan.poured=plan.index;
        for(int i=0;i<plan.phase;i++)plan.poured+=POURS[i].length;
        plan.validateOnResume=true;
        return plan;
    }

    private boolean validateOnResume;
    private boolean intact(){
        if(pouredWater!=null && !Survey.Find.WATER.check.test(world.getBlockState(pouredWater)))return false;
        int left=poured;
        for(var group:POURS)for(var xy:group){
            if(left--<=0)return true;
            if(!world.getBlockState(cell(xy[0],xy[1])).is(Blocks.OBSIDIAN))return false;
        }
        return true;
    }

    CastPortal resume(Worker next) {
        CastPortal active=new CastPortal(next,stand,front);
        active.sources.addAll(sources);
        active.phase=phase;active.index=index;active.needed=needed;active.poured=poured;
        active.pouredWater=pouredWater;active.lastScoop=lastScoop;
        active.cleared=cleared;active.backed=backed;active.drained=drained;
        active.ready=ready;active.aborting=aborting;
        return active;
    }
    void regroup(){lastStep=bot.tickCount;}
    BlockPos entrance(){return base;}
    PortalSite site(){return new PortalSite(bot,base,stand);}
    private BlockPos cell(int x,int y){return base.relative(right,x).above(y);}
    private BlockPos trench(int x){return cell(x,-1).relative(front.getOpposite());}
    private BlockPos rear(int x,int y){return cell(x,y).relative(front);}
    private boolean solid(BlockPos p) {
        if(!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p))return false;
        var b=world.getBlockState(p);
        return !b.hasBlockEntity() && !Terrain.danger(b) && b.getFluidState().isEmpty() && b.isCollisionShapeFullBlock(world,p);
    }
    private boolean air(BlockPos p){
        if(!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p))return false;
        BlockState state=world.getBlockState(p);
        return state.getFluidState().isEmpty() && state.canBeReplaced() && !state.hasBlockEntity();
    }
    private boolean safeFloor(BlockPos p) {
        if(!solid(p) || !Hands.natural(world.getBlockState(p)) || !solid(p.below()))return false;
        for(Direction d:Direction.Plane.HORIZONTAL)if(!solid(p.relative(d)))return false;
        return true;
    }
    boolean needsBlocks(){return !ready && stock()<needed;}
    int stock(){return w.bag.count(s->BLOCKS.contains(s.getItem()));}
    private Item block() {for(Item item:BLOCKS)if(w.bag.has(item))return item;return null;}
    private boolean lava(BlockPos p) {
        return world.isLoaded(p) && Survey.Find.LAVA.check.test(world.getBlockState(p)) && Terrain.open(world,p.above());
    }
    private boolean valid() {
        if(!solid(stand.below()) || !Terrain.stand(world,stand) || !air(stand) || !air(stand.above()) ||
           !air(stand.above(2)) || !air(stand.above(3)) || !air(stand.above(4)))return false;
        // All ten scoops must be in reach from a dry bank. Aim at the upper part
        // of each source. Do not count flowing lava or lava behind a wall.
        Vec3 eye=Vec3.atBottomCenterOf(stand).add(0,1.62,0);
        for(int depth=1;depth<=4;depth++)for(int x=-3;x<=3;x++) {
            BlockPos p=stand.below().relative(front,-depth).relative(right,x);
            if(!lava(p))continue;
            Vec3 target=Vec3.atCenterOf(p).add(0,.25,0);
            if(eye.distanceToSqr(target)>18.8)continue;
            var hit=world.clip(new ClipContext(eye,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.SOURCE_ONLY,bot));
            if(p.equals(hit.getBlockPos()) && hit.getType()==HitResult.Type.BLOCK)sources.add(p);
        }
        if(sources.size()<10)return false;
        needed=3; // two temporary drain cells and one step for high placements
        for(int x=-1;x<=2;x++) {
            if(!solid(cell(x,-1)) || !solid(rear(x,-1)))return false;
            if((x==0 || x==1) && (!safeFloor(cell(x,-1)) || !safeFloor(trench(x))))return false;
            for(int y=0;y<=3;y++) {
                if(!air(cell(x,y)) || !air(cell(x,y).relative(front.getOpposite())))return false;
                if(air(rear(x,y)))needed++;
                else if(!solid(rear(x,y)))return false;
            }
        }
        return true;
    }
    /** Look for banks around the first exposed edge, with a small per-tick budget. */
    static final class Search {
        private final Worker w;
        private final BlockPos edge;
        private final ArrayList<BlockPos> cells=new ArrayList<>();
        private int cursor;
        boolean done;
        Search(Worker worker,BlockPos p) {
            w=worker;edge=p;
            for(var q:BlockPos.withinManhattan(p,5,0,5))
                if(q.distSqr(p)<=27)cells.add(q.immutable());
        }
        CastPortal next() {
            var world=w.bot.level();
            int budget=4;
            while(cursor<cells.size() && budget>0) {
                var p=cells.get(cursor++);
                if(!world.isLoaded(p) || !Survey.Find.LAVA.check.test(world.getBlockState(p)) || !Terrain.open(world,p.above()))continue;
                for(var dir:Direction.Plane.HORIZONTAL) {
                    var bank=p.relative(dir).above();
                    if(!Terrain.stand(world,bank) || w.survey.team!=null && w.survey.team.taken(w.bot,bank))continue;
                    budget--;
                    var plan=new CastPortal(w,bank,dir);
                    if(plan.valid()){done=true;return plan;}
                }
            }
            done=cursor>=cells.size();
            return null;
        }
        BlockPos edge(){return edge;}
    }
    private void step(){lastStep=bot.tickCount;tries=0;}
    private void abort(String message){
        if(aborting)return;
        reason=message;aborting=true;w.hands.stop();step();
        AstraPlay.note(bot.getPlainTextName()+" • Pool skipped • "+message);
    }
    private boolean reached() {
        var d=Vec3.atBottomCenterOf(stand).subtract(bot.position());
        if(d.horizontalDistance()<.19 && d.y<=.30 && d.y>=-2.65)return true;
        if(bot.tickCount-started>720 || ++tries>460){abort("bank out of reach");return false;}
        w.action="Moving to lava bank";
        if(d.horizontalDistance()<1.45 && Math.abs(d.y)<1.5) {
            Drive.look(bot,Vec3.atCenterOf(stand).add(0,1,0));
            Drive.steer(bot,d,Math.min(.60,d.horizontalDistance()),false,d.y>.48 && bot.onGround());
        } else if(!w.travel(stand,.17,false))abort("no dry route");
        return false;
    }
    private boolean prepare() {
        if(!cleared) {
            w.action="Digging portal footing";
            for(var p:List.of(trench(0),trench(1),cell(0,-1),cell(1,-1))) {
                if(world.getBlockState(p).isAir())continue;
                if(!Hands.natural(world.getBlockState(p)) || !solid(p.below())){abort("unsafe footing");return false;}
                if(w.hands.mine(p))step();
                return false;
            }
            cleared=true;step();
        }
        if(!backed) {
            w.action="Building casting wall";
            for(int y=0;y<=3;y++)for(int x=-1;x<=2;x++){
                var p=rear(x,y);
                if(solid(p))continue;
                Item material=block();
                if(material==null || !air(p)){abort("missing scaffold");return false;}
                if(w.hands.place(material,p)){step();return false;}
                if(y>=2 && air(stand))w.pillar();
                else if(y>=2 && bot.onGround())Drive.jump(bot,true);
                return false;
            }
            backed=true;step();
        }
        if(!air(stand)){
            if(!Hands.natural(world.getBlockState(stand))){abort("obstructed bank");return false;}
            w.action="Removing temporary step";
            if(w.hands.mine(stand))step();
            return false;
        }
        return bot.onGround();
    }
    private boolean execute(Item item,Vec3 target,BlockPos expected,boolean scoop) {
        var eye=bot.getEyePosition();
        Vec3 direction=target.subtract(eye);
        if(direction.lengthSqr()<1e-5)return false;
        var mode=scoop?ClipContext.Fluid.SOURCE_ONLY:ClipContext.Fluid.NONE;
        var hit=world.clip(new ClipContext(eye,eye.add(direction.normalize().scale(bot.blockInteractionRange())),ClipContext.Block.OUTLINE,mode,bot));
        if(hit.getType()!=HitResult.Type.BLOCK || !(scoop?hit.getBlockPos():hit.getBlockPos().relative(hit.getDirection())).equals(expected))return false;
        if(!w.bag.equip(item))return false;
        Drive.look(bot,target);
        // Check the actual rounded player rotation too, so a near-edge ray can
        // never release lava on the wrong side of the supporting block.
        hit=world.clip(new ClipContext(eye,eye.add(bot.getViewVector(1.0F).scale(bot.blockInteractionRange())),ClipContext.Block.OUTLINE,mode,bot));
        if(hit.getType()!=HitResult.Type.BLOCK || !(scoop?hit.getBlockPos():hit.getBlockPos().relative(hit.getDirection())).equals(expected))return false;
        var used=bot.gameMode.useItem(bot,world,bot.getMainHandItem(),InteractionHand.MAIN_HAND);
        if(!used.consumesAction())return false;
        bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));step();return true;
    }
    private static final double[] AIM={0,.36,-.36,.45,-.45};
    private boolean scoop(BlockPos p,Item result) {
        if(!w.bag.has(Items.BUCKET))return false;
        for(double y:new double[]{.20,-.19,.31,-.36})for(double x:AIM) {
            Vec3 point=Vec3.atCenterOf(p).relative(right,x).add(0,y,0);
            if(execute(Items.BUCKET,point,p,true))return w.bag.has(result);
        }
        return false;
    }
    static boolean clearForLava(ServerLevel world,BlockPos at) {
        return world.getEntitiesOfClass(net.minecraft.world.entity.Entity.class,new AABB(at).inflate(.2),e->e.isAlive() &&
                (e instanceof net.minecraft.world.entity.LivingEntity || e instanceof net.minecraft.world.entity.item.ItemEntity)).isEmpty();
    }
    private boolean pour(Item item,BlockPos at) {
        if(!w.bag.has(item) || !world.isLoaded(at) || !world.getWorldBorder().isWithinBounds(at))return false;
        BlockState state=world.getBlockState(at);
        if(!state.canBeReplaced() || state.hasBlockEntity())return false;
        if(item==Items.LAVA_BUCKET && (!cooled(at) || !clearForLava(world,at)))return false;
        for(Direction d:List.of(front,Direction.DOWN,right,right.getOpposite(),Direction.UP)) {
            BlockPos support=at.relative(d);
            if(!solid(support))continue;
            Vec3 face=Vec3.atCenterOf(support).relative(d.getOpposite(),.497);
            for(double y:AIM)for(double x:AIM) {
                var target=face.relative(d.getAxis().isVertical()?front:Direction.UP,y)
                        .relative(d.getAxis()==right.getAxis()?front:right,x);
                if(execute(item,target,at,false))return true;
            }
        }
        return false;
    }
    private boolean cooled(BlockPos p) {
        for(var dir:Direction.values())if(dir!=Direction.DOWN && world.getFluidState(p.relative(dir)).is(FluidTags.WATER))return true;
        return false;
    }
    private boolean waterBack() {
        if(pouredWater==null)return true;
        if(!Survey.Find.WATER.check.test(world.getBlockState(pouredWater))){abort("water source lost");return false;}
        if(scoop(pouredWater,Items.WATER_BUCKET)){pouredWater=null;return true;}
        return false;
    }
    private void cast() {
        if(phase>=POURS.length){finish();return;}
        if(pouredWater==null) {
            w.action="Setting water • "+poured+"/10";
            var p=cell(phase,3);
            if(pour(Items.WATER_BUCKET,p) && Survey.Find.WATER.check.test(world.getBlockState(p)))pouredWater=p;
            return;
        }
        if(index==POURS[phase].length){
            w.action="Recovering water";
            if(waterBack()) {phase++;index=0;step();}
            return;
        }
        var xy=POURS[phase][index];
        var p=cell(xy[0],xy[1]);
        w.action="Casting obsidian • "+poured+"/10";
        if(world.getBlockState(p).is(Blocks.OBSIDIAN)){poured++;index++;step();return;}
        if(!cooled(p)){w.action="Waiting for water • "+poured+"/10";return;}
        if(!w.bag.has(Items.LAVA_BUCKET)) {
            for(var source:sources)if(lava(source) && scoop(source,Items.LAVA_BUCKET)) {
                lastScoop=source;w.action="Scooping lava • "+(poured+1)+"/10";
                return;
            }
            if(++tries>15)abort("not enough reachable lava");
            return;
        }
        if(pour(Items.LAVA_BUCKET,p)) {
            if(world.getBlockState(p).is(Blocks.OBSIDIAN)) {poured++;index++;lastScoop=null;}
            else abort("water stopped flowing");
        }
    }
    private void finish(){
        if(!drained) {
            w.action="Draining portal";
            for(int x=0;x<2;x++)for(int y=-1;y<3;y++)
                if(!world.getFluidState(cell(x,y)).isEmpty() || !world.getFluidState(trench(x)).isEmpty())return;
            drained=true;step();
        }
        for(int x=0;x<2;x++) {
            BlockPos p=trench(x);
            if(!solid(p) && block()!=null) {
                if(w.hands.place(block(),p)){step();return;}
                if(++tries<20)return;
            }
        }
        w.action="Lighting cast portal";
        for(int x=0;x<2;x++) {
            var bottom=cell(x,-1);
            var hit=Terrain.see(bot,bottom);
            if(hit!=null && hit.getDirection()==Direction.UP && w.bag.equip(Items.FLINT_AND_STEEL)){
                w.hands.use(hit);
                if(world.getBlockState(base).is(Blocks.NETHER_PORTAL)){lit=true;return;}
            }
        }
    }
    void tick(){
        if(lit || stalled)return;
        if(world!=bot.level() || !world.isLoaded(stand)){stalled=true;return;}
        if(validateOnResume){
            validateOnResume=false;
            if(world.getBlockState(base).is(Blocks.NETHER_PORTAL)){lit=true;return;}
            if(!intact())abort("casting site changed");
        }
        if(bot.tickCount-lastStep>(phase>=POURS.length?260:155) || bot.tickCount-started>1400)abort("no progress at "+poured+"/10");
        if(aborting) {
            // Return a carried bucket to its own source when safe. Do not pour
            // onto land to empty the bucket. A filled bucket can stay in the bag.
            w.action="Leaving casting site";
            if(w.bag.has(Items.LAVA_BUCKET) && lastScoop!=null && world.getBlockState(lastScoop).isAir() &&
               clearForLava(world,lastScoop) &&
               execute(Items.LAVA_BUCKET,Vec3.atCenterOf(lastScoop.below()).add(0,.48,0),lastScoop,false))return;
            if(pouredWater!=null && w.bag.has(Items.BUCKET) && bot.tickCount-lastStep<12 && !waterBack())return;
            stalled=true;return;
        }
        if(!ready){
            if(needsBlocks()) {
                w.action="Gathering casting blocks";
                if(bot.tickCount-started>470){abort("not enough blocks");return;}
                w.survey.protectedSite=site();
                try{w.gatherSupports();}finally{w.survey.protectedSite=null;}
                lastStep=bot.tickCount;return;
            }
            ready=true;w.reset();step();
        }
        if(!reached())return;
        if(!prepare())return;
        cast();
    }
}
