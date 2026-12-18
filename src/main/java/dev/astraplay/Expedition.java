package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import net.minecraft.server.level.ServerPlayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static dev.astraplay.Survey.Find;

/** Later survival stages. This is a modded route, with a loaded-block survey and stronghold guidance. */
final class Expedition {
    private final Runner r;
    private final Worker w;
    private final ServerPlayer a;
    private final Bag bag;
    private final Survey nearby, farther, springs, pools;
    private final DragonBattle dragon;
    private BlockPos portal,netherHome,route,frame,destination,water,fluid,crust,fort,spawner;
    private FortressRoute fortresses;
    private final StrongholdTravel journey=new StrongholdTravel();
    private BlockPos fortressGoal,approach;
    private int fortressRetry,changeApproach;
    private PortalBuilder build;
    private CastPortal cast;
    private CastPortal.Search bank;
    private int poolAt,spawnerSince;
    private java.util.Set<Integer> fallenDrops=java.util.Set.of();
    private int collectUntil,relayUntil;

    // Keep the living runner's inventory and health. A nearby team member
    // can resume the exact frame, including a partly completed bucket pour.
    void takeOver(Expedition prior,Avatar fallen) {
        if(a.level()!=fallen.level() || a.level().dimension()!=Level.OVERWORLD ||
            a.distanceToSqr(fallen)>24*24 || inFinalApproach() || casting() ||
            build!=null || portal!=null || r.fire.busy())return;
        if(prior.portal!=null && a.level().isLoaded(prior.portal) &&
                a.level().getBlockState(prior.portal).is(Blocks.NETHER_PORTAL))portal=prior.portal;
        else if(prior.casting())cast=prior.cast.resume(w);
        else if(prior.build!=null && !prior.build.stalled)build=prior.build.resume(w);
        else return;
        w.reset();w.recovery.clear();nearby.clear();
        searchPortal=false;scanAfter=a.tickCount+500;cool=0;
        fallenDrops=java.util.Set.copyOf(fallen.leftBehind);
        collectUntil=a.tickCount+310;relayUntil=a.tickCount+950;
        if(portal!=null)r.mark(9,"Nether portal");
        AstraPlay.note(a.getPlainTextName()+" • Taking over the portal");
    }
    private boolean reclaim(){
        if(a.tickCount>=collectUntil)return false;
        // Recover the irreplaceable parts first. A path failure for one
        // scattered item should not abandon everything else on the ground.
        net.minecraft.world.entity.item.ItemEntity nearest=null;
        double best=Double.POSITIVE_INFINITY;
        for(int id:fallenDrops){
            if(!(a.level().getEntity(id) instanceof net.minecraft.world.entity.item.ItemEntity drop) ||
                !drop.isAlive() || drop.isInLava() || !w.canCollect(id) || a.distanceToSqr(drop)>26*26 ||
                Math.abs(drop.getY()-a.getY())>5)continue;
            var stack=drop.getItem();
            int rank=stack.is(Items.WATER_BUCKET) || stack.is(Items.LAVA_BUCKET) || stack.is(Items.OBSIDIAN)?0:
                stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.BUCKET)?1:stack.is(net.minecraft.tags.ItemTags.PICKAXES)?2:3;
            double score=rank*1000+a.distanceToSqr(drop);
            if(score<best){nearest=drop;best=score;}
        }
        if(nearest!=null){
            w.collectTarget(nearest);
            return true;
        }
        return w.survey.team!=null && w.survey.team.recoverDrops(w);
    }
    boolean fromBuilder(int id){return fallenDrops.contains(id) && a.tickCount<collectUntil;}
    boolean relaying() {
        return a.tickCount<relayUntil && (portal!=null || build!=null || casting());
    }
    boolean buildingFrame(){return build!=null && !build.stalled || casting() || portal!=null;}
    boolean frameReady(){
        return a.level().dimension()==Level.OVERWORLD && !inFinalApproach() &&
            (buildingFrame() || bag.count(Items.OBSIDIAN)>=10 && bag.has(Items.FLINT_AND_STEEL));
    }
    boolean needsScaffold(){return cast!=null && cast.needsBlocks() || build!=null && build.needsBlocks();}
    boolean casting(){return cast!=null && !cast.stalled && !cast.lit;}
    private int cool,scanAfter,obsidianCheck,searchAt,enterTime,seekAttempts,castTime,locateRetry,gearTime;
    private boolean searchPortal=true,returned;
    boolean finished;
    static final int EYES=13;

    Expedition(Runner runner) {
        r=runner;w=r.w;a=w.bot;bag=r.bag;
        nearby=new Survey(a);farther=new Survey(a);springs=new Survey(a);pools=new Survey(a);dragon=new DragonBattle(r);
    }

    private int restoreUntil;
    CompoundTag saveTask(){
        var d=new CompoundTag();
        int t=a.tickCount;
        TaskState.put(d,"Portal",portal);TaskState.put(d,"Home",netherHome);
        TaskState.put(d,"Door",doorway);TaskState.put(d,"Route",route);
        TaskState.put(d,"Frame",frame);TaskState.put(d,"End",destination);
        TaskState.put(d,"Water",water);TaskState.put(d,"Fluid",fluid);TaskState.put(d,"Crust",crust);
        TaskState.put(d,"Fort",fort);TaskState.put(d,"Spawner",spawner);
        TaskState.put(d,"FortressGoal",fortressGoal);
        TaskState.deadline(d,"FortressRetry",t,fortressRetry);
        d.putBoolean("ReturnForEyes",returnForEyes);d.putBoolean("Returned",returned);
        d.putBoolean("Finished",finished);d.putBoolean("SearchPortal",searchPortal);
        if(casting())d.put("Cast",cast.saveTask());
        else if(build!=null && !build.stalled && !build.lit)d.put("Build",build.saveTask());
        d.putInt("Entered",t-enterTime);d.putInt("Seeking",seekAttempts);
        if(crust!=null)d.putInt("Cooling",t-castTime);
        if(spawner!=null)d.putInt("SpawnerAge",t-spawnerSince);
        TaskState.deadline(d,"Relay",t,relayUntil);TaskState.deadline(d,"Pool",t,poolAt);
        TaskState.deadline(d,"Scan",t,scanAfter);TaskState.deadline(d,"Search",t,searchAt);
        TaskState.deadline(d,"Locate",t,locateRetry);TaskState.deadline(d,"Cool",t,cool);
        TaskState.deadline(d,"Obsidian",t,obsidianCheck);TaskState.deadline(d,"Gear",t,gearTime);
        return d;
    }

    void loadTask(CompoundTag d){
        if(d.isEmpty())return;
        int t=a.tickCount;
        enterTime=t-TaskState.number(d,"Entered",41);
        netherHome=TaskState.pos(d,"Home",a,0);
        doorway=TaskState.target(d,"Door",a,8,Find.PORTAL.check);
        portal=TaskState.target(d,"Portal",a,128,Find.PORTAL.check);
        finished=d.getBooleanOr("Finished",false);
        scanAfter=TaskState.until(d,"Scan",t,500);searchAt=TaskState.until(d,"Search",t,700);
        cool=TaskState.until(d,"Cool",t,5);
        restoreUntil=t+60;
        if(a.level().dimension()==Level.NETHER){
            if(a.level().structureManager().shouldGenerateStructures()){
                fortressGoal=TaskState.pos(d,"FortressGoal",a,0);
                fortressRetry=TaskState.until(d,"FortressRetry",t,240);
            }
            fort=TaskState.target(d,"Fort",a,160,Find.FORTRESS.check);
            spawner=TaskState.target(d,"Spawner",a,128,Find.SPAWNER.check);
            spawnerSince=t-TaskState.number(d,"SpawnerAge",1101);
            return;
        }
        if(a.level().dimension()!=Level.OVERWORLD)return;
        returned=d.getBooleanOr("Returned",false);
        returnForEyes=d.getBooleanOr("ReturnForEyes",false);
        route=TaskState.pos(d,"Route",a,0);
        frame=TaskState.target(d,"Frame",a,150,Find.END_FRAME.check);
        destination=TaskState.target(d,"End",a,128,Find.END_PORTAL.check);
        water=TaskState.target(d,"Water",a,128,Find.WATER.check);
        fluid=TaskState.target(d,"Fluid",a,128,s->Find.LAVA.check.test(s) || Find.WATER.check.test(s));
        crust=TaskState.pos(d,"Crust",a,32);
        seekAttempts=TaskState.number(d,"Seeking",2001);castTime=t-TaskState.number(d,"Cooling",141);
        poolAt=TaskState.until(d,"Pool",t,900);relayUntil=TaskState.until(d,"Relay",t,950);
        locateRetry=TaskState.until(d,"Locate",t,1200);obsidianCheck=TaskState.until(d,"Obsidian",t,220);
        gearTime=TaskState.until(d,"Gear",t,105);
        if(portal==null){
            cast=CastPortal.restore(w,d.getCompoundOrEmpty("Cast"));
            if(cast==null)build=PortalBuilder.restore(w,d.getCompoundOrEmpty("Build"));
        }
        searchPortal=portal==null && cast==null && build==null &&
            (d.getBooleanOr("SearchPortal",true) || d.contains("Portal") || d.contains("Cast") || d.contains("Build"));
    }

    private boolean waitingForSite(){
        if(a.tickCount>=restoreUntil)return false;
        BlockPos p=cast!=null?cast.entrance():build!=null?build.entrance():portal;
        if(p!=null){
            int r=cast!=null || build!=null?6:0;
            if(!a.level().isLoaded(p.offset(-r,0,-r)) || !a.level().isLoaded(p.offset(r,0,r)) ||
               !a.level().isLoaded(p.offset(-r,0,r)) || !a.level().isLoaded(p.offset(r,0,-r)))return true;
        }
        restoreUntil=0;
        return false;
    }

    PortalSite site() {
        if(cast!=null && !cast.stalled && cast.site().level()==a.level())return cast.site();
        if(portal!=null && portal.distSqr(a.blockPosition())<81) {
            if(build!=null && build.entrance().equals(portal))return build.site();
            return new PortalSite(a,portal,portal);
        }
        if(a.level().dimension()!=Level.OVERWORLD)return null;
        if(build!=null && !build.stalled)return build.site();
        var pos=crust!=null?crust:fluid!=null && bag.has(Items.WATER_BUCKET)?fluid:w.miningObsidian();
        if(pos==null || pos.distSqr(a.blockPosition())>30)return null;
        return new PortalSite(a,pos,a.blockPosition());
    }
    private BlockPos doorway,exit;
    private int exitAt;
    private boolean returnForEyes;

    private BlockPos nearbyDoorway(){
        var world=a.level();
        for(var p:BlockPos.withinManhattan(a.blockPosition(),2,2,2))
            if(world.isLoaded(p) && world.getBlockState(p).is(Blocks.NETHER_PORTAL) &&
               !world.getBlockState(p.below()).is(Blocks.NETHER_PORTAL))return p.immutable();
        return null;
    }

    // Clear the portal plane before targeting a mob. Backpedalling in a
    // fight otherwise sends a runner home before it has collected eyes.
    boolean clearDoorway(){
        ServerLevel world=a.level();
        if(world.dimension()==Level.END)return false;
        if((doorway==null || a.blockPosition().distSqr(doorway)>36) && PortalTransit.lit(world,a.blockPosition())) {
            doorway=nearbyDoorway();exit=null;
        }
        if(doorway==null || a.blockPosition().distSqr(doorway)>36)return false;
        boolean intentional=world.dimension()==Level.NETHER?bag.count(Items.ENDER_EYE)>=EYES:returnForEyes || portal!=null;
        if(intentional && !a.isOnPortalCooldown() && a.tickCount-enterTime>=12)return false;
        boolean inside=world.getBlockState(a.blockPosition()).is(Blocks.NETHER_PORTAL);
        if(!inside && (a.tickCount-enterTime>20 || a.blockPosition().distSqr(doorway)>6))return false;
        if(exit==null || a.tickCount>=exitAt || !Terrain.stand(world,exit)){
            exit=null;exitAt=a.tickCount+24;
            double best=Double.POSITIVE_INFINITY;
            for(var p:BlockPos.withinManhattan(doorway,3,1,3)){
                if(!Terrain.stand(world,p) || world.getBlockState(p).is(Blocks.NETHER_PORTAL) ||
                    !world.getFluidState(p).isEmpty())continue;
                var feet=Vec3.atBottomCenterOf(p);
                double cost=a.position().distanceToSqr(feet)+Math.abs(p.getY()-doorway.getY())*3+
                    (p.distSqr(doorway)<4?5:0);
                if(cost>=best || !Terrain.clear(a,feet.add(0,1.1,0)))continue;
                exit=p.immutable();best=cost;
            }
        }
        if(exit==null)return false;
        w.action="Leaving the portal";
        if(!w.nav.go(exit,.28)){exit=null;w.nav.reset();}
        return true;
    }
    boolean goingBack(){return returnForEyes && portal!=null;}
    void arrived() {
        restoreUntil=0;
        relayUntil=collectUntil=0;fallenDrops=java.util.Set.of();
        build=null;cast=null;bank=null;pools.clear();poolAt=0;
        nearby.clear();farther.clear();springs.clear();w.nav.reset();
        route=frame=portal=destination=water=fluid=crust=null;
        journey.clear();
        fort=spawner=fortressGoal=approach=null;fortressRetry=changeApproach=0;
        scanAfter=searchAt=cool=0;searchPortal=true;enterTime=a.tickCount;
        returnForEyes=false;exit=null;doorway=nearbyDoorway();safeBank=null;
        if (a.level().dimension()==Level.NETHER) {
            returned=false;r.mark(10,"In the Nether");
            netherHome=doorway!=null?doorway:a.blockPosition();
        } else if(a.level().dimension()==Level.OVERWORLD && netherHome!=null) {
            returned=bag.count(Items.ENDER_EYE)>=12;
            if(returned)r.mark(13,"Back in the Overworld");
            else {
                portal=doorway;returnForEyes=true;
                AstraPlay.note(a.getPlainTextName()+" • Returning to the Nether for supplies");
            }
        } else if(a.level().dimension()==Level.END)r.mark(16,"In the End");
    }

    void retry() {
        journey.retry();
        if(water!=null)springs.skip(water);
        if(fluid!=null)springs.skip(fluid);
        fluid=water=null;
        nearby.clear();farther.clear();springs.clear();
        searchAt=scanAfter=gearTime=obsidianCheck=seekAttempts=0;
        if(build!=null && build.stalled)build=null;
        if(portal==null && build==null)searchPortal=true;
        if(spawner!=null && spawner.distSqr(a.blockPosition())>64){nearby.skip(spawner);spawner=null;}
        if(fort!=null && spawner==null){farther.skip(fort);fort=null;}
    }

    boolean dodge(){return a.level().dimension()==Level.END && dragon.evade();}
    boolean inFinalApproach() {
        return returned || route!=null || bag.count(Items.ENDER_EYE)>=12 || frame!=null || destination!=null;
    }

    void tick() {
        if(a.tickCount<cool)return;
        if(waitingForSite()){w.action="Returning to portal";return;}
        if(a.level().dimension()==Level.END) {
            r.mark(16,"In the End");
            finished=dragon.tick();
            if(finished)r.mark(17,"Dragon defeated");
            return;
        }
        if(a.level().dimension()==Level.NETHER) {
            if(netherHome==null)arrived();
            nether();
            return;
        }
        if(inFinalApproach()) {stronghold();return;}
        if(relaying() && !fallenDrops.isEmpty()){
            if(reclaim()) {
                if(cast!=null)cast.regroup();
                return;
            }
            fallenDrops=java.util.Set.of();
        }
        if(portal!=null && (!a.level().isLoaded(portal) || !a.level().getBlockState(portal).is(Blocks.NETHER_PORTAL)))portal=null;
        if(portal!=null) {
            if(returnForEyes && a.isOnPortalCooldown()){w.action="Waiting for portal cooldown";return;}
            enter(portal,false);return;
        }
        if(cast!=null) {
            cast.tick();
            if(cast.lit) {
                portal=cast.entrance();r.mark(9,"Cast Nether portal");
                AstraPlay.note(a.getPlainTextName()+" • Cast ten obsidian with one bucket");
            } else if(cast.stalled) {
                poolAt=a.tickCount+900;cast=null;bank=null;pools.clear();w.reset();w.recovery.clear();
            }
            return;
        }
        // Finish the initial search for a nearby lit gate, but never interrupt
        // construction or resume a lava search with a complete frame in hand.
        int stock=bag.count(Items.OBSIDIAN);
        if(build==null && (searchPortal || stock<10 && a.tickCount>=scanAfter && w.hands.digging==null)) {
            portal=nearby.seek(Find.PORTAL,44,26);
            if(nearby.done) {nearby.clear();searchPortal=false;scanAfter=a.tickCount+500;}
            if(portal!=null || searchPortal) {w.action="Checking for a portal";return;}
        }
        if(build!=null) {
            build.tick();
            if(build.lit) {portal=build.entrance();r.mark(9,"Nether portal");}
            else if(build.stalled) {build=null;searchPortal=true;w.explore();}
            return;
        }
        if(stock>=10) {
            // PortalBuilder checks the actual corners. Existing ground and
            // other safe solid blocks count too, including Silk Touch stone.
            if(fluid!=null || crust!=null || w.miningObsidian()!=null){
                water=fluid=crust=null;seekAttempts=0;springs.clear();w.reset();
            }
            if(w.survey.team!=null && w.survey.team.sharesBuilder(w)){
                w.action="Guarding portal supplies";return;
            }
            build=PortalBuilder.plan(w);
            if(build==null) {w.action="Finding a portal site";w.explore();cool=a.tickCount+5;}
            else {w.reset();w.recovery.clear();w.action="Building Nether portal";}
            return;
        }
        // A water pickup can immediately unlock the bucket route, even below sea
        // level. Do this before packing a spare table for a diamond expedition.
        if(bag.has(Items.BUCKET) && !bag.has(Items.WATER_BUCKET) && !bag.has(Items.DIAMOND_PICKAXE)) {
            if(water==null && a.tickCount>=searchAt) {
                water=springs.seek(Find.WATER,23,12);
                if(!springs.done){w.action="Looking for water";return;}
                springs.clear();searchAt=a.tickCount+700;
            }
            if(water!=null) {
                if(fillBucket(water,false) || ++seekAttempts>260) {
                    if(bag.has(Items.BUCKET))springs.skip(water);
                    water=null;seekAttempts=0;w.nav.reset();
                }
                return;
            }
        }
        if(bag.has(Items.WATER_BUCKET) && a.tickCount>=poolAt && !bag.has(Items.DIAMOND_PICKAXE)) {
            if(bank==null) {
                pools.team=w.survey.team;
                var edge=pools.seek(Find.LAVA,44,20);
                if(!pools.done){w.action="Searching for a lava pool";return;}
                pools.clear();
                if(edge==null)poolAt=a.tickCount+220;
                else bank=new CastPortal.Search(w,edge);
            }
            if(bank!=null) {
                w.action="Checking lava bank";
                cast=bank.next();
                if(cast!=null){
                    bank=null;w.reset();w.recovery.clear();
                    AstraPlay.note(a.getPlainTextName()+" • Found a lava pool • bucket route");
                    return;
                }
                if(!bank.done)return;
                pools.skip(bank.edge());bank=null;poolAt=a.tickCount+150;
            }
        }
        if(!bag.has(Items.DIAMOND_PICKAXE)) {
            if (!r.sticks(2))return;
            if(bag.count(Items.DIAMOND)<3) {
                if(!r.prepareDiamondPick() || !r.packBench())return;
                w.gather(Find.DIAMOND);return;
            }
            if(!r.bench())return;
            var d=Items.DIAMOND;
            r.make("Crafting diamond pickaxe",3,d,d,d,null,Items.STICK,null,null,Items.STICK,null);
            return;
        }
        r.mark(8,"Diamond pickaxe");
        obsidian();
    }

    private boolean use(Item item, Vec3 point) {
        if(!bag.equip(item))return false;
        Drive.look(a,point);
        var out=a.gameMode.useItem(a,a.level(),a.getMainHandItem(),InteractionHand.MAIN_HAND);
        if (out.consumesAction())a.swing(InteractionHand.MAIN_HAND,!(a instanceof Avatar));
        return out.consumesAction();
    }

    private BlockPos safeBank;
    private int seekBankAt,wetAt;
    boolean escapeLava(){
        var level=a.level();
        boolean lava=a.isInLava();
        if(!lava && !a.isOnFire()){safeBank=null;seekBankAt=0;return false;}
        if(a.isInWater()){w.action="Cooling off";return true;}
        var at=a.blockPosition();
        int t=a.tickCount;
        if(level.dimension()==Level.OVERWORLD && t>=wetAt && bag.has(Items.WATER_BUCKET)){
            wetAt=t+10;
            // Aim at a solid top. Do not put water inside an occupied lava
            // cell or replace a block in the path of another player.
            for(var cell:BlockPos.withinManhattan(at,2,2,2)){
                if(!Terrain.open(level,cell) || !level.getBlockState(cell).canBeReplaced() ||
                    !level.getFluidState(cell).isEmpty() || !Terrain.floor(level,cell.below()) ||
                    !level.getFluidState(cell.below()).isEmpty())continue;
                var top=Vec3.atCenterOf(cell.below()).add(0,.49,0);
                var hit=Terrain.ray(a,top);
                if(hit.getType()!=HitResult.Type.BLOCK || hit.getDirection()!=Direction.UP ||
                    !hit.getBlockPos().equals(cell.below()) || top.distanceTo(a.getEyePosition())>a.blockInteractionRange())continue;
                if(a.isUsingItem())a.stopUsingItem();
                if(use(Items.WATER_BUCKET,top) && Find.WATER.check.test(level.getBlockState(cell))) {
                    crust=cell.immutable();castTime=t;safeBank=null;seekBankAt=0;
                    w.action="Putting out fire";return true;
                }
            }
        }
        if(t>=seekBankAt || safeBank!=null && !Terrain.stand(level,safeBank)) {
            safeBank=null;seekBankAt=t+12;
            double best=Double.MAX_VALUE;
            for(var q:BlockPos.withinManhattan(at,3,2,3)){
                if(!Terrain.stand(level,q))continue;
                boolean wet=level.getFluidState(q).is(net.minecraft.tags.FluidTags.WATER);
                if(!wet && (!lava || !level.getFluidState(q.below()).isEmpty()))continue;
                Vec3 feet=Vec3.atBottomCenterOf(q);
                double cost=a.position().distanceToSqr(feet)+(wet?0:6);
                if(cost>=best || !Terrain.clear(a,feet.add(0,1.2,0)))continue;
                safeBank=q.immutable();best=cost;
            }
        }
        if(safeBank==null && !lava)return false;
        w.action="Escaping lava";
        if(safeBank==null)w.explore();
        else {
            var dest=Vec3.atBottomCenterOf(safeBank);
            Drive.look(a,dest.add(0,1.2,0));
            Drive.steer(a,dest.subtract(a.position()),1,false,lava || dest.y>a.getY()+.3);
        }
        if(lava)Drive.jump(a,true);
        return true;
    }

    private boolean fillBucket(BlockPos source,boolean dig) {
        ServerLevel level=a.level();
        if(!level.isLoaded(source) || !Find.WATER.check.test(level.getBlockState(source)))return true;
        w.action="Filling water bucket";
        Vec3 center=Vec3.atCenterOf(source);
        double d=center.distanceTo(a.getEyePosition());
        if(d<=a.blockInteractionRange()+0.35) {
            var hit=level.clip(new ClipContext(a.getEyePosition(),center,ClipContext.Block.OUTLINE,ClipContext.Fluid.SOURCE_ONLY,a));
            if(hit.getType()==HitResult.Type.BLOCK && Find.WATER.check.test(level.getBlockState(hit.getBlockPos()))) {
                use(Items.BUCKET,center);return bag.has(Items.WATER_BUCKET);
            }
            if(dig && hit.getType()==HitResult.Type.BLOCK && Hands.natural(level.getBlockState(hit.getBlockPos()))
                    && w.hands.mine(hit.getBlockPos()))return false;
        }
        if(dig && d>3.5 && w.excavate(source))return false;
        return !w.travel(source,0.32,dig);
    }

    private void abandonPool() {
        if(fluid!=null)springs.skip(fluid);
        fluid=null;seekAttempts=0;w.nav.reset();
    }

    private void obsidian() {
        if(w.collect(s->s.is(Items.OBSIDIAN),12))return;
        if(crust!=null) {
            if(a.tickCount-castTime<=34) {w.action="Cooling lava";return;}
            if(fillBucket(crust,false) || a.tickCount-castTime>140) {
                crust=null;obsidianCheck=0;
            }
            return;
        }
        if(a.tickCount>=obsidianCheck) {
            if(w.mineObsidian()){if(w.miningObsidian()!=null)fluid=null;return;}
            obsidianCheck=a.tickCount+220;
        }
        if(fluid==null && a.tickCount>=gearTime) {
            Find type=bag.has(Items.WATER_BUCKET)?Find.LAVA:Find.WATER;
            fluid=springs.seek(type,46,type==Find.LAVA?84:44);
            if(!springs.done){w.action=type==Find.LAVA?"Looking for lava":"Looking for water";return;}
            springs.clear();seekAttempts=0;w.nav.reset();
            if(fluid==null)gearTime=a.tickCount+105;
        }
        if(fluid==null || !a.level().isLoaded(fluid)) {
            if(fluid!=null)abandonPool();
            w.action="Looking for obsidian";
            if(a.getY()<=-52 || !w.excavate(a.blockPosition().offset(-12,-18,10)))w.explore();
            return;
        }
        if(++seekAttempts>400) {abandonPool();return;}
        if(bag.has(Items.BUCKET)) {
            if(fillBucket(fluid,true))abandonPool();
            return;
        }
        w.action="Preparing obsidian • "+bag.count(Items.OBSIDIAN)+"/10";
        if(!Find.LAVA.check.test(a.level().getBlockState(fluid))) {abandonPool();return;}
        BlockPos bank=null;double best=Double.MAX_VALUE;
        for(Direction dir:Direction.Plane.HORIZONTAL) {
            var ledge=fluid.relative(dir);
            if(!Terrain.floor(a.level(),ledge) || !a.level().getFluidState(ledge).isEmpty())continue;
            double cost=ledge.distSqr(a.blockPosition())+(Terrain.stand(a.level(),ledge.above())?0:3);
            if(cost<best){best=cost;bank=ledge;}
        }
        if(bank==null){abandonPool();return;}
        BlockPos aim=bank.above();
        if(aim.distSqr(a.blockPosition())>13) {
            if(!w.travel(aim,1.25,true))abandonPool();
            return;
        }
        if(!Terrain.open(a.level(),aim)) {
            if(Hands.natural(a.level().getBlockState(aim)) && w.hands.mine(aim))return;
            if(!w.travel(aim,0.25,true))abandonPool();
            return;
        }
        if(!Terrain.open(a.level(),fluid.above())) {
            if(Hands.natural(a.level().getBlockState(fluid.above())) && w.hands.mine(fluid.above()))return;
            if(!w.travel(aim,0.3,true))abandonPool();
            return;
        }
        Vec3 top=Vec3.atCenterOf(bank).add(0,0.49,0);
        var hit=Terrain.ray(a,top);
        if(hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(bank) && hit.getDirection()==Direction.UP
                && use(Items.WATER_BUCKET,top) && bag.has(Items.BUCKET)) {
            crust=aim;castTime=a.tickCount;fluid=null;springs.clear();return;
        }
        if(hit.getType()==HitResult.Type.BLOCK && !hit.getBlockPos().equals(bank)
                && Hands.natural(a.level().getBlockState(hit.getBlockPos())) && w.hands.mine(hit.getBlockPos()))return;
        if(!w.travel(aim,0.22,true) || seekAttempts>400 && aim.equals(a.blockPosition()))abandonPool();
    }

    private void enter(BlockPos p,boolean end) {
        ServerLevel world=a.level();
        w.action=end?"Entering the End":"Entering Nether portal";
        if(!world.isLoaded(p)) {w.travel(p,0.5,false);return;}
        if(end && EndEntry.approach(w,p))return;
        if (!end) {
            var gate=PortalTransit.at(world,p);
            if(gate==null){portal=null;return;}
            if(p.distSqr(a.blockPosition())<=12*12 && !a.isOnPortalCooldown() && w.survey.team!=null)
                w.survey.team.crossTogether(w,gate);
            if(a instanceof Avatar actor && p.distSqr(a.blockPosition())<9)actor.crossing();
            if(PortalTransit.lit(world,a.blockPosition()))return;
            p=gate.entry(0);
        }
        Vec3 delta=Vec3.atBottomCenterOf(p).subtract(a.position());
        if(delta.horizontalDistance()<1.8 && Math.abs(delta.y)<1.65) {
            if(delta.horizontalDistance()>0.15) {
                Drive.look(a,Vec3.atCenterOf(p).add(0,0.4,0));
                Drive.steer(a,delta,Math.clamp(delta.horizontalDistance()*1.5,0.18,0.85),false,delta.y>0.48 || a.horizontalCollision);
            }
            return;
        }
        if(!w.travel(p,0.22,true)) {portal=null;w.nav.reset();w.explore();}
    }

    private boolean craftEyes() {
        if(bag.count(Items.ENDER_EYE)>=EYES)return false;
        if(bag.has(Items.BLAZE_POWDER) && bag.has(Items.ENDER_PEARL)) {
            r.make("Crafting Eyes of Ender",2,Items.BLAZE_POWDER,Items.ENDER_PEARL);
            cool=a.tickCount+4;return true;
        }
        if(bag.has(Items.BLAZE_ROD) && bag.count(Items.BLAZE_POWDER)+bag.count(Items.ENDER_EYE)<EYES) {
            r.make("Making blaze powder",1,Items.BLAZE_ROD);cool=a.tickCount+4;return true;
        }
        return false;
    }

    private int avoidTarget=-1,avoidUntil;
    private boolean hunt(EntityType<?> type,String label,int radius) {
        Mob target=r.mob(radius,m->m.getType()==type && a.distanceToSqr(m)<=radius*radius &&
                (m.getId()!=avoidTarget || a.tickCount>=avoidUntil));
        if(target==null)return false;
        if(w.combat.focusId==target.getId() && a.tickCount-w.combat.contact>100){
            avoidTarget=target.getId();avoidUntil=a.tickCount+200;
            w.combat.release();w.combat.focusId=-1;w.nav.reset();return false;
        }
        w.combat.fight(target);w.action="Hunting "+label;
        return true;
    }

    private boolean towardFortress(){
        int t=a.tickCount;
        if(t<fortressRetry || t-enterTime<15)return false;
        if(fortresses==null)fortresses=FortressRoute.forRunner(w);
        if(fortressGoal!=null && !a.level().getWorldBorder().isWithinBounds(fortressGoal))
            fortressGoal=approach=null;
        if(fortressGoal==null){
            fortressGoal=fortresses.locate(a.level(),a.blockPosition());
            if(fortressGoal==null){
                fortressRetry=t+60+Math.floorMod(a.getId(),40);
                return false;
            }
        }
        if(approach==null || t>=changeApproach || !a.level().getWorldBorder().isWithinBounds(approach)){
            approach=fortresses.waypoint(a,fortressGoal);
            changeApproach=t+40;
        }
        if(approach==null || approach.distSqr(a.blockPosition())<=12*12){
            // Survey the surrounding bridges instead of repeatedly returning
            // to an estimated column that may be inside a wall.
            fortressRetry=t+240;approach=null;
            return false;
        }
        w.action="Travelling to fortress";
        if(w.travel(approach,2.5,true))return true;
        fortressRetry=t+32;approach=null;w.nav.reset();
        return false;
    }

    private void nether() {
        // Craft first. Dozens of extra drops must not keep the whole team
        // in the fortress once the shared pack has enough for the return.
        if(craftEyes())return;
        int eyes=bag.count(Items.ENDER_EYE);
        if(eyes>=EYES) {
            r.mark(12,"Eyes of Ender");
            if(portal==null && a.level().isLoaded(netherHome)) {
                portal=nearby.seek(Find.PORTAL,40,22);
                if(nearby.done)nearby.clear();
            }
            if(portal!=null) enter(portal,false);
            else {w.action="Returning to the portal";w.travel(netherHome,1.5,true);}
            return;
        }
        int powder=bag.count(Items.BLAZE_POWDER)+eyes;
        int pearls=bag.count(Items.ENDER_PEARL)+eyes;
        if(w.collect(s->s.is(Items.ENDER_EYE) || pearls<EYES && s.is(Items.ENDER_PEARL) ||
                powder<EYES && (s.is(Items.BLAZE_ROD) || s.is(Items.BLAZE_POWDER)),12))return;
        if(powder>=EYES) {
            r.mark(11,"Blaze powder");
            if(pearls<EYES && hunt(EntityType.ENDERMAN,"Endermen",32))return;
            w.action="Looking for Endermen";w.explore();return;
        }
        // Nearby fights are real opportunities. A blaze across the valley
        // shouldn't prevent even the first survey of the fortress below us.
        if(hunt(EntityType.BLAZE,"blazes",7)){spawnerSince=a.tickCount;return;}
        if(pearls<EYES && hunt(EntityType.ENDERMAN,"Endermen",6))return;
        if(spawner!=null && (!a.level().isLoaded(spawner)||!a.level().getBlockState(spawner).is(Blocks.SPAWNER)))spawner=null;
        if(spawner==null && a.tickCount>=searchAt) {
            spawner=nearby.seek(Find.SPAWNER,58,34);
            if(spawner!=null)spawnerSince=a.tickCount;
            if(nearby.done) {nearby.clear();searchAt=a.tickCount+90;}
        }
        if(fort!=null && (!a.level().isLoaded(fort) || !Find.FORTRESS.check.test(a.level().getBlockState(fort))))fort=null;
        if(fort==null && a.tickCount>=scanAfter) {
            fort=farther.seek(Find.FORTRESS,70,44);
            if(farther.done) {farther.clear();scanAfter=a.tickCount+125;}
        }
        var here=a.blockPosition();
        if(spawner!=null && spawner.getY()<=here.getY()-3 && w.stairs.tick(w,spawner))return;
        if(fort!=null && fort.getY()<=here.getY()-3 && (spawner==null || spawner.distSqr(here)>144) &&
                w.stairs.tick(w,fort))return;
        if(spawner!=null) {
            if(a.tickCount-spawnerSince>1100){
                nearby.skip(spawner);spawner=null;searchAt=a.tickCount+330;
                w.action="Trying a different spawner";w.explore();return;
            }
            var hit=Terrain.ray(a,Vec3.atCenterOf(spawner));
            boolean blocked=hit.getType()==HitResult.Type.BLOCK && !spawner.equals(hit.getBlockPos());
            if(blocked && spawner.getY()>here.getY()-3 && w.stairs.tick(w,spawner))return;
            if(spawner.distSqr(a.blockPosition())>64 || blocked){
                w.action="Approaching blaze spawner";
                if(!w.travel(spawner,blocked?1.25:5,true)){nearby.skip(spawner);spawner=null;w.nav.reset();}
            } else {w.action="Waiting for blazes";Drive.look(a,Vec3.atCenterOf(spawner));}
            return;
        }
        if((fort==null || fort.getY()>=here.getY()-2) && hunt(EntityType.BLAZE,"blazes",24))return;
        if(pearls<EYES && fort==null && hunt(EntityType.ENDERMAN,"Endermen",16))return;
        if(fort==null && towardFortress())return;
        if(fort!=null)fortressRetry=a.tickCount+180;
        w.action="Searching for a fortress";
        if(fort==null || fort.distSqr(a.blockPosition())<20 || !w.travel(fort,2.4,true)) {fort=null;w.explore();}
    }

    private void stronghold() {
        ServerLevel world=a.level();
        if(destination!=null && world.isLoaded(destination) && !world.getBlockState(destination).is(Blocks.END_PORTAL))
            destination=null;
        if(destination==null && frame!=null && frame.distSqr(a.blockPosition())<100)
            destination=EndEntry.find(world,frame);
        if(destination!=null && world.isLoaded(destination) && world.getBlockState(destination).is(Blocks.END_PORTAL)) {
            enter(destination,true);return;
        }
        if(craftEyes())return;
        if(a.isOnPortalCooldown() && netherHome!=null && a.tickCount-enterTime<40) {w.explore();return;}
        if(r.prepareEndKit())return;
        if(frame!=null && world.isLoaded(frame) && world.getBlockState(frame).is(Blocks.END_PORTAL_FRAME)) {
            activate(frame);return;
        }
        if (a.tickCount>=searchAt && (route==null || route.atY(a.blockPosition().getY()).distSqr(a.blockPosition())<160*160)) {
            frame=nearby.seek(Find.END_FRAME,55,75);
            if(nearby.done) {nearby.clear();searchAt=a.tickCount+95;}
            if(frame!=null) {activate(frame);return;}
        }
        if(route==null && a.tickCount>=locateRetry && bag.count(Items.ENDER_EYE)>=12) {
            var search=bag.link==null?new StrongholdTravel.Search():bag.link.strongholds;
            route=search.locate(world,a.blockPosition(),()->{
                if(bag.count(Items.ENDER_EYE)>12)use(Items.ENDER_EYE,a.getEyePosition().add(0,5,2));
            });
            locateRetry=a.tickCount+1200;
        }
        if(route==null) {w.action="Searching for a stronghold";w.explore();return;}
        r.mark(14,"Stronghold route");
        w.action="Travelling to stronghold";
        int x=route.getX(),z=route.getZ();
        double dx=x-a.getX(),dz=z-a.getZ(),dist=Math.sqrt(dx*dx+dz*dz);
        if(dist>28)journey.tick(w,route);
        else w.travel(new BlockPos(x,Math.min(20,a.blockPosition().getY()),z),1.8,true);
    }

    private void activate(BlockPos f) {
        r.mark(15,"End portal room");
        ServerLevel world=a.level();
        w.action="Filling End portal";
        if(f.distSqr(a.blockPosition())>30) {w.travel(f,2,true);return;}
        BlockPos closest=null;
        for(BlockPos p:BlockPos.betweenClosed(f.offset(-4,0,-4),f.offset(4,0,4))) {
            var s=world.getBlockState(p);
            if(s.is(Blocks.END_PORTAL)) {destination=p.immutable();enter(destination,true);return;}
            if(!s.is(Blocks.END_PORTAL_FRAME) || s.getValue(EndPortalFrameBlock.HAS_EYE))continue;
            if(w.hands.tap(Items.ENDER_EYE,p)) {cool=a.tickCount+3;return;}
            if(closest==null || p.distSqr(a.blockPosition())<closest.distSqr(a.blockPosition()))closest=p.immutable();
        }
        if(closest!=null) {
            if(!bag.has(Items.ENDER_EYE)) {
                if(!w.collect(s->s.is(Items.ENDER_EYE)||s.is(Items.ENDER_PEARL),14) && !hunt(EntityType.ENDERMAN,"Endermen",32))
                    w.action="Waiting for another Eye of Ender";
            } else w.travel(closest,1.4,true);
        }
    }
}
