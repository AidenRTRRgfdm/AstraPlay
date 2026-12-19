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
 * not stacks. Only a successful block placement advances the plan. */
final class BuildProject {
    BlockPos origin,center;
    final Blueprint plan;
    private final ServerLevel world;
    private final int radius;
    // One bit per requested block. Only the current level needs world positions,
    // indexed by 8 × 8 tiles so a helper can search nearby work first.
    private final BitSet missing=new BitSet();
    private final Map<BlockPos,Integer> todo=new LinkedHashMap<>();
    private final Map<Integer,Set<BlockPos>> tiles=new LinkedHashMap<>();
    private int cursor;
    private boolean ready,finished;
    private SiteSearch search;
    private final Map<BlockPos,Job> claims=new HashMap<>();
    private final Map<UUID,Job> people=new LinkedHashMap<>();
    private final String title;
    private int clock,lastChange,checkAt;
    private int layer,placed;
    private String failure="";
    private static final class Job {
        BlockPos target,stand,avoid;
        int expires,again,count,tries;
        boolean gathering,creative;
        Vec3 position;
        String action;
    }
    private BuildProject(ServerLevel world,Blueprint plan,BlockPos origin){
        this.world=world;this.plan=plan;this.origin=origin;
        center=origin.offset(plan.width/2,0,plan.depth/2);
        radius=Math.max(plan.width,plan.depth)/2+1;
        String lower=plan.kind.name().toLowerCase(Locale.ROOT);
        title=Character.toUpperCase(lower.charAt(0))+lower.substring(1);
    }

    // Large plots may need several ticks to check. Share the search among the
    // whole crew, skip overlapping checks and never load a remote chunk.
    private static final class SiteSearch {
        final List<BlockPos> candidates=new ArrayList<>();
        final Set<BlockPos> clear=new HashSet<>();
        int index,column;
        SiteSearch(BlockPos here,Blueprint plan){
            for(int extra:new int[]{0,5,10})for(int dy:new int[]{0,-1,1,-2,2})
                for(int side:new int[]{0,-5,5})for(int dir=0;dir<4;dir++){
                    int x=dir==0 || dir==2?side-plan.width/2:dir==1?3+extra:-2-extra-plan.width;
                    int z=dir==1 || dir==3?side-plan.depth/2:dir==0?3+extra:-2-extra-plan.depth;
                    candidates.add(here.offset(x,dy,z));
                }
        }
        boolean check(BuildProject project){
            var world=project.world;
            var plan=project.plan;
            int depth=plan.depth+2,headroom=Math.max(6,plan.height+1),budget=8192;
            while(index<candidates.size()){
                var start=candidates.get(index);
                if(world.isInWorldBounds(start.above(headroom-1)) && world.isInWorldBounds(start.below())){
                    while(column<(plan.width+2)*depth){
                        if(budget<=0)return true;
                        var p=start.offset(column/depth-1,0,column%depth-1);
                        budget--;
                        if(!world.isLoaded(p) || !world.getWorldBorder().isWithinBounds(p))break;
                        if(!clear.contains(p)){
                            budget-=headroom;
                            if(!clearColumn(world,p,headroom))break;
                            clear.add(p);
                        }
                        column++;
                    }
                    if(column==(plan.width+2)*depth){
                        project.origin=start;
                        project.center=start.offset(plan.width/2,0,plan.depth/2);
                        project.layer=start.getY();
                        project.search=null;
                        return true;
                    }
                }
                column=0;index++;
            }
            return false;
        }
        private static boolean clearColumn(ServerLevel world,BlockPos p,int headroom){
            var base=world.getBlockState(p.below());
            if(!base.isCollisionShapeFullBlock(world,p.below()) || base.hasBlockEntity() || Terrain.danger(base))return false;
            for(int y=0;y<headroom;y++){
                var state=world.getBlockState(p.above(y));
                if(!state.isAir() && !state.is(Blocks.SHORT_GRASS) && !state.is(Blocks.FERN))return false;
            }
            return true;
        }
    }
    static BuildProject find(Session s,Blueprint plan) {
        var bot=s.a;
        var anchor=s.owner.level()==bot.level() && bot.distanceToSqr(s.owner)<32*32?s.owner:bot;
        var project=new BuildProject(bot.level(),plan,anchor.blockPosition());
        project.search=new SiteSearch(project.origin,plan);
        return project.search.check(project)?project:null;
    }
    int builders(){return (int)people.values().stream().filter(j->j.count>0).count();}
    String label(){return title+" • "+placed+"/"+plan.blocks.size()+" blocks • "+builders()+" builders";}
    String debug(){
        return label()+" y="+(layer-origin.getY())+" left="+todo.keySet().stream().limit(5).map(p->p.subtract(origin)).toList()+" jobs="+people.values().stream()
            .limit(8).map(j->j.position+" target="+j.target+" stand="+j.stand+" "+j.action).toList();
    }
    boolean done(){return finished;}
    String status(){return search!=null?"Checking ground for "+title:label()+" • "+center.toShortString();}
    boolean sameWorld(Worker w){return w.bot.level()==world;}
    private static boolean solid(ServerLevel world,BlockPos p) {
        return world.getBlockState(p).isCollisionShapeFullBlock(world,p);
    }

    private static final int TILE_STRIDE=(Blueprint.MAX_SIDE+7)/8;
    private int tile(BlockPos p){
        return (p.getX()-origin.getX())/8+TILE_STRIDE*((p.getZ()-origin.getZ())/8);
    }
    private void add(BlockPos p,int index){
        todo.put(p,index);
        tiles.computeIfAbsent(tile(p),key->new LinkedHashSet<>()).add(p);
    }
    private void remove(BlockPos p){
        int index=todo.remove(p);
        missing.clear(index);
        int key=tile(p);
        var region=tiles.get(key);
        region.remove(p);
        if(region.isEmpty())tiles.remove(key);
        var owner=claims.get(p);
        if(owner!=null)release(owner);
        placed++;
    }
    private void selectLayer(int first){
        claims.clear();todo.clear();tiles.clear();
        layer=origin.getY()+plan.blocks.get(first).getY();
        for(int i=first;i>=0;i=missing.nextSetBit(i+1)){
            var p=origin.offset(plan.blocks.get(i));
            if(p.getY()!=layer)break;
            add(p,i);
        }
    }

    // Rebuild progress from the world after a reload. Check a bounded slice
    // during later work too, then verify the entire result before finishing.
    private void audit(){
        int end=Math.min(cursor+2048,plan.blocks.size());
        for(;cursor<end;cursor++){
            var pos=origin.offset(plan.blocks.get(cursor));
            boolean absent=!world.isLoaded(pos);
            if(!absent){
                var state=world.getBlockState(pos);
                absent=state.isAir() || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN);
                if(!absent && !BuildSupply.suitable(state.getBlock().asItem(),plan.material)){
                    failure="Build blocked at "+pos.toShortString()+" • nothing was removed";
                    return;
                }
            }
            if(missing.get(cursor)==absent)continue;
            if(ready && pos.getY()==layer){
                if(absent)add(pos,cursor);
                else {remove(pos);continue;}
            }
            missing.set(cursor,absent);
            if(ready)placed+=absent?-1:1;
        }
        if(cursor==plan.blocks.size()){
            cursor=0;checkAt=clock+50;
            placed=plan.blocks.size()-missing.cardinality();
            if(!ready && missing.isEmpty())finished=true;
            ready=true;
        }
    }
    CompoundTag save() {
        var d=new CompoundTag();
        d.putString("kind",plan.kind.name());d.putString("material",plan.material.name());
        d.putString("world",world.dimension().identifier().toString());
        TaskState.put(d,"origin",origin);
        if(search!=null)d.putBoolean("survey",true);
        // Every column is supported from the ground. One byte per column
        // preserves the entire blueprint even when it has many storeys.
        d.putInt("width",plan.width);
        d.putByteArray("heights",plan.columns());
        return d;
    }
    static BuildProject load(Session s,CompoundTag d) {
        if(s.team==null || !s.a.level().dimension().identifier().toString().equals(d.getStringOr("world","")))return null;
        BlockPos p=TaskState.pos(d,"origin",s.a,192);
        if(p==null)return null;
        var kind=Blueprint.Kind.valueOf(d.getStringOr("kind",""));
        var material=Blueprint.Material.valueOf(d.getStringOr("material",""));
        Blueprint b;
        if(d.contains("heights")){
            var packed=d.getByteArray("heights").orElseThrow();
            int width=d.getIntOr("width",0);
            if(width<1 || width>Blueprint.MAX_SIDE || packed.length==0 ||
                    packed.length%width!=0 || packed.length/width>Blueprint.MAX_SIDE)return null;
            int[][] heights=new int[width][packed.length/width];
            for(int i=0;i<packed.length;i++)heights[i%width][i/width]=Byte.toUnsignedInt(packed[i]);
            b=Blueprint.restore(kind,material,heights);
        } else {
            // v1.6.0 used an explicit list of relative block coordinates.
            var blocks=d.getLongArray("blocks").orElseThrow();
            if(blocks.length>Blueprint.MAX_BLOCKS)return null;
            b=Blueprint.restore(kind,material,Arrays.stream(blocks).mapToObj(BlockPos::of).toList());
        }
        var project=new BuildProject(s.a.level(),b,p);
        if(d.getBooleanOr("survey",false))project.search=new SiteSearch(p,b);
        return project;
    }
    String tick(Session s) {
        if(!sameWorld(s.first))return "Build stopped • dimension changed";
        if(search!=null){
            if(!search.check(this))return "No clear plot • leave "+(plan.width+2)+" × "+(plan.depth+2)+
                    " flat blocks with "+Math.max(6,plan.height+1)+" blocks of headroom";
            if(search!=null){s.first.begin();s.first.action=status();return null;}
            s.message("Team build • "+status());
        }
        clock++;
        if(ready && missing.isEmpty()){ready=false;cursor=0;checkAt=clock;}
        if(clock>=checkAt){
            audit();
            if(!failure.isEmpty())return failure;
            if(finished)return "Finished "+status();
        }
        if(!ready || missing.isEmpty()){s.first.begin();s.first.action="Checking build progress";return null;}
        int first=missing.nextSetBit(0);
        if(todo.isEmpty() || origin.getY()+plan.blocks.get(first).getY()!=layer)selectLayer(first);
        if(clock-lastChange>2400)return "Build paused too long • check materials and access at "+center.toShortString();
        if(clock-lastChange==300 || clock-lastChange==1200){
            if(s.actors().stream().anyMatch(bot->bot.isCreative() && bot.level()==world))
                s.message(status()+" • check the path and leave space above the build");
            else s.message(status()+" • check the path and supply "+switch(plan.material){
                case WOOD -> "logs or planks";case STONE -> "stone or cobblestone";default -> "planks or stone";
            }+" in J → Inventory");
        }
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
        if(j.creative && Terrain.open(world,target.above()) && Terrain.open(world,target.above(2)))
            return target.above();
        BlockPos best=null;
        double score=Double.MAX_VALUE;
        int y=target.getY()-origin.getY();
        for(int dx=-3;dx<=3;dx++)for(int dz=-3;dz<=3;dz++){
            int distance=dx*dx+dz*dz;
            if(distance==0 || distance>12)continue;
            var floor=target.offset(dx,-y,dz);
            if(!world.isLoaded(floor))continue;
            // A builder can work from a lower step or the previous level
            // of a tall build. Start near the target, never scan the tower.
            int h=j.creative?y:Math.max(0,y-2);
            int max=j.creative || plan.height>5?y+1:Math.min(2,y+1);
            while(h<=max && solid(world,floor.above(h)))h++;
            if(h>max)continue;
            var at=floor.above(h);
            if(j.creative?(!Terrain.open(world,at) || !Terrain.open(world,at.above())):!Terrain.stand(world,at))continue;
            if(!world.getFluidState(at).isEmpty() || !free(at,j))continue;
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
        var bot=w.bot;
        boolean creative=BuildSupply.creative(w);
        if(!creative && w.hands.place(item,p))return true;
        if(!world.isLoaded(p) || !bot.isWithinBlockInteractionRange(p,0)
                || bot.getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p)))return false;
        var state=world.getBlockState(p);
        if(!state.isAir() && !(creative && (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN))))return false;
        var hit=aim(w,p,bot.getEyePosition());
        if(hit==null)return false;
        if(creative)return BuildSupply.useCreative(w,item,hit);
        if(!w.bag.equip(item))return false;
        Drive.sneak(bot,true);
        try{return w.hands.use(hit) && world.getBlockState(p).getBlock().asItem()==item;}
        finally{Drive.sneak(bot,false);}
    }

    // Rise clear of the current row even when all the remaining jobs are
    // claimed. Normal player collision still applies throughout the flight.
    private void fly(Worker w,BlockPos station){
        var bot=w.bot;
        if(!bot.getAbilities().flying){
            bot.getAbilities().flying=true;
            bot.onUpdateAbilities();
        }
        Vec3 goal=station==null?new Vec3(bot.getX(),layer+1.16,bot.getZ()):
                Vec3.atBottomCenterOf(station).add(0,.16,0);
        Vec3 d=goal.subtract(bot.position());
        if(station!=null)Drive.look(bot,goal);
        double scale=.34/Math.max(.34,d.horizontalDistance());
        bot.setDeltaMovement(d.x*scale,Math.clamp(d.y,-.3,.3),d.z*scale);
    }
    void land(Session s){
        for(var bot:s.actors())if(bot instanceof Avatar && bot.isCreative() && bot.getAbilities().flying){
            bot.setDeltaMovement(Vec3.ZERO);
            bot.getAbilities().flying=false;
            bot.onUpdateAbilities();
        }
    }
    private double distanceToTile(int key,Vec3 at){
        double x=at.x-origin.getX()-(key%TILE_STRIDE)*8-4;
        double z=at.z-origin.getZ()-(key/TILE_STRIDE)*8-4;
        double dx=Math.max(0,Math.abs(x)-3.5),dz=Math.max(0,Math.abs(z)-3.5);
        return dx*dx+dz*dz;
    }
    private boolean assign(Worker w,Job job){
        var bot=w.bot;
        BlockPos best=null;
        double score=Double.MAX_VALUE;
        for(var region:tiles.entrySet()) {
            if(distanceToTile(region.getKey(),bot.position())>score)continue;
            for(var p:region.getValue()) {
                if(claims.containsKey(p))continue;
                double cost=bot.distanceToSqr(Vec3.atCenterOf(p))+(job.tries>0 && job.tries%3==1?Math.floorMod(p.hashCode()+clock/10,80):0);
                if(cost<score && world.isLoaded(p)){best=p;score=cost;}
            }
        }
        if(best==null)return false;
        var stand=station(w,job,best);
        if(stand==null) {
            // Another worker may be occupying the only stair for this tile.
            // Put it at the back of this row so the next search can move on.
            var region=tiles.get(tile(best));
            region.remove(best);region.add(best);
            job.tries++;
            job.again=clock+6;
            return false;
        }
        job.target=best;job.stand=stand;
        // On large sites a trip across the courtyard can outlast the normal
        // reservation. Include travel time, while retaining a timeout for stalls.
        int travel=(int)Math.sqrt(bot.distanceToSqr(Vec3.atBottomCenterOf(stand)));
        job.expires=clock+90+Math.max(0,travel-10)*5;
        claims.put(best,job);
        w.nav.reset();return true;
    }
    void work(Worker w,Runner skills){
        var bot=w.bot;
        boolean creative=BuildSupply.creative(w);
        if(creative)Drive.idle(bot);else w.begin();
        if(!sameWorld(w))return;
        var job=people.computeIfAbsent(bot.getUUID(),unused->new Job());
        if(creative!=job.creative){
            release(job);w.reset();
            job.creative=creative;job.gathering=false;job.again=0;
            bot.stopUsingItem();
        }
        job.position=bot.position();job.action=w.action;
        if(bot instanceof Avatar avatar)avatar.crossing();
        if(!creative && (w.escapeHazard() || skills.trip.escapeLava() || skills.defend(7) || w.bag.eat()))return;
        if(!ready || todo.isEmpty()){w.action=search==null?"Checking build progress":status();return;}
        if(creative)fly(w,null);
        if(job.target!=null && (claims.get(job.target)!=job || !todo.containsKey(job.target)
                || job.target.getY()!=layer || job.expires<=clock))retry(w,job);
        if(clock<job.again)return;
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
            BlockPos nearby=null;
            int attempts=0;
            scan:for(var region:tiles.entrySet()){
                if(distanceToTile(region.getKey(),bot.position())>19)continue;
                for(var pos:region.getValue()){
                    if(pos.equals(job.target) || bot.distanceToSqr(Vec3.atCenterOf(pos))>19)continue;
                    if(++attempts>6)break scan;
                    if(place(w,item,pos)){nearby=pos;break scan;}
                }
            }
            if(nearby!=null){placed(w,job,nearby);return;}
        }
        if(job.target==null && !assign(w,job)){
            w.action="Waiting for a free section";
            if(creative)return;
            // Stay near the inside of the walls. A worker below a pending
            // battlement can help on the jump even if a teammate is en route.
            if(layer>=origin.getY()+2 && bot.getY()>=layer-2 && tiles.entrySet().stream().anyMatch(r->
                    distanceToTile(r.getKey(),bot.position())<=16 && r.getValue().stream().anyMatch(p->
                    bot.distanceToSqr(Vec3.atCenterOf(p))<=16))){
                if(bot.onGround())Drive.jump(bot,true);
                return;
            }
            var point=plan.kind==Blueprint.Kind.CASTLE || plan.kind==Blueprint.Kind.TOWER || plan.kind==Blueprint.Kind.HOUSE?
                center:origin.offset(Math.floorMod(bot.getId(),plan.width),0,-2);
            if(plan.kind==Blueprint.Kind.CASTLE && plan.width>15 && layer>=origin.getY()+3){
                // Spare workers can assist from the nearest unfinished tower.
                // Returning to the central aisle after a retry wastes the trip.
                var corner=todo.keySet().stream().min(Comparator.comparingDouble(p->
                        bot.distanceToSqr(Vec3.atCenterOf(p)))).orElseThrow().subtract(origin);
                point=origin.offset(corner.getX()<plan.width/2?3:plan.width-4,0,
                        corner.getZ()<plan.depth/2?3:plan.depth-4);
            }
            if(!w.nav.go(entrance(w,point),1.1))w.nav.reset();
            return;
        }
        var target=job.target;
        w.action="Building "+title+" • row "+(layer-origin.getY()+1);
        var stand=job.stand;
        if(creative){fly(w,stand);return;}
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
        remove(target);lastChange=clock;job.count++;job.tries=0;
        release(job);job.again=clock+4;job.avoid=null;
        if(!job.creative && w.bag.link!=null)w.bag.link.dirty();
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
