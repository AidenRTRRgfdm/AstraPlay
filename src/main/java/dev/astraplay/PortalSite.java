package dev.astraplay;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** The face of a frame and the step the builder works from stay clear until transit. */
record PortalSite(ServerPlayer builder, ServerLevel level, BlockPos face, BlockPos step) {
    PortalSite(ServerPlayer builder,BlockPos face,BlockPos step){this(builder,builder.level(),face,step);}
    private static double horizontal(BlockPos at,Vec3 point) {
        double x=point.x-at.getX()-.5,z=point.z-at.getZ()-.5;
        return x*x+z*z;
    }
    boolean near(Vec3 p,double margin) {
        if(p.y<Math.min(step.getY(),face.getY())-2.5 || p.y>Math.max(step.getY(),face.getY())+4.2)return false;
        return horizontal(face,p)<(2.75+margin)*(2.75+margin) || horizontal(step,p)<(2.0+margin)*(2.0+margin);
    }
    boolean reserved(BlockPos p){return near(Vec3.atBottomCenterOf(p),.2);}
}
