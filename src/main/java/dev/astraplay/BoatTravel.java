package dev.astraplay;

import java.util.Comparator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.vehicle.boat.Boat;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Short, straight water crossings. The boat stays in the world on dismount. */
final class BoatTravel {
    private final Worker worker;
    private final ServerPlayer bot;
    private Boat boat;
    private BlockPos landing, destination;
    private int scanAt,launchAt,started,progressAt,waterY,rowAt;
    private double best;
    private float turn;

    BoatTravel(Worker worker){this.worker=worker;bot=worker.bot;}

    boolean riding(){return boat!=null && bot.getVehicle()==boat && boat.getControllingPassenger()==bot;}

    void beforeTick(){
        if(boat!=null && (!riding() || bot.tickCount-rowAt>5))stop();
    }

    void stop(){
        if(boat==null)return;
        if(riding())boat.setPaddleState(false,false);
        if(bot.getVehicle()==boat)bot.stopRiding();
        boat=null;landing=destination=null;turn=0;
        scanAt=bot.tickCount+40;
        worker.nav.reset();
    }

    private boolean water(BlockPos p){
        var world=bot.level();
        return world.isLoaded(p) && world.getWorldBorder().isWithinBounds(p) &&
            world.getBlockState(p).is(Blocks.WATER) && world.getFluidState(p).isSource() &&
            Terrain.open(world,p.above()) && world.getFluidState(p.above()).isEmpty() &&
            Terrain.open(world,p.above(2)) && !world.getFluidState(p.below()).is(FluidTags.LAVA);
    }

    private boolean bank(BlockPos feet){
        var world=bot.level();
        if(!Terrain.stand(world,feet) || !world.getFluidState(feet).isEmpty() ||
                !world.getFluidState(feet.below()).isEmpty() || world.getBlockState(feet).is(Blocks.NETHER_PORTAL))return false;
        for(var d:Direction.Plane.HORIZONTAL){
            var q=feet.relative(d);
            if(!world.isLoaded(q) || Terrain.danger(world.getBlockState(q)) ||
                    world.getFluidState(q.below()).is(FluidTags.LAVA))return false;
        }
        return true;
    }

    // Locate the opposite bank before boarding. Do not wander out to sea.
    private BlockPos crossing(Vec3 direction,double range){
        var launch=bot.position().add(direction.scale(2.2));
        var start=BlockPos.containing(launch.x,bot.getY()-.1,launch.z);
        if(!water(start)){
            if(!water(start.below()))return null;
            start=start.below();
        }
        waterY=start.getY();
        for(double d=2.5;d<=Math.min(42,range+.5);d+=.6){
            var sample=BlockPos.containing(bot.getX()+direction.x*d,waterY,bot.getZ()+direction.z*d);
            if(!water(sample))return d>=6 && bank(sample.above())?sample.above():null;
        }
        return null;
    }

    private Boat available(){
        var world=bot.level();
        return world.getEntitiesOfClass(Boat.class,bot.getBoundingBox().inflate(3.5),b->
                b.isAlive() && !b.isVehicle() && !b.isPassenger() && !b.hasCustomName() && !b.isLeashed() &&
                !b.isInLava() && !b.isUnderWater() && bot.isWithinEntityInteractionRange(b,0) &&
                water(BlockPos.containing(b.getX(),waterY,b.getZ())) && Math.abs(b.getY()-waterY-1)<.75 &&
                Terrain.clear(bot,b.getBoundingBox().getCenter()) &&
                world.getEntitiesOfClass(ServerPlayer.class,b.getBoundingBox().inflate(3),
                        p->!(p instanceof Avatar) && !p.isSpectator()).isEmpty())
                .stream().min(Comparator.comparingDouble(b->bot.distanceToSqr(b))).orElse(null);
    }

    private Boat launch(Vec3 dir){
        if(bot.tickCount<launchAt)return null;
        int slot=worker.bag.find(s->s.is(ItemTags.BOATS) && !s.is(ItemTags.CHEST_BOATS) &&
                !s.is(Items.BAMBOO_RAFT) && SupplyLink.simple(s));
        if(slot<0)return null;
        var aim=new Vec3(bot.getX()+dir.x*2.2,waterY+.85,bot.getZ()+dir.z*2.2);
        var world=bot.level();
        // Do not spend a boat on a crowded launch where we cannot board it.
        var area=new net.minecraft.world.phys.AABB(aim,aim).inflate(4);
        if(!world.getEntitiesOfClass(ServerPlayer.class,area,p->!(p instanceof Avatar) && !p.isSpectator()).isEmpty() ||
                !world.getEntitiesOfClass(net.minecraft.world.entity.vehicle.boat.AbstractBoat.class,area,
                        b->b.position().distanceToSqr(aim)<4).isEmpty())return null;
        var hit=world.clip(new ClipContext(bot.getEyePosition(),aim,ClipContext.Block.OUTLINE,ClipContext.Fluid.ANY,bot));
        if(hit.getType()!=HitResult.Type.BLOCK || !water(hit.getBlockPos()) ||
                hit.getLocation().distanceToSqr(aim)>.25 || !worker.bag.equip(slot))return null;
        Drive.look(bot,aim);
        if(!bot.gameMode.useItem(bot,world,bot.getMainHandItem(),InteractionHand.MAIN_HAND).consumesAction())return null;
        launchAt=bot.tickCount+180;
        bot.swing(InteractionHand.MAIN_HAND,true);
        return available();
    }

    boolean travel(BlockPos goal){
        int now=bot.tickCount;
        if(goal==null || !bot.isAlive() || bot.isRemoved() || bot.isInLava() || bot.isOnFire() ||
                !(bot instanceof Avatar a) || a.practice || bot.isUsingItem() || bot.isUnderWater()){
            stop();return false;
        }
        if(boat==null){
            if(now<scanAt || bot.isPassenger() || bot.isShiftKeyDown() || bot.getMainHandItem().is(Items.LEAD) ||
                    (!bot.onGround() && !bot.isInWater()))return false;
            scanAt=now+9;
            var delta=Vec3.atBottomCenterOf(goal).subtract(bot.position()).multiply(1,0,1);
            if(delta.horizontalDistance()<6 || Math.abs(goal.getY()-bot.getY())>6)return false;
            var dir=delta.normalize();
            landing=crossing(dir,delta.horizontalDistance());
            if(landing==null)return false;
            scanAt=now+32;
            Boat found=available();
            if(found==null)found=launch(dir);
            if(found==null)return false;
            Drive.look(bot,found.getBoundingBox().getCenter());
            bot.interactOn(found,InteractionHand.MAIN_HAND);
            if(bot.getVehicle()!=found)return false;
            boat=found;destination=goal.immutable();started=progressAt=now;rowAt=now-1;best=Double.MAX_VALUE;
            worker.hands.stop();worker.nav.reset();
        }
        if(!riding() || boat.level()!=bot.level() || !boat.isAlive() || boat.isLeashed() || boat.isInLava() ||
                boat.getPassengers().size()!=1 || destination.distSqr(goal)>16 || now-started>225 ||
                now-progressAt>52 || !bank(landing)){
            stop();return false;
        }
        var shore=Vec3.atBottomCenterOf(landing);
        var delta=shore.subtract(boat.position());
        double distance=delta.horizontalDistance();
        Drive.look(bot,shore.add(0,1,0));
        if(distance<1.5 || boat.horizontalCollision && distance<2.15){
            stop();worker.action="Stepping ashore";return false;
        }
        if(distance<best-.35){best=distance;progressAt=now;}
        var next=boat.position().add(delta.multiply(1,0,1).normalize().scale(.7));
        if(!water(BlockPos.containing(next.x,waterY,next.z))){stop();return false;}
        worker.action="Rowing to shore";
        if(now==rowAt)return true;
        rowAt=now;
        // Vanilla only processes local paddle input on a client. An Avatar
        // is server-controlled, so supply that thrust here and let the real
        // boat tick handle buoyancy, drag, collisions and passenger motion.
        float wanted=(float)Math.toDegrees(Math.atan2(-delta.x,delta.z));
        float error=Mth.wrapDegrees(wanted-boat.getYRot());
        turn=Math.clamp(turn*.9f+Math.clamp(error*.17f-turn,-1f,1f),-8f,8f);
        boat.setYRot(boat.getYRot()+turn);
        boolean forward=Math.abs(error)<22;
        boat.setPaddleState(forward || turn>.1f,forward || turn<-.1f);
        if(forward && boat.getDeltaMovement().horizontalDistance()<.38){
            double yaw=Math.toRadians(boat.getYRot());
            boat.setDeltaMovement(boat.getDeltaMovement().add(-Math.sin(yaw)*.04,0,Math.cos(yaw)*.04));
        }
        return true;
    }
}
