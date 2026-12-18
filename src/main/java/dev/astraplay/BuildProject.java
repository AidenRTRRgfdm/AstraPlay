package dev.astraplay;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One shared building site per group. Jobs reserve actual block positions,
 * not stacks. Only a successful Survival placement advances the plan. */
final class BuildProject {
    final BlockPos origin,center;
    final Blueprint plan;
    private final ServerLevel world;
    private final int radius;
    private final Set<BlockPos> todo=new LinkedHashSet<>();
    private final Map<BlockPos,Job> claims=new HashMap<>();
    private final Map<UUID,Job> people=new LinkedHashMap<>();
    private final String title;
    private int clock,lastChange,checkAt;
    private int layer,placed;
    private String failure="";
    private static final class Job {
        BlockPos target,stand,avoid;
        int expires,again,count,tries;
        boolean gathering;
        Vec3 position;
        String action;
    }
    private BuildProject(ServerLevel world,Blueprint plan,BlockPos origin){
        this.world=world;this.plan=plan;this.origin=origin;
        center=origin.offset(plan.width/2,0,plan.depth/2);
        radius=Math.max(plan.width,plan.depth)/2+1;
        String lower=plan.kind.name().toLowerCase(Locale.ROOT);
        title=Character.toUpperCase(lower.charAt(0))+lower.substring(1);
        for(var q:plan.blocks)todo.add(origin.offset(q));
        layer=origin.getY();
    }

    static BuildProject find(Session s,Blueprint plan) {
        var bot=s.a;
        var anchor=s.owner.level()==bot.level() && bot.distanceToSqr(s.owner)<32*32?s.owner:bot;
        var here=anchor.blockPosition();
        var world=bot.level();
        // Search close to the host first. Never flatten a plot or load remote terrain.
        for(int extra:new int[]{0,5,10})for(int dy:new int[]{0,-1,1,-2,2})
            for(int side:new int[]{0,-5,5})for(int dir=0;dir<4;dir++){
                int x=dir==0 || dir==2?side-plan.width/2:dir==1?3+extra:-2-extra-plan.width;
                int z=dir==1 || dir==3?side-plan.depth/2:dir==0?3+extra:-2-extra-plan.depth;
                var origin=here.offset(x,dy,z);
                if(clear(world,origin,plan))return new BuildProject(world,plan,origin);
            }
        return null;
    }
    private static boolean clear(ServerLevel world,BlockPos origin,Blueprint plan){
        if(!world.isInWorldBounds(origin.above(6)) || !world.isInWorldBounds(origin.below()))return false;
        for(int x=-1;x<=plan.width;x++)for(int z=-1;z<=plan.depth;z++) {
            var p=origin.offset(x,0,z);
            if(!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p))return false;
            var base=world.getBlockState(p.below());
            if(!base.isCollisionShapeFullBlock(world,p.below()) || base.hasBlockEntity() || Terrain.danger(base))return false;
            for(int y=0;y<6;y++){
                var state=world.getBlockState(p.above(y));
                if(!state.isAir() && !state.is(Blocks.SHORT_GRASS) && !state.is(Blocks.FERN))return false;
            }
        }
        return true;
    }
    int builders(){return (int)people.values().stream().filter(j->j.count>0).count();}
    String label(){return title+" • "+placed+"/"+plan.blocks.size()+" blocks • "+builders()+" builders";}
    String debug(){
        return label()+" y="+(layer-origin.getY())+" left="+todo.stream().filter(p->p.getY()==layer).limit(5).map(p->p.subtract(origin)).toList()+" jobs="+people.values().stream()
            .limit(8).map(j->j.position+" target="+j.target+" stand="+j.stand+" "+j.action).toList();
    }
    boolean done(){return todo.isEmpty() && failure.isEmpty();}
    String status(){return label()+" • "+center.toShortString();}
    boolean sameWorld(Worker w){return w.bot.level()==world;}
    private static boolean solid(ServerLevel world,BlockPos p) {
        return world.getBlockState(p).isCollisionShapeFullBlock(world,p);
    }

    // On reload or after a block changes, re-check what is actually there.
    // A foreign block is never broken to make room.
    private void audit() {
        for(var local:plan.blocks) {
            var pos=origin.offset(local);
            if(!world.isLoaded(pos))continue;
            var state=world.getBlockState(pos);
            if(state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)){
                todo.add(pos);
            } else if(BuildSupply.suitable(state.getBlock().asItem(),plan.material)){
                todo.remove(pos);
            } else {
                failure="Build blocked at "+pos.toShortString()+" • nothing was removed";
                return;
            }
        }
        placed=plan.blocks.size()-todo.size();
        layer=todo.stream().mapToInt(BlockPos::getY).min().orElse(origin.getY());
    }
    CompoundTag save() {
        var d=new CompoundTag();
        d.putString("kind",plan.kind.name());d.putString("material",plan.material.name());
        d.putString("world",world.dimension().identifier().toString());
        TaskState.put(d,"origin",origin);
        d.putLongArray("blocks",plan.blocks.stream().mapToLong(BlockPos::asLong).toArray());
        return d;
    }
    static BuildProject load(Session s,CompoundTag d) {
        if(s.team==null || !s.a.level().dimension().identifier().toString().equals(d.getStringOr("world","")))return null;
        BlockPos p=TaskState.pos(d,"origin",s.a,128);
        if(p==null)return null;
        var blocks=d.getLongArray("blocks").orElseThrow();
        if(blocks.length>420)return null;
        Blueprint b=Blueprint.restore(Blueprint.Kind.valueOf(d.getStringOr("kind","")),
            Blueprint.Material.valueOf(d.getStringOr("material","")),Arrays.stream(blocks).mapToObj(BlockPos::of).toList());
        return new BuildProject(s.a.level(),b,p);
    }
    String tick(Session s) {
        if(!sameWorld(s.first))return "Build stopped • dimension changed";
        clock++;
        if(clock>=checkAt || todo.isEmpty()){
            checkAt=clock+50;audit();
            if(!failure.isEmpty())return failure;
            if(done())return "Finished "+status();
        }
        if(clock-lastChange>2400)return "Build paused too long • check materials and access at "+center.toShortString();
        if(clock-lastChange==300 || clock-lastChange==1200)
            s.message(status()+" • check the path and supply "+switch(plan.material){
                case WOOD -> "logs or planks";case STONE -> "stone or cobblestone";default -> "planks or stone";
            }+" in J → Inventory");
        if(clock%20==0)claims.entrySet().removeIf(e->e.getValue().expires<clock);
        work(s.first,s.runner!=null?s.runner:leadSkills(s.first));
        return null;
    }
    private Runner support;
    private Runner leadSkills(Worker w){
        if(support==null || support.w!=w)support=new Runner(w);
        return support;
    }
    private void release(Job job){
        if(job.target!=null)claims.remove(job.target,job);
        job.target=job.stand=null;
    }
    private void retry(Worker w,Job j) {
        j.avoid=j.stand;j.tries++;j.again=clock+3;
        release(j);w.nav.reset();
    }
    private boolean free(BlockPos p,Job job){
        for(var other:claims.values())if(other!=job && p.equals(other.stand))return false;
        return true;
    }
    // Pick a reachable viewing position. The top of a row must actually be
    // visible from there, either on foot or at the top of a normal jump.
    private BlockPos station(Worker w,Job j,BlockPos target){
        var bot=w.bot;
        BlockPos best=null;
        double score=Double.MAX_VALUE;
        int y=target.getY()-origin.getY();
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
            int distance=dx*dx+dz*dz;
            if(distance==0 || distance>12)continue;
            var floor=target.offset(dx,-y,dz);
            if(!world.isLoaded(floor))continue;
            int h=0;
            while(h<=2 && solid(world,floor.above(h)))h++;
            if(h>2 || h<y-2 || h>y+1)continue;
            var at=floor.above(h);
            if(!Terrain.stand(world,at) || !world.getFluidState(at).isEmpty() || !free(at,j))continue;
            boolean jump=h+1<y;
            if(jump && !Terrain.open(world,at.above(2)))continue;
            double cost=bot.distanceToSqr(Vec3.atBottomCenterOf(at))+.3*distance+(jump?1:0)+
                (at.equals(j.avoid)?2000:0)+(h>0 && y<2?2:0);
            if(cost>=score)continue;
            var eye=Vec3.atBottomCenterOf(at).add(0,bot.getEyeHeight(),0);
            if(aim(w,target,eye)==null && (!Terrain.open(world,at.above(2)) ||
                    aim(w,target,eye.add(0,1.15,0))==null))continue;
            score=cost;best=at;
        }
        return best;
    }
    // A parapet can hide the center of the supporting face from below.
    // Try its exposed corners as well, always using the actual ray hit.
    private net.minecraft.world.phys.BlockHitResult aim(Worker w,BlockPos target,Vec3 eye) {
        var bot=w.bot;
        if(eye.y<=target.getY())return null;
        var center=Vec3.atBottomCenterOf(target).add(0,-.001,0);
        for(int i=0;i<5;i++){
            var point=i==0?center:center.add(i<=2?.42:-.42,0,(i&1)==0?.42:-.42);
            if(eye.distanceToSqr(point)>bot.blockInteractionRange()*bot.blockInteractionRange())continue;
            var hit=world.clip(new ClipContext(eye,point,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,bot));
            if(hit.getType()==HitResult.Type.BLOCK && hit.getBlockPos().equals(target.below()) &&
                    hit.getDirection()==net.minecraft.core.Direction.UP)return hit;
        }
        return null;
    }
    private boolean place(Worker w,net.minecraft.world.item.Item item,BlockPos p) {
        if(w.hands.place(item,p))return true;
        var bot=w.bot;
        if(!world.isLoaded(p) || !world.getBlockState(p).isAir() || !bot.isWithinBlockInteractionRange(p,0)
                || bot.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p)))return false;
        var hit=aim(w,p,bot.getEyePosition());
        if(hit==null || !w.bag.equip(item))return false;
        Drive.sneak(bot,true);
        try{return w.hands.use(hit) && world.getBlockState(p).getBlock().asItem()==item;}
        finally{Drive.sneak(bot,false);}
    }
    private boolean assign(Worker w,Job job){
        var bot=w.bot;
        BlockPos best=null;
        double score=Double.MAX_VALUE;
        for(var p:todo) {
            if(p.getY()!=layer || claims.containsKey(p))continue;
            double cost=bot.distanceToSqr(Vec3.atCenterOf(p))+(job.tries>0 && job.tries%3==1?Math.floorMod(p.hashCode()+clock/10,80):0);
            if(cost<score){best=p;score=cost;}
        }
        if(best==null)return false;
        var stand=station(w,job,best);
        if(stand==null) {
            // Another worker may be occupying the only stair for this tile.
            // Put it at the back of this row so the next search can move on.
            todo.remove(best);todo.add(best);
            job.again=clock+6;
            return false;
        }
        job.target=best;job.stand=stand;job.expires=clock+90;
        claims.put(best,job);
        w.nav.reset();return true;
    }
    void work(Worker w,Runner skills){
        var bot=w.bot;
        w.begin();
        if(!sameWorld(w))return;
        var job=people.computeIfAbsent(bot.getUUID(),unused->new Job());
        job.position=bot.position();job.action=w.action;
        if(bot instanceof Avatar avatar)avatar.crossing();
        if(w.escapeHazard() || skills.trip.escapeLava() || skills.defend(7) || w.bag.eat())return;
        if(job.target!=null && (claims.get(job.target)!=job || !todo.contains(job.target)
                || job.target.getY()!=layer || job.expires<=clock))retry(w,job);
        if(clock<job.again || todo.isEmpty())return;
        var item=BuildSupply.available(w,plan.material);
        if(item==null){
            release(job);
            if(!job.gathering){job.gathering=true;w.reset();}
            BuildSupply.gather(w,skills,plan.material,center,radius);
            return;
        }
        if(job.gathering){w.reset();job.gathering=false;}
        // A builder already on the correct stair may finish an outstanding
        // placement immediately. The server serializes the inventory change
        // and releases the other reservation before the next worker runs.
        if(job.target!=null && place(w,item,job.target)) {
            placed(w,job,job.target);return;
        }
        if(clock%3==0 || job.target==null){
            BlockPos ready=null;
            int attempts=0;
            for(var pos:todo) {
                if(pos.getY()!=layer || pos.equals(job.target) || bot.distanceToSqr(Vec3.atCenterOf(pos))>19)continue;
                if(++attempts>6)break;
                if(place(w,item,pos)){ready=pos;break;}
            }
            if(ready!=null){placed(w,job,ready);return;}
        }
        if(job.target==null && !assign(w,job)){
            w.action="Waiting for a free section";
            // Stay near the inside of the walls. A worker below a pending
            // battlement can help on the jump even if a teammate is en route.
            if(layer>=origin.getY()+2 && bot.getY()>=layer-2 && todo.stream().anyMatch(p->
                    p.getY()==layer && bot.distanceToSqr(Vec3.atCenterOf(p))<=16)){
                if(bot.onGround())Drive.jump(bot,true);
                return;
            }
            var point=plan.kind==Blueprint.Kind.CASTLE || plan.kind==Blueprint.Kind.TOWER || plan.kind==Blueprint.Kind.HOUSE?
                center:origin.offset(Math.floorMod(bot.getId(),plan.width),0,-2);
            if(!w.nav.go(entrance(w,point),1.1))w.nav.reset();
            return;
        }
        var target=job.target;
        w.action="Building "+title+" • row "+(layer-origin.getY()+1);
        var stand=job.stand;
        var delta=Vec3.atBottomCenterOf(stand).subtract(bot.position());
        if(delta.horizontalDistance()<.33 && Math.abs(delta.y)<1.4) {
            Drive.look(bot,Vec3.atBottomCenterOf(target));
            if(bot.onGround())Drive.jump(bot,true);
            if(bot.onGround() && clock+52<job.expires)retry(w,job);
            return;
        }
        if(!Terrain.stand(world,stand) || !w.nav.go(entrance(w,stand),.24))retry(w,job);
    }

    private void placed(Worker w,Job job,BlockPos target) {
        var previous=claims.get(target);
        if(previous!=null)release(previous);
        todo.remove(target);placed++;lastChange=clock;job.count++;job.tries=0;
        release(job);job.again=clock+4;job.avoid=null;
        if(w.bag.link!=null)w.bag.link.dirty();
        if(todo.stream().noneMatch(p->p.getY()==layer))layer++;
    }
    private BlockPos entrance(Worker w,BlockPos stand){
        if(layer<origin.getY()+2 || plan.kind==Blueprint.Kind.WALL || plan.kind==Blueprint.Kind.CUSTOM)return stand;
        var p=w.bot.blockPosition().subtract(origin);
        var goal=stand.subtract(origin);
        if(goal.getX()<=0 || goal.getX()>=plan.width-1 || goal.getZ()<=0 || goal.getZ()>=plan.depth-1)return stand;
        if(w.bot.getY()>origin.getY()+.5)return stand;
        int x=p.getX(),z=p.getZ(),mid=plan.width/2;
        if(x<0 || x>=plan.width){
            if(z>=0)return origin.offset(x<0?-1:plan.width,0,-1);
        } else if(z>=plan.depth)return origin.offset(x<mid?-1:plan.width,0,plan.depth);
        else if(z>=0 && (plan.kind!=Blueprint.Kind.CASTLE || (x>0 && x<plan.width-1 && z>0 && z<plan.depth-1) ||
                Math.abs(x-mid)<=1))return stand;
        if(z>=0 && (x<=0 || x>=plan.width-1))return origin.offset(x<=0?-1:plan.width,0,-1);
        if(z<1 && Math.abs(x-mid)>1)return origin.offset(mid,0,-1);
        return origin.offset(mid,0,2);
    }
}
