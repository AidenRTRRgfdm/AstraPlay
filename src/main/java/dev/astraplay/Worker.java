package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import static dev.astraplay.Survey.Find;

/** Resources and navigation shared by the survival phases. */
final class Worker {
    final ServerPlayer bot;
    final Bag bag;
    final Gear gear;
    final BoatTravel boat;
    final EndEntry endEntry=new EndEntry();
    final EndLanding endLanding=new EndLanding();
    final FortressDescent stairs=new FortressDescent();
    final NetherBridge bridge=new NetherBridge(this);
    final Recovery recovery;
    final Navigator nav;
    final Hands hands;
    final Combat combat;
    final Survey survey;
    String action="Looking around";
    private Find job;
    private BlockPos target,roam,step,previousCell,previousGoal;
    private int leftCellAt;
    private int started, nextSearch, roamStart, heading, expires, pillarUntil, lastTunnel;
    private int delay, attempts, lastCloser;
    private double closest;
    private final Breathing breathing;
    private final java.util.Map<Integer,Integer> skipped=new java.util.HashMap<>();
    private int pickupId=-1,pickupStart,pickupUntil,workTick;
    private int priorityId=-1,atDrop=-1;
    boolean collectingPriority(){return priorityId>=0 && collecting(priorityId);}
    boolean collecting(int id){
        return pickupId==id && bot.tickCount<pickupUntil && bot.isAlive() && !bot.isRemoved();
    }
    boolean busyAt(BlockPos p) {
        if(p.equals(hands.digging))return true;
        if(target==null || bot.tickCount-workTick>=10)return false;
        // A log column is one task. Chopping different heights on the same
        // tree sends two workers (and two pickup routes) to one square.
        return p.equals(target) || job==Find.LOG && p.getX()==target.getX() && p.getZ()==target.getZ()
                && Math.abs(p.getY()-target.getY())<=5 && bot.level().getBlockState(p).is(net.minecraft.tags.BlockTags.LOGS);
    }
    BlockPos miningObsidian(){return job==Find.OBSIDIAN && bot.tickCount-workTick<16?target:null;}
    void join(Crew team){survey.team=team;}
    private ServerLevel world;

    Worker(ServerPlayer b) {
        bot=b; breathing=new Breathing(this);bag=new Bag(b); gear=new Gear(this);recovery=new Recovery(this); nav=new Navigator(b); hands=new Hands(b,bag);
        combat=new Combat(b,bag,nav); combat.gear=gear;combat.hands=hands;combat.bridge=bridge; survey=new Survey(b);
        heading=Math.floorMod(b.getUUID().hashCode(),8);
        world=b.level();boat=new BoatTravel(this);
    }

    CompoundTag saveTask() {
        var d=new CompoundTag();
        int t=bot.tickCount;
        d.putString("Gear",gear.mode.name());d.putString("Stance",combat.stance.name());
        d.putInt("Mined",hands.mined);d.putInt("Hits",combat.hits);d.putInt("Swings",combat.swings);
        d.putString("Level",world.dimension().identifier().toString());
        d.putString("Action",action);d.putInt("Heading",heading);
        if(job!=null)d.putString("Job",job.name());
        TaskState.put(d,"Target",target);TaskState.put(d,"Roam",roam);
        d.putInt("Roaming",t-roamStart);d.putInt("Working",t-started);d.putInt("Idle",t-lastCloser);
        d.putInt("Attempts",attempts);d.putInt("LastWork",t-workTick);
        TaskState.deadline(d,"Search",t,nextSearch);TaskState.deadline(d,"Delay",t,delay);
        if(step!=null && t-lastTunnel<=2 && expires>t){
            TaskState.put(d,"Step",step);TaskState.deadline(d,"StepTime",t,expires);
        }
        return d;
    }

    void loadTask(CompoundTag d) {
        if(d.isEmpty())return;
        reset();
        int t=bot.tickCount;
        gear.mode=TaskState.choice(d,"Gear",Gear.Mode.class,gear.mode);
        combat.stance=TaskState.choice(d,"Stance",Combat.Stance.class,combat.stance);
        hands.mined=TaskState.number(d,"Mined",Integer.MAX_VALUE);
        combat.hits=TaskState.number(d,"Hits",Integer.MAX_VALUE);
        combat.swings=TaskState.number(d,"Swings",Integer.MAX_VALUE);
        if(!d.getStringOr("Level","").equals(world.dimension().identifier().toString()))return;
        String saved=d.getStringOr("Action","");
        if(!saved.isBlank() && saved.length()<=128)action=saved;
        heading=TaskState.number(d,"Heading",7);
        job=TaskState.choice(d,"Job",Find.class,null);
        if(job!=null)target=TaskState.target(d,"Target",bot,128,job.check);
        if(target!=null){
            closest=target.distSqr(bot.blockPosition());
            started=t-TaskState.number(d,"Working",4901);lastCloser=t-TaskState.number(d,"Idle",521);
            workTick=t-TaskState.number(d,"LastWork",16);attempts=TaskState.number(d,"Attempts",6);
        }
        roam=TaskState.pos(d,"Roam",bot,64);roamStart=t-TaskState.number(d,"Roaming",181);
        nextSearch=TaskState.until(d,"Search",t,42);delay=TaskState.until(d,"Delay",t,4);
        // Recheck the next tunnel cell through tunnel() and start any block break afresh.
        expires=TaskState.until(d,"StepTime",t,230);
        if(expires>t && (target!=null || !d.contains("Target"))){
            step=TaskState.pos(d,"Step",bot,2);lastTunnel=t;
        }
    }

    void reset() {
        hands.stop(); boat.stop(); bridge.clear(); endEntry.clear(); target=roam=step=null; job=null; delay=attempts=nextSearch=pillarUntil=0;
        survey.clear(); nav.reset(); world=bot.level();pickupUntil=0;previousCell=null;
    }

    void replan(boolean persistent){
        if(persistent && target!=null)survey.skip(target);
        int id=pickupId;
        reset();pickupId=-1;
        if(id>=0)skipped.put(id,bot.tickCount+(id==priorityId?24:240));
        heading=(heading+3)%8;
    }

    void begin() {
        if (bot.level()!=world) reset();
        Drive.idle(bot);
        hands.beforeTick();
        boat.beforeTick();
        bag.space.checkNearby();
        gear.tick();
    }

    // Clear a flooded dig on arrival so a surface route does not immediately
    // turn back toward the same underwater target. Keep job and expedition state.
    void landed() {
        if(target!=null && world.isLoaded(target) &&
                world.getFluidState(target.above()).is(net.minecraft.tags.FluidTags.WATER))abandon();
        step=roam=null;survey.clear();nav.reset();recovery.clear();
    }

    boolean swimToward(BlockPos goal) {
        return breathing.check(goal);
    }

    // In gravel or sand, clear the eye block before continuing down the route.
    // Only mining through normal survival actions is allowed here.
    boolean escapeHazard() {
        if(!bot.isInWall())return endLanding.tick(this) || swimToward(target!=null?target:roam);
        var eye=BlockPos.containing(bot.getEyePosition());
        for(var dir:java.util.List.of(Direction.UP,Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST)) {
            var p=dir==Direction.UP?eye:eye.relative(dir);
            var s=world.getBlockState(p);
            if(!s.isSuffocating(world,p) || !Hands.natural(s))continue;
            if(!p.equals(eye) && !new net.minecraft.world.phys.AABB(p).intersects(bot.getBoundingBox()))continue;
            if(bot.isUsingItem())bot.stopUsingItem();
            if(hands.mine(p)){action="Digging free";return true;}
        }
        return false;
    }

    private Predicate<ItemStack> dropFor(Find f) {
        return switch(f) {
            case LOG -> s->s.is(ItemTags.LOGS_THAT_BURN);
            case STONE -> s->s.is(ItemTags.STONE_TOOL_MATERIALS);
            case IRON -> s->OreSupply.iron(s)||s.is(Items.IRON_INGOT);
            case COAL -> s->s.is(ItemTags.COALS)||OreSupply.coalOre(s);
            case DIAMOND -> s->s.is(Items.DIAMOND)||OreSupply.diamondOre(s);
            case OBSIDIAN -> s->s.is(Items.OBSIDIAN);
            case HAY -> s->s.is(Items.HAY_BLOCK);
            case GRAVEL -> s->s.is(Items.FLINT) || s.is(Items.GRAVEL);
            default -> s->false;
        };
    }

    boolean canCollect(int id){return skipped.getOrDefault(id,0)<=bot.tickCount;}
    boolean collect(Predicate<ItemStack> filter, int range) {return collect(filter,range,false);}
    boolean collect(Predicate<ItemStack> filter, int range,boolean leftover) {
        if (pickupId>=0 && bot.tickCount-pickupStart>110) {
            skipped.put(pickupId,bot.tickCount+(priorityId==pickupId?24:440));pickupId=-1;nav.reset();
        }
        var drop=world.getEntitiesOfClass(ItemEntity.class,bot.getBoundingBox().inflate(range),
                e->e.isAlive() && !PackSpace.left(e) && filter.test(e.getItem()) && canCollect(e.getId())
                        && (!leftover || e.tickCount>=30 && Math.abs(e.getY()-bot.getY())<1.2 && bot.hasLineOfSight(e))
                        && (survey.team==null || survey.team.available(this,e.getId()))
                        && !e.isInLava() && e.getY()<bot.getY()+4.8 && e.getY()>bot.getY()-5.1)
                .stream().min(Comparator.comparingDouble(e->e.getId()==pickupId?-1.0:bot.distanceToSqr(e))).orElse(null);
        return collectTarget(drop);
    }

    boolean collectTarget(ItemEntity drop){
        if(drop==null || !drop.isAlive()) {pickupId=-1;return false;}
        boolean urgent=PackSpace.priority(drop.getItem()) && bot instanceof Avatar;
        if (pickupId!=drop.getId() || urgent && bot.tickCount>=pickupUntil) {
            pickupId=drop.getId();pickupStart=bot.tickCount;atDrop=-1;
            priorityId=urgent?pickupId:-1;
            skipped.entrySet().removeIf(e->e.getValue()<=bot.tickCount);
        } else if (bot.tickCount-pickupStart>95 || drop.hasPickUpDelay() && drop.tickCount<8 && bot.tickCount-pickupStart>20) {
            skipped.put(pickupId,bot.tickCount+(urgent?24:300));pickupId=-1;nav.reset();return false;
        }
        if(!urgent && !drop.hasPickUpDelay() && bot.distanceToSqr(drop)<5 && !bag.makeRoom(drop.getItem())){
            // Do not keep every teammate waiting at an uncollectible item.
            skipped.put(drop.getId(),bot.tickCount+60);pickupId=-1;
            action="Pack full • skipping "+drop.getItem().getItemName().getString();return false;
        }
        pickupUntil=bot.tickCount+10;
        if(survey.team!=null)survey.team.claim(this,pickupId);
        action="Picking up "+drop.getItem().getItemName().getString();
        if(urgent && bag.space.withinReach(drop)){
            if(drop.hasPickUpDelay())return true;
            if(bag.space.takePriority(drop)){
                pickupId=-1;nav.reset();return true;
            }
            // Allow the four-tick shared discard cooldown to expire. If
            // pickup is still blocked, release the claim to another runner.
            if(atDrop<0)atDrop=bot.tickCount;
            if(bot.tickCount-atDrop<10)return true;
            skipped.put(pickupId,bot.tickCount+24);pickupId=-1;nav.reset();
            action="Pickup blocked • "+drop.getItem().getItemName().getString();
            return false;
        }
        atDrop=-1;
        double dy=drop.getY()-bot.getY();
        Vec3 offset=drop.position().subtract(bot.position());
        if(offset.horizontalDistance()<0.95 && dy>=-0.28 && dy<1.3) {
            // Vanilla picks items up within reach. Do not flip yaw on each
            // side of a drop or walk off a ledge while waiting for it.
            if(offset.horizontalDistanceSqr()<.12 && dy<.8)return true;
            Drive.look(bot,drop.position());
            if(!drop.hasPickUpDelay())Drive.step(bot,offset,.45,dy>.8);
            return true;
        }
        if(dy< -1.3 && PackSpace.priority(drop.getItem()) && world.dimension()==net.minecraft.world.level.Level.NETHER) {
            if(stairs.tick(this,drop.blockPosition()))return true;
            // Do not revert to breaking the floor straight down for a rod.
            if(!bot.hasLineOfSight(drop))return false;
        }
        if((dy< -1.3 || dy>1.4) && bot.distanceTo(drop)<4.6) {
            var ray=Terrain.ray(bot,drop.position().add(0,0.1,0));
            if(ray.getType()==HitResult.Type.BLOCK && Hands.natural(world.getBlockState(ray.getBlockPos()))
                    && hands.mine(ray.getBlockPos())) return true;
        }
        if(dy>1.3 && bot.position().subtract(drop.position()).horizontalDistance()<1.6 && pillar())return true;
        if(!nav.go(drop.blockPosition(),0.18)) {
            skipped.put(drop.getId(),bot.tickCount+(urgent?24:240));pickupId=-1;nav.reset();return false;
        }
        return true;
    }

    void setCourse(int course) {
        if(course<0 || course>7) return;
        heading=course; roam=null;
    }

    private Vec3 exploreOrigin;
    private int lastExplore=-100,exploreProgress;
    void explore() {
        int now=bot.tickCount;
        if(!(bot instanceof Avatar) && bot.onGround() && !bot.isInWater()){
            // On foot, switch bearings after a second of pushing into the
            // same obstacle. Do not dig or hold the controls after handoff.
            if(now-lastExplore>10 || exploreOrigin==null || bot.position().subtract(exploreOrigin).horizontalDistanceSqr()>.49){
                exploreOrigin=bot.position();exploreProgress=now;
            } else if(now-exploreProgress>=20){
                heading=(heading+3)%8;roam=null;nav.reset();exploreProgress=now;
                action="Exploring • trying another direction";
            }
            lastExplore=now;
        }
        if(roam==null || now-roamStart>180 || roam.distSqr(bot.blockPosition())<5) {
            double angle=heading*Math.PI/4;
            BlockPos start=bot.blockPosition();
            roam=start.offset((int)Math.round(Math.sin(angle)*21),0,(int)Math.round(Math.cos(angle)*21));
            roamStart=now;
            for (int offset=0;offset<=8;offset++) {
                BlockPos p=roam.above(offset);
                if(Terrain.walkable(world,p)) {roam=p;break;}
                p=roam.below(offset);
                if(Terrain.walkable(world,p)) {roam=p;break;}
            }
        }
        if(boat.travel(roam))return;
        if(!nav.go(roam,1)) {heading=(heading+3)%8;roam=null;nav.reset();}
    }

    boolean travel(BlockPos goal, double reach, boolean mayDig) {
        if (goal==null) return false;
        if(boat.travel(goal))return true;
        if(mayDig && bridge.busy() && bridge.tryCross(goal))return true;
        if(mayDig && world.dimension()==net.minecraft.world.level.Level.NETHER && world.isLoaded(goal)) {
            var block=world.getBlockState(goal);
            if(block.is(Blocks.SPAWNER) || block.is(Blocks.NETHER_BRICK_FENCE) || block.is(Blocks.NETHER_BRICKS))
                return nav.approach(goal,Math.max(1.25,reach),Vec3.atCenterOf(goal),hands) || bridge.tryCross(goal);
        }
        if (bot.blockPosition().distSqr(goal)<reach*reach) return true;
        if (mayDig && step!=null && bot.tickCount-lastTunnel<=2) {
            if (tunnel(goal)) return true;
        }
        if (mayDig && (goal.getY() < bot.getY()-2.2 || bot.getY()<45 || goal.distSqr(bot.blockPosition())<170) && belowGround(goal)) {
            if(tunnel(goal))return true;
        }
        if (nav.go(goal,reach))return true;
        if(mayDig && (bridge.tryCross(goal) || tunnel(goal)))return true;
        return false;
    }

    private boolean belowGround(BlockPos target) {
        if (!world.isLoaded(target))return false;
        return !Terrain.open(world,target.above()) || target.getY()<bot.getY()-9;
    }

    boolean excavate(BlockPos goal) {return tunnel(goal);}

    private boolean tunnel(BlockPos goal) {
        BlockPos here=BlockPos.containing(bot.getX(),bot.getY()+0.1,bot.getZ());
        int now=bot.tickCount;
        if(bot.isInWater() && goal.getY()<=here.getY() && bot.getAirSupply()>175)Drive.jump(bot,false);
        BlockPos cut=hands.digging;
        if(cut!=null && step!=null && now-lastTunnel<=2 && now<=expires &&
                cut.getX()==step.getX() && cut.getZ()==step.getZ() &&
                cut.getY()>=step.getY() && cut.getY()<=step.getY()+2 &&
                Hands.natural(world.getBlockState(cut)) && hands.mine(cut)) {
            lastTunnel=now;return true;
        }
        if(!bot.onGround() && !bot.isInWater()){
            // Finish the step we just left the ledge for. Replanning in the
            // middle of a fall can steer us back up the same staircase.
            if(step!=null && now-lastTunnel<=2 && now<=expires && step.getY()<bot.getY() &&
                step.getY()>=bot.getY()-3.1 && Terrain.stand(world,step)) {
                var d=Vec3.atBottomCenterOf(step).subtract(bot.position());
                if(d.horizontalDistance()<1.75) {
                    lastTunnel=now;
                    if(d.horizontalDistance()>.22)Drive.steer(bot,d,.5,false,false);
                    return true;
                }
            }
            return false;
        }
        if(now-lastTunnel>3)step=previousCell=null;
        lastTunnel=now;
        // Do not reverse a ledge detour on the first tick across the block
        // boundary. Allow intentional backtracking once the goal changes.
        BlockPos avoid=now-leftCellAt<24 && previousCell!=null && !previousCell.equals(goal) &&
                previousGoal.distSqr(goal)<=4?previousCell:null;
        if(step!=null && (now>expires || step.equals(here) || Math.abs(step.getY()-here.getY())>2)) step=null;
        if (step==null) {
            double best=Double.POSITIVE_INFINITY;
            int dy=Integer.compare(goal.getY(),here.getY());
            for(Direction d:Direction.Plane.HORIZONTAL) {
                BlockPos to=here.relative(d).above(dy);
                if(!world.isLoaded(to))continue;
                if(dy<0 && Terrain.open(world,to) && Terrain.open(world,here.relative(d).above())) {
                    var land=Terrain.landing(world,here.relative(d),3);
                    if(land!=null && land.getY()<to.getY() && world.getFluidState(land).isEmpty())to=land;
                }
                if(to.equals(avoid) || !Terrain.floor(world,to.below()))continue;
                // Do not step from a dry mine shaft into the middle of a
                // flooded cave. Follow its bank until the stairs can resume.
                if(dy<0 && !bot.isInWater() && world.getFluidState(to.below()).is(net.minecraft.tags.FluidTags.WATER) &&
                    world.getFluidState(to.below(2)).is(net.minecraft.tags.FluidTags.WATER))continue;
                if(dy>0 && !Terrain.open(world,here.above(2)) && !Hands.natural(world.getBlockState(here.above(2))))continue;
                boolean ok=true;
                for(int y=0;y<2+Math.max(0,-dy);y++) {
                    BlockPos c=to.above(y);
                    if(!Terrain.open(world,c) && (!Hands.natural(world.getBlockState(c)) || hands.unsafe(c)))ok=false;
                }
                if(!ok)continue;
                double score=to.distSqr(goal);
                if(!world.getFluidState(to).isEmpty())score+=32;
                if(!world.getFluidState(to.above()).isEmpty())score+=42;
                if(score<best) {best=score;step=to;}
            }
            expires=now+230;
        }
        if((step==null || step.distSqr(goal)>=here.distSqr(goal)) && goal.getY()!=here.getY()) {
            // A cave or water pocket can interrupt the diagonal staircase. Move along
            // the ledge for one step, then resume digging after clearing the gap.
            double best=step==null?Double.MAX_VALUE:step.distSqr(goal);
            for(Direction d:Direction.Plane.HORIZONTAL) {
                BlockPos next=here.relative(d);
                if(next.equals(avoid) || !Terrain.floor(world,next.below()))continue;
                if((!Terrain.open(world,next) && (!Hands.natural(world.getBlockState(next)) || hands.unsafe(next))) ||
                   (!Terrain.open(world,next.above()) && (!Hands.natural(world.getBlockState(next.above())) || hands.unsafe(next.above()))))continue;
                double score=goal.distSqr(next);
                if(!world.getFluidState(next).isEmpty() || !world.getFluidState(next.below()).isEmpty())score+=120;
                if(score<best){best=score;step=next;}
            }
        }
        if(step==null)return false;
        int dy=step.getY()-here.getY();
        if(dy>0 && !Terrain.open(world,here.above(2)))return hands.mine(here.above(2));
        for(int y=1+Math.max(0,-dy);y>=0;y--) {
            BlockPos p=step.above(y);
            if(!Terrain.open(world,p)) {
                if(!Hands.natural(world.getBlockState(p))) {step=null;return false;}
                if(hands.mine(p))return true;
            }
        }
        if (Terrain.stand(world,step)) {
            Vec3 move=Vec3.atBottomCenterOf(step).subtract(bot.position());
            Drive.look(bot,Vec3.atCenterOf(step).add(0,0.7,0));
            previousCell=here;previousGoal=goal;leftCellAt=now;
            Drive.step(bot,move,Math.min(0.82,Math.max(0.21,move.horizontalDistance()*1.45)),dy>0);
            if(move.y< -0.28 && bot.isInWater()) Drive.submerge(bot);
            return true;
        }
        step=null;
        return false;
    }

    private void select(Find f) {
        if(job==f)return;
        job=f;target=null;started=bot.tickCount;nextSearch=attempts=delay=0;
        survey.clear();nav.reset();step=null;
    }
    private void lockTarget(BlockPos p) {
        target=p;started=lastCloser=bot.tickCount;closest=p.distSqr(bot.blockPosition());attempts=0;nav.reset();
    }
    // Use the miner's actual exclusions, reservations and search radius.
    // An exhausted deposit must release the runner to try a different pool.
    boolean mineObsidian() {
        select(Find.OBSIDIAN);
        if(target!=null && (!world.isLoaded(target) || !world.getBlockState(target).is(Blocks.OBSIDIAN))) {
            target=null;survey.clear();
        }
        if(target==null) {
            BlockPos p=survey.seek(Find.OBSIDIAN,48,48);
            if(!survey.done) {action="Searching for obsidian";return true;}
            if(p==null){survey.clear();return false;}
            lockTarget(p);
        }
        gather(Find.OBSIDIAN);return true;
    }
    void gather(Find f) {gather(f,false);}
    void gatherSupports() {gather(Find.STONE,true);}
    private void gather(Find f,boolean supports) {
        int now=bot.tickCount;
        workTick=now;
        select(f);
        if ((hands.digging==null || pickupId>=0) && collect(supports?
                s->NetherBridge.BLOCKS.contains(s.getItem()):dropFor(f),7))return;
        if (now<delay) {action="Gathering "+f.label;return;}
        if(target!=null && (!world.isLoaded(target)|| !f.check.test(world.getBlockState(target)))) {
            target=null;survey.clear();step=null;nextSearch=0;
        }
        if(target==null && f==Find.GRAVEL && bag.has(Items.GRAVEL)) {
            target=hands.station(Items.GRAVEL);
            action="Sifting gravel";
            if (target!=null) {started=lastCloser=now;closest=target.distSqr(bot.blockPosition());attempts=0;return;}
        }
        if(target==null && now>=nextSearch) {
            var placed=supports?null:OreSupply.placeForMining(this,f);
            if(placed!=null){lockTarget(placed);action="Re-mining "+f.label;return;}
            int radius=switch(f){case LOG,DIAMOND,OBSIDIAN->48;case STONE->10;default->32;};
            int height=switch(f){case STONE->12;case IRON->32;case DIAMOND->70;case OBSIDIAN->48;default->17;};
            target=survey.seek(f,radius,height);
            // A survey can span multiple ticks. Another worker may already
            // have taken its best candidate by the time this search finishes.
            if(target!=null && survey.team!=null && survey.team.taken(bot,target)){
                target=null;survey.clear();action="Finding another "+f.label+" source";return;
            }
            if(target!=null)lockTarget(target);
            else if(survey.done) {nextSearch=now+42;survey.clear();}
        }
        if(target==null) {
            action="Looking for "+f.label;
            if(f==Find.LOG && world.dimension()==net.minecraft.world.level.Level.OVERWORLD && bag.has(ItemTags.PICKAXES)
                    && !world.canSeeSky(bot.blockPosition().above()) &&
                    world.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    bot.blockPosition().getX(),bot.blockPosition().getZ())>bot.getY()+5) {
                var rise=Direction.from2DDataValue(heading&3);
                if(tunnel(bot.blockPosition().relative(rise,14).above(15))) {action="Climbing to find wood";return;}
            }
            if(f!=Find.DIAMOND || bot.getY()<=-42 || !tunnel(bot.blockPosition().offset(18,-25,0)))explore();
            return;
        }
        action="Getting "+f.label;
        double distance=target.distSqr(bot.blockPosition());
        if(distance<closest){closest=distance;lastCloser=now;}
        if (now-lastCloser>520 || now-started>4900 || attempts>5 || hands.unsafe(target)) {abandon();return;}
        if (hands.mine(target,f==Find.STONE && !supports)) {
            // The route timeout measures travel. An in-range slow break on
            // obsidian can last longer than the entire travel timeout.
            lastCloser=now;
            if (!f.check.test(world.getBlockState(target))) {
                delay=now+4;target=null;survey.clear();step=null;
            }
            return;
        }
        if (bot.position().distanceTo(Vec3.atCenterOf(target))<5.2) {
            var hit=Terrain.ray(bot,Vec3.atCenterOf(target));
            BlockPos obstruction=hit.getBlockPos();
            if(hit.getType()==HitResult.Type.BLOCK && !target.equals(obstruction)
                    && Hands.natural(world.getBlockState(obstruction)) && hands.mine(obstruction)) return;
            if (target.getY()>=bot.getY()+4.8) {
                if (pillar()) return;
                abandon();return;
            }
        }
        if(f==Find.LOG && target.getY()>bot.getY()+3.5 && !world.canSeeSky(bot.blockPosition().above()) &&
              bag.has(ItemTags.PICKAXES) && tunnel(target)){action="Climbing to wood";return;}
        if(!travel(target,1.45,true)) {abandon();return;}
        if(target.distSqr(bot.blockPosition())<=2.2 && now%8==0) attempts++;
    }

    private void abandon() {
        if(target!=null)survey.skip(target);
        target=step=null;hands.stop();nav.reset();nextSearch=0;attempts=0;pillarUntil=0;
    }

    boolean pillar() {
        var block=NetherBridge.material(bag);
        if (block==null) return false;
        BlockPos feet=bot.blockPosition();
        if(!Terrain.open(world,feet.above(2)))return false;
        if(bot.onGround()) {
            Vec3 center=Vec3.atBottomCenterOf(feet).subtract(bot.position());
            if(center.horizontalDistance()>0.22) {Drive.steer(bot,center,0.4,false,false);return true;}
            pillarUntil=bot.tickCount+10;Drive.jump(bot,true);return true;
        }
        if(bot.tickCount<=pillarUntil) {
            if(bot.getY()-Math.floor(bot.getY())<0.35 && bot.getDeltaMovement().y<0.22 && Terrain.open(world,feet.below()))
                hands.place(block,feet.below());
            return true;
        }
        return false;
    }
}
