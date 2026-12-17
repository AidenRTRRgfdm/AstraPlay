package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** End tactics use actual bow charge, ammunition, collision and attack cooldowns. */
final class DragonBattle {
    private final Worker w;
    private final ServerPlayer bot;
    private final Bag bag;
    private int nextShot;
    private boolean seen,crystalsLeft;
    private BlockPos bridge;
    DragonBattle(Runner r) {w=r.w;bot=w.bot;bag=r.bag;}

    private BlockPos escape,patrol;
    private int escapeUntil,chooseAt,patrolAt,scanCrystalsAt,crystalShots,missedCrystal=-1,ignoreUntil;
    private EndCrystal focusedCrystal;
    private Vec3 crystalAim;
    private Vec3 aimFrom;
    private int shotWait,scanOffset;

    // Dragon breath bypasses most armor. Check it before drawing, eating or
    // standing still for a shot. Plan several blocks of clear movement at a time.
    boolean evade() {
        int now=bot.tickCount;
        var level=bot.level();
        if(escape!=null && now<escapeUntil && now<chooseAt && escape.distSqr(bot.blockPosition())>2) {
            w.action="Dodging dragon breath";w.nav.go(escape,.7);return true;
        }
        var danger=level.getEntitiesOfClass(net.minecraft.world.entity.AreaEffectCloud.class,
            bot.getBoundingBox().inflate(10,4,10),e->e.isAlive() && (e.getOwner()==null || e.getOwner() instanceof EnderDragon) &&
            Math.abs(e.getY()-bot.getY())<3.1 && bot.position().subtract(e.position()).horizontalDistance()<e.getRadius()+2.35);
        double dx=0,dz=0;
        String action="Dodging dragon breath";
        for(var cloud:danger){
            var away=bot.position().subtract(cloud.position()).multiply(1,0,1);
            double force=Math.max(.15,cloud.getRadius()+2.35-away.horizontalDistance());
            var weighted=away.normalize().scale(force);
            dx+=weighted.x;dz+=weighted.z;
        }
        boolean nearby=!danger.isEmpty();
        if(!nearby) {
            for(var missile:level.getEntitiesOfClass(net.minecraft.world.entity.projectile.hurtingprojectile.DragonFireball.class,bot.getBoundingBox().inflate(16))) {
                Vec3 to=bot.getEyePosition().subtract(missile.position());
                Vec3 speed=missile.getDeltaMovement();
                double ticks=to.dot(speed)/Math.max(.0001,speed.lengthSqr());
                if(ticks<0 || ticks>18 || to.subtract(speed.scale(ticks)).lengthSqr()>24)continue;
                double sign=(speed.x*to.z-speed.z*to.x>=0?1:-1);
                dx=-speed.z*sign;dz=speed.x*sign;
                nearby=true;action="Dodging dragon fire";break;
            }
        }
        if(!nearby) {
            if(escape!=null && now<escapeUntil && escape.distSqr(bot.blockPosition())>2) {
                w.action="Moving clear";w.nav.go(escape,.55);return true;
            }
            escape=null;return false;
        }
        if(bot.isUsingItem())bot.stopUsingItem();
        w.hands.stop();w.recovery.clear();
        double heading=dx*dx+dz*dz>.0001?Math.atan2(dz,dx):Math.atan2(-bot.getZ(),-bot.getX())+1;
        double best=-Double.MAX_VALUE;
        BlockPos pick=null;
        var from=bot.blockPosition();
        for(int i=0;i<16;i++) {
            double angle=heading+(i%2==0?1:-1)*((i+1)/2)*Math.PI/8;
            double x=Math.cos(angle),z=Math.sin(angle);
            BlockPos spot=from;
            for(int dist=1;dist<=9;dist++) {
                var next=Terrain.landing(level,new BlockPos(from.getX()+(int)Math.round(x*dist),spot.getY(),from.getZ()+(int)Math.round(z*dist)),2);
                if(next==null || !level.getFluidState(next).isEmpty())break;
                spot=next;
                if(dist<2)continue;
                double score=dist*1.3+Math.cos(angle-heading)*5;
                for(var cloud:danger)score-=Math.max(0,cloud.getRadius()+3-cloud.position().subtract(Vec3.atCenterOf(spot)).horizontalDistance())*6;
                if(score>best){pick=spot;best=score;}
            }
        }
        if(pick==null)return false;
        escape=pick;chooseAt=now+9;escapeUntil=now+30;
        w.action=action;w.nav.go(escape,.5);
        return true;
    }

    private void patrol(Vec3 origin) {
        int t=bot.tickCount;
        // Walk around the island until there is a clear angle on the remaining
        // crystals. Short arcs keep the route on solid ground.
        if(patrol==null || t>=patrolAt || patrol.distSqr(bot.blockPosition())<5) {
            Vec3 offset=bot.position().subtract(origin);
            double angle=Math.atan2(offset.z,offset.x)+.54;
            patrol=null;patrolAt=t+85;
            for(int step=0;step<7 && patrol==null;step++) {
                double r=27.+(step%3)*4;
                double theta=angle+step*.155;
                var x=BlockPos.containing(origin.x+Math.cos(theta)*r,bot.getY(),origin.z+Math.sin(theta)*r);
                if(!bot.level().isLoaded(x))continue;
                int h=bot.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x.getX(),x.getZ());
                var p=new BlockPos(x.getX(),h,x.getZ());
                if(h>48 && h<77 && Terrain.stand(bot.level(),p))patrol=p;
            }
        }
        if(patrol!=null && !w.nav.go(patrol,1.3)) {patrol=null;w.nav.reset();}
    }

    private BlockPos edge;
    private int edgeAt;
    private Vec3 lastHead;
    private void approachPerch(EnderDragon dragon,Vec3 center) {
        var head=dragon.head.getBoundingBox().getCenter();
        var pos=bot.position();
        Vec3 outward=head.subtract(center).multiply(1,0,1).normalize();
        Vec3 around=pos.subtract(center).multiply(1,0,1);
        double angle=Math.atan2(around.z,around.x);
        double diff=Math.atan2(outward.z,outward.x)-angle;
        diff=Math.atan2(Math.sin(diff),Math.cos(diff));
        // Passing through the wings can send the runner far off the island.
        // Circle around the outside, then stop near the edge of attack range.
        if(edge==null || bot.tickCount>=edgeAt || head.distanceToSqr(lastHead)>4) {
            edgeAt=bot.tickCount+7;lastHead=head;edge=null;
            double best=Double.POSITIVE_INFINITY;
            if(Math.abs(diff)>1.20 && around.horizontalDistance()<21) {
                double turn=angle+Math.copySign(.85,diff);
                edge=ground(center.add(10*Math.cos(turn),0,10*Math.sin(turn)));
            }
            if(edge==null) {
                for(int i=0;i<16;i++) {
                    double turn=i*Math.PI/8;
                    Vec3 offset=new Vec3(Math.cos(turn),0,Math.sin(turn));
                    if(offset.dot(outward)<-.32)continue;
                    var point=ground(head.add(offset.scale(3.15)));
                    if(point==null)continue;
                    var eye=Vec3.atBottomCenterOf(point).add(0,bot.getEyeHeight(),0);
                    if(eye.distanceToSqr(head)>16 || eye.subtract(head).horizontalDistance()<2.55)continue;
                    double cost=eye.distanceTo(bot.getEyePosition())+Math.abs(offset.dot(outward))*1.8;
                    if(cost<best){best=cost;edge=point;}
                }
            }
        }
        BlockPos aim=edge==null?BlockPos.containing(head.x,bot.getY(),head.z):edge;
        if(!w.nav.go(aim,.42)){edge=null;w.nav.reset();}
        if(bot.distanceTo(dragon.head)<4.5 && bot.onGround() && head.y-bot.getEyeY()>1.05)Drive.jump(bot,true);
    }
    private BlockPos ground(Vec3 point) {
        var p=BlockPos.containing(point);
        var level=bot.level();
        if(!level.isLoaded(p))return null;
        int y=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ());
        var feet=new BlockPos(p.getX(),y,p.getZ());
        return y>=48 && y<78 && Terrain.stand(level,feet)?feet:null;
    }
    private int fetchAt,fetchUntil;
    private net.minecraft.world.entity.projectile.arrow.AbstractArrow recover;
    private boolean fetchArrow(){
        if(!bag.has(Items.BOW) || bag.count(Items.ARROW)>=6)return false;
        int tick=bot.tickCount;
        if(recover!=null && (!recover.isAlive() || recover.isRemoved() || tick>=fetchUntil ||
                recover.level()!=bot.level() || recover.distanceToSqr(bot)>15*15)){
            recover=null;fetchAt=tick+35;return false;
        }
        if(recover==null && tick>=fetchAt) {
            fetchAt=tick+24;
            recover=bot.level().getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class,
                bot.getBoundingBox().inflate(13,2,13),q->q.isAlive() && q.shakeTime<=0 && q.getOwner()==bot &&
                q.pickup==net.minecraft.world.entity.projectile.arrow.AbstractArrow.Pickup.ALLOWED &&
                q.getDeltaMovement().lengthSqr()<.0001 && bot.hasLineOfSight(q))
                .stream().min(Comparator.comparingDouble(e->bot.distanceToSqr(e))).orElse(null);
            fetchUntil=tick+58;
        }
        if(recover==null)return false;
        w.action="Recovering arrows";
        if(!w.nav.go(recover.blockPosition(),.42)){recover=null;fetchAt=tick+60;w.nav.reset();}
        return true;
    }

    boolean tick() {
        var level=bot.level();
        var fight=level.getDragonFight();
        var dragons=level.getDragons();
        if(!dragons.isEmpty())seen=true;
        if(seen && fight!=null && fight.saveData().dragonKilled())return true;
        Vec3 origin=Vec3.atBottomCenterOf(dragons.isEmpty()?BlockPos.ZERO:dragons.getFirst().getFightOrigin());
        Vec3 delta=origin.subtract(bot.position());
        BlockPos feet=bot.blockPosition();
        if(bridge!=null && (feet.distSqr(bridge.above())>3 || feet.getY()!=bridge.getY()+1 && bot.onGround()))bridge=null;
        // A ceiling can begin before the island floor. Finish the pending
        // bridge tile before choosing a staircase under the overhang.
        if(delta.horizontalDistance()>54 && (bridge!=null || bot.onGround() && needsBridge(delta))) {
            w.action="Bridging to the island";
            if(bridge(delta))return false;
        }
        if(delta.horizontalDistance()>4 && bot.onGround() && !level.canSeeSky(feet.above()) &&
                (bot.getY()<66 || level.getBlockState(feet.above(2)).is(Blocks.END_STONE))) {
            var d=direction(delta);
            int h=level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,feet.getX(),feet.getZ());
            var rise=feet.relative(d,14).above(Math.min(15,Math.max(4,h-feet.getY())));
            w.action="Digging up to the island";
            if(w.excavate(rise))return false;
        }
        if(delta.horizontalDistance()>54) {
            w.action="Crossing to the island";
            BlockPos p=BlockPos.containing(origin.x,Math.max(65,bot.getY()),origin.z);
            w.travel(p,1.1,true);
            return false;
        }
        if(focusedCrystal!=null && !focusedCrystal.isAlive()) {
            focusedCrystal=null;scanCrystalsAt=0;crystalShots=0;
        }
        if(crystalShots>=3 && focusedCrystal!=null) {
            missedCrystal=focusedCrystal.getId();ignoreUntil=bot.tickCount+170;
            focusedCrystal=null;crystalShots=0;scanCrystalsAt=0;
        }
        if(focusedCrystal!=null && aimFrom!=null && bot.position().distanceToSqr(aimFrom)>.8) {
            focusedCrystal=null;scanCrystalsAt=0;
        }
        if(bot.tickCount>=scanCrystalsAt) {
            scanCrystalsAt=bot.tickCount+13;
            var crystals=level.getEntitiesOfClass(EndCrystal.class,bot.getBoundingBox().inflate(120),
                e->e.isAlive() && bot.distanceTo(e)>11);
            crystalsLeft=!crystals.isEmpty();
            if(focusedCrystal==null || !crystals.contains(focusedCrystal)) {
                focusedCrystal=null;
                crystals.sort(Comparator.comparingDouble(e->bot.distanceToSqr(e)));
                if(bag.has(Items.BOW) && bag.has(Items.ARROW)) {
                    for(int i=0;i<Math.min(crystals.size(),3);i++){
                        var candidate=crystals.get(Math.floorMod(scanOffset+i,crystals.size()));
                        if(candidate.getId()==missedCrystal && bot.tickCount<ignoreUntil)continue;
                        Vec3 aim=window(candidate);
                        if(aim==null)continue;
                        focusedCrystal=candidate;crystalAim=aim;aimFrom=bot.position();crystalShots=0;break;
                    }
                    scanOffset=focusedCrystal==null?scanOffset+3:0;
                }
            }
        }
        EndCrystal crystal=focusedCrystal;
        if(crystal!=null && shoot(crystal)) {w.action="Targeting a crystal";return false;}
        EnderDragon dragon=dragons.isEmpty()?null:dragons.getFirst();
        if(dragon!=null && dragon.isAlive()) {
            if(bot.isWithinEntityInteractionRange(dragon.head,0) && Terrain.clear(bot,dragon.head.getBoundingBox().getCenter())) {
                if(bot.isUsingItem())bot.stopUsingItem();
                bag.combatItem(false);Drive.look(bot,dragon.head.getBoundingBox().getCenter());
                if(bot.getAttackStrengthScale(0.5f)>0.96) {
                    bot.attack(dragon.head);bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));bot.resetAttackStrengthTicker();
                }
                Vec3 away=bot.position().subtract(dragon.head.position()).multiply(1,0,1);
                if(away.lengthSqr()<6.4 && away.lengthSqr()>.001 &&
                    Terrain.landing(level,BlockPos.containing(bot.position().add(away.normalize())),1)!=null)
                    Drive.steer(bot,away,.58,false,false);
                w.action="Attacking dragon";return false;
            }
            boolean perched=dragon.getPhaseManager().getCurrentPhase().isSitting();
            if(perched || dragon.head.getY()<bot.getY()+4 && bot.distanceTo(dragon.head)<15) {
                if(bot.isUsingItem())bot.stopUsingItem();
                w.action="Approaching dragon";
                approachPerch(dragon,origin);
                return false;
            }
            if(crystalsLeft && bag.has(Items.BOW) && bag.has(Items.ARROW)){
                w.action="Changing angle on crystals";
                if(bot.isUsingItem())bot.stopUsingItem();
                patrol(origin);return false;
            }
            if(bot.distanceTo(dragon.head)<64 && shoot(dragon.head)) {w.action="Shooting at dragon";return false;}
        }
        if (w.collect(s->s.is(Items.BOW)||s.is(Items.ARROW),8) || fetchArrow())return false;
        if(bot.isUsingItem() && bot.getUseItem().is(Items.BOW))bot.stopUsingItem();
        if(crystal!=null && bot.distanceTo(crystal)>12 && bag.has(Items.BOW) && bag.has(Items.ARROW)) {
            w.action="Repositioning for a shot";patrol(origin);
        } else {
            w.action="Waiting for a perch";
            if(delta.horizontalDistance()>5)w.nav.go(BlockPos.containing(origin.x,bot.getY(),origin.z),3);
            else if(dragon!=null)Drive.look(bot,dragon.head.position());
        }
        return false;
    }

    private Vec3 window(EndCrystal target) {
        Vec3 middle=target.getBoundingBox().getCenter();
        // A visible gap in the cage can still be blocked along the arrow's arc.
        // Test a small set of points across the crystal's own collision box.
        if(arcClear(middle.add(0,.57,0)))return middle.add(0,.57,0);
        for(double y:new double[]{.63,.04})
            for(double x:new double[]{0,-.63,.63})
                for(double z:new double[]{0,-.63,.63}) {
                    var spot=middle.add(x,y,z);
                    if(arcClear(spot))return spot;
                }
        return null;
    }
    private boolean arcClear(Vec3 dest) {
        var start=bot.getEyePosition().add(0,-.1,0);
        double time=start.distanceTo(dest)/2.88;
        double drop=0;
        for(int i=0;i<6;i++) {
            drop=5*(time-(1-Math.pow(.99,time))/.01);
            double span=start.distanceTo(dest.add(0,drop,0))/3;
            if(span>53)return false;
            time=Math.log(1-span*.01)/Math.log(.99);
        }
        Vec3 velocity=dest.add(0,drop,0).subtract(start).normalize().scale(3);
        Vec3 previous=start;
        // Check at tick resolution around the pillar rim and bars.
        for(double t=0;t<time;) {
            t=Math.min(time,t+(time-t<=6?1:4));
            double span=(1-Math.pow(.99,t))/.01;
            Vec3 p=start.add(velocity.scale(span)).add(0,-5*(t-span),0);
            var hit=bot.level().clip(new net.minecraft.world.level.ClipContext(previous,p,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE,bot));
            if(hit.getType()!=net.minecraft.world.phys.HitResult.Type.MISS)return false;
            previous=p;
        }
        return true;
    }
    private boolean shoot(Entity target) {
        if (!bag.has(Items.BOW)||!bag.has(Items.ARROW))return false;
        Vec3 center=target instanceof EndCrystal?crystalAim:target.getBoundingBox().getCenter();
        if(!(target instanceof EndCrystal) && !Terrain.clear(bot,center))return false;
        if(target instanceof EndCrystal && bot.tickCount<shotWait)return true;
        Vec3 start=bot.getEyePosition().add(0,-0.1,0);
        double flight=start.distanceTo(center)/2.88;
        Vec3 velocity=target instanceof EndCrystal?Vec3.ZERO:target.position().subtract(target.xo,target.yo,target.zo);
        if(velocity.lengthSqr()>3.5)velocity=Vec3.ZERO;
        Vec3 lead=center.add(velocity.scale(Math.min(14,flight)));
        double drop=0;
        // Vanilla arrows lose one percent of their speed and fall 0.05 blocks per tick.
        for(int i=0;i<6;i++) {
            double rate=(1-Math.pow(0.99,flight))/0.01;
            drop=5*(flight-rate);
            double needed=start.distanceTo(lead.add(0,drop,0))/3.0;
            if(needed>60)return false;
            flight=Math.log(1-needed*0.01)/Math.log(0.99);
        }
        Drive.look(bot,lead.add(0,drop+0.1,0));
        if (bot.tickCount<nextShot)return true;
        if (!bot.isUsingItem()) {
            if (!bag.equip(Items.BOW))return false;
            bot.gameMode.useItem(bot,bot.level(),bot.getMainHandItem(),InteractionHand.MAIN_HAND);
        } else if (bot.getUseItem().is(Items.BOW) && bot.getTicksUsingItem()>=21) {
            bot.releaseUsingItem();nextShot=bot.tickCount+5;
            if(target instanceof EndCrystal) {
                crystalShots++;
                shotWait=bot.tickCount+(int)Math.ceil(flight)+1;
            }
        }
        return true;
    }

    private Direction direction(Vec3 delta) {
        return Math.abs(delta.x)>Math.abs(delta.z)?(delta.x>0?Direction.EAST:Direction.WEST):
            (delta.z>0?Direction.SOUTH:Direction.NORTH);
    }

    private boolean needsBridge(Vec3 delta) {
        BlockPos q=bot.blockPosition().relative(direction(delta));
        return Terrain.open(bot.level(),q) && Terrain.landing(bot.level(),q,3)==null;
    }

    private boolean bridge(Vec3 delta) {
        Direction d=direction(delta);
        if(bridge==null)bridge=bot.blockPosition().relative(d).below();
        if(!Terrain.open(bot.level(),bridge.above())) {bridge=null;return false;}
        Drive.sneak(bot,true);
        BlockPos low=bridge.above(2);
        if(!Terrain.open(bot.level(),low)){
            if(bot.level().getBlockState(low).is(Blocks.END_STONE) && w.hands.mine(low)){
                w.action="Clearing bridge headroom";return true;
            }
            bridge=null;return false;
        }
        Vec3 aim=Vec3.atBottomCenterOf(bridge.above()).subtract(bot.position());
        if(Terrain.floor(bot.level(),bridge)) {
            if(aim.horizontalDistance()<0.24)bridge=null;
            else Drive.steer(bot,aim,0.35,false,false);
            return true;
        }
        Drive.look(bot,Vec3.atCenterOf(bridge.relative(d.getOpposite())).relative(d,0.5));
        for(Item i:List.of(Items.COBBLESTONE,Items.DIRT,Items.COBBLED_DEEPSLATE,Items.END_STONE,Items.NETHERRACK)) {
            if(!bag.has(i))continue;
            if(!w.hands.place(i,bridge) && aim.horizontalDistance()>0.36)Drive.steer(bot,aim,0.22,false,false);
            Drive.sneak(bot,true);return true;
        }
        w.action="Needs bridging blocks";return true;
    }
}
