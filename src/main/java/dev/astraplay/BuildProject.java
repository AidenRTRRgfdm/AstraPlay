package dev.astraplay;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** One shared building site per group. Jobs reserve actual block positions,
 * not stacks. Only a successful block placement advances the plan. */
final class BuildProject {
    BlockPos origin,center;
    final Blueprint plan;
    // An ongoing Survival job may already contain real resources. Apply trim
    // to the remaining Creative placements without moving or replacing them.
    private Blueprint accents;
    boolean started(){return placed>0 || !people.isEmpty();}
    void colorRemaining(){
        var colors=CreativePalette.decorate(plan,null);
        if(colors!=plan)accents=colors;
    }
    private final ServerLevel world;
    private final int radius;
    // One bit per requested block. Only the current level needs world positions,
    // indexed by 8 × 8 tiles so a helper can search nearby work first.
    private final BitSet missing=new BitSet(),rising=new BitSet();
    private final Map<BlockPos,Integer> todo=new LinkedHashMap<>();
    private final Map<Integer,Set<BlockPos>> tiles=new LinkedHashMap<>();
    private int cursor;
    private boolean ready,finished;
    private SiteSearch search;
    private final Map<BlockPos,Job> claims=new HashMap<>();
    private final Map<UUID,Job> people=new LinkedHashMap<>();
    private final String title;
    private int clock,lastChange,checkAt,clearUntil;
    private final List<BlockPos> posts=new ArrayList<>();
    private int nextPost;
    private int layer,placed;
    private String failure="";
    private static final class Job {
        BlockPos target,stand,avoid,post;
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

    // A flyer working above the top row needs two open blocks for its body.
    private int headroom(){return Math.max(6,plan.height+(plan.painted()?2:1));}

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
            int depth=plan.depth+2,headroom=project.headroom(),budget=8192;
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
                if(!absent && (plan.painted()?
                        state.getBlock().asItem()!=BuildSupply.paint(plan.paint(plan.blocks.get(cursor))):
                        !BuildSupply.suitable(state.getBlock().asItem(),plan.material) &&
                        (accents==null || state.getBlock().asItem()!=BuildSupply.paint(accents.paint(plan.blocks.get(cursor)))))){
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
            if(!ready && missing.isEmpty())clearUntil=clock+60+3*Math.max(plan.width,plan.depth);
            ready=true;
        }
    }
    CompoundTag save() {
        var d=new CompoundTag();
        if(accents!=null)d.putBoolean("creativeTrim",true);
        saveDesign(d,plan);
        d.putString("world",world.dimension().identifier().toString());
        TaskState.put(d,"origin",origin);
        if(search!=null)d.putBoolean("survey",true);
        return d;
    }
    static void saveDesign(CompoundTag d,Blueprint plan){
        d.putString("kind",plan.kind.name());d.putString("material",plan.material.name());
        d.putInt("width",plan.width);
        if(plan.painted()){
            d.putInt("depth",plan.depth);
            d.putByteArray("voxels",plan.voxels());
        } else d.putByteArray("heights",plan.columns());
    }
    static BuildProject load(Session s,CompoundTag d) {
        if(s.team==null || !s.a.level().dimension().identifier().toString().equals(d.getStringOr("world","")))return null;
        BlockPos p=TaskState.pos(d,"origin",s.a,192);
        if(p==null)return null;
        var b=loadDesign(d);
        if(b==null)return null;
        var project=new BuildProject(s.a.level(),b,p);
        if(d.getBooleanOr("survey",false))project.search=new SiteSearch(p,b);
        if(d.getBooleanOr("creativeTrim",false))project.colorRemaining();
        return project;
    }
    static Blueprint loadDesign(CompoundTag d){
        var kind=Blueprint.Kind.valueOf(d.getStringOr("kind",""));
        var material=Blueprint.Material.valueOf(d.getStringOr("material",""));
        Blueprint b;
        if(d.contains("voxels")){
            b=Blueprint.restoreVoxels(kind,material,d.getIntOr("width",0),d.getIntOr("depth",0),
                    d.getByteArray("voxels").orElseThrow());
        } else if(d.contains("heights")){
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
        return b;
    }
    String tick(Session s) {
        if(!sameWorld(s.first))return "Build stopped • dimension changed";
        if(search!=null){
            if(!search.check(this))return "No clear plot • leave "+(plan.width+2)+" × "+(plan.depth+2)+
                    " flat blocks with "+headroom()+" blocks of headroom";
            if(search!=null){s.first.begin();s.first.action=status();return null;}
            s.message("Team build • "+status());
        }
        clock++;
        if(clearUntil==0){
            if(ready && missing.isEmpty()){ready=false;cursor=0;checkAt=clock;}
            if(clock>=checkAt){
                audit();
                if(!failure.isEmpty())return failure;
            }
        }
        if(clearUntil>0){
            // Give flyers time to leave before switching off flight. Landing
            // in an enclosed room or on a roof can strand the entire crew.
            if(clock<clearUntil && s.actors().stream().anyMatch(bot->
                    bot.isCreative() && bot.level()==world && abovePlot(bot))){
                work(s.first,leadSkills(s.first));
                return null;
            }
            finished=true;
            return "Finished "+status();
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
        if(plan.painted())markExits(s);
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
        if(plan.painted() && rising.get((p.getZ()-origin.getZ())*plan.width+p.getX()-origin.getX()))return false;
        if(!creative && w.hands.place(item,p))return true;
        if(!world.isLoaded(p) || !bot.isWithinBlockInteractionRange(p,0)
                || bot.getBoundingBox().intersects(new AABB(p)))return false;
        var state=world.getBlockState(p);
        if(!state.isAir() && !(creative && (state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN))))return false;
        var hit=aim(w,p,bot.getEyePosition());
        if(creative){
            if(plan.painted())item=BuildSupply.paint(plan.paint(p.subtract(origin)));
            else if(accents!=null)item=BuildSupply.paint(accents.paint(p.subtract(origin)));
            else if(hit==null)return false;
            return BuildSupply.useCreative(w,item,p,hit);
        }
        if(hit==null)return false;
        if(!w.bag.equip(item))return false;
        Drive.sneak(bot,true);
        try{return w.hands.use(hit) && world.getBlockState(p).getBlock().asItem()==item;}
        finally{Drive.sneak(bot,false);}
    }

    // A roof can close over a helper before its turn in a large crew.
    // Keep a vertical exit open until that helper rises past this row.
    private void markExits(Session s){
        rising.clear();
        for(var bot:s.actors()){
            if(!bot.isCreative() || bot.level()!=world || bot.getY()>=layer+1 || !abovePlot(bot))continue;
            var box=bot.getBoundingBox();
            int x0=Math.max(0,(int)Math.floor(box.minX)-origin.getX());
            int x1=Math.min(plan.width,(int)Math.ceil(box.maxX)-origin.getX());
            int z0=Math.max(0,(int)Math.floor(box.minZ)-origin.getZ());
            int z1=Math.min(plan.depth,(int)Math.ceil(box.maxZ)-origin.getZ());
            for(int z=z0;z<z1;z++)rising.set(z*plan.width+x0,z*plan.width+x1);
        }
    }
    private boolean abovePlot(ServerPlayer bot){
        var box=bot.getBoundingBox();
        return box.maxX>origin.getX() && box.minX<origin.getX()+plan.width &&
                box.maxZ>origin.getZ() && box.minZ<origin.getZ()+plan.depth;
    }
    private boolean blocking(ServerPlayer bot){
        var box=bot.getBoundingBox();
        if(box.minY>=layer+1 || box.maxY<=layer || !abovePlot(bot))return false;
        for(int x=(int)Math.floor(box.minX);x<=box.maxX;x++)
            for(int z=(int)Math.floor(box.minZ);z<=box.maxZ;z++)
                if(todo.containsKey(new BlockPos(x,layer,z)))return true;
        return false;
    }

    // Spread idle helpers around a few rings. Prefer the sides and back so
    // the entrance stays open. The one-block survey border is the fallback.
    private void post(int x,int z){
        var p=origin.offset(x,0,z);
        if(Terrain.stand(world,p) && world.getFluidState(p).isEmpty() &&
                world.getFluidState(p.below()).isEmpty())posts.add(p);
    }
    private BlockPos postFor(Job job){
        if(job.post!=null && Terrain.stand(world,job.post))return job.post;
        if(posts.isEmpty()){
            for(int d:new int[]{3,4,5,6,7,8,2,1}){
                int xEnd=plan.width-1+d,zEnd=plan.depth-1+d;
                for(int i=-d;i<=Math.max(xEnd,zEnd);i++){
                    if(i<=xEnd)post(i,zEnd);
                    if(i>-d && i<zEnd){post(-d,i);post(xEnd,i);}
                    if(i<=xEnd && (d==1 || i<0 || i>=plan.width))post(i,-d);
                }
                if(posts.size()>AstraPlay.BOT_LIMIT)break;
            }
        }
        for(int i=0;i<posts.size();i++){
            var p=posts.get(nextPost++%posts.size());
            if(Terrain.stand(world,p))return job.post=p;
        }
        return null;
    }
    private void makeRoom(Worker w,Job job){
        var bot=w.bot;
        w.action="Clearing the build site";
        if(!(bot instanceof Avatar))return;
        var post=postFor(job);
        if(post==null){if(job.creative)fly(w,null);return;}
        if(job.creative){
            // Cross above the row first. Descend only after reaching the far
            // side to avoid parking inside walls or blocking the next layer.
            double dx=post.getX()+.5-bot.getX(),dz=post.getZ()+.5-bot.getZ();
            int row=clearUntil==0?layer:origin.getY()+plan.height-1;
            // A new assignment can come on the very next tick. Stay level
            // with the work until the final sweep so we never dive under a roof.
            boolean near=(clearUntil>0 || !plan.painted()) && dx*dx+dz*dz<1 && !abovePlot(bot);
            fly(w,near?post:post.atY(row+1));
        } else if(!w.nav.go(post,.55)){
            job.post=null;
            w.nav.reset();
        }
    }

    // The one-block border was surveyed all the way up. A helper spawning
    // under a tree outside the site can approach that border below the canopy.
    // A helper already under an eave can back out along the same route.
    private BlockPos liftPoint(ServerPlayer bot){
        int x=bot.getBlockX()-origin.getX(),z=bot.getBlockZ()-origin.getZ();
        int edgeX=x<plan.width/2?-1:plan.width;
        int edgeZ=z<plan.depth/2?-1:plan.depth;
        if(x>=0 && x<plan.width && z>=0 && z<plan.depth){
            if(Math.abs(x-edgeX)<Math.abs(z-edgeZ))x=edgeX;
            else z=edgeZ;
        }
        return origin.offset(Math.clamp(x,-1,plan.width),0,Math.clamp(z,-1,plan.depth)).atY(layer+1);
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
        if(clearUntil>0){
            if(creative)makeRoom(w,job);
            return;
        }
        if(!creative && (w.escapeHazard() || skills.trip.escapeLava() || skills.defend(7) || w.bag.eat()))return;
        if(!ready || todo.isEmpty()){w.action=search==null?"Checking build progress":status();return;}
        if(!creative && plan.painted()){
            makeRoom(w,job);
            return;
        }
        if(creative){
            // Climb before crossing the plot boundary. A diagonal approach
            // from a low post can wedge a builder under a completed overhang
            // and leave the cells marked by markExits unavailable forever.
            if(plan.painted() && bot.getY()<layer+1){
                release(job);
                // Large teams skip alternate turns. Test the next movement
                // directly because a collision flag can clear between turns.
                boolean blocked=!world.noBlockCollision(bot,bot.getBoundingBox().move(0,.3,0));
                fly(w,blocked?liftPoint(bot):null);
                w.action=blocked?"Moving clear of the ceiling":"Rising above the next row";
                return;
            }
            fly(w,null);
        }
        if(job.target!=null && (claims.get(job.target)!=job || !todo.containsKey(job.target)
                || job.target.getY()!=layer || job.expires<=clock))retry(w,job);
        if(!creative && blocking(bot)){
            release(job);
            makeRoom(w,job);
            return;
        }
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
            if(creative || people.size()>12){
                makeRoom(w,job);
                return;
            }
            w.action="Looking for a reachable section";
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
