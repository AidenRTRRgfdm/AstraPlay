package dev.astraplay;

import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Searches only already-loaded terrain. Uses section palettes to skip empty sections. */
final class Survey {
    enum Find {
        LOG("wood",s->s.is(BlockTags.LOGS_THAT_BURN)),
        STONE("stone",s->s.is(Blocks.STONE)||s.is(Blocks.DEEPSLATE)),
        IRON("iron",s->s.is(BlockTags.IRON_ORES)),
        COAL("coal",s->s.is(BlockTags.COAL_ORES)),
        DIAMOND("diamonds",s->s.is(BlockTags.DIAMOND_ORES)),
        GRAVEL("gravel",s->s.is(Blocks.GRAVEL)),
        OBSIDIAN("obsidian",s->s.is(Blocks.OBSIDIAN)),
        WATER("water",s->s.is(Blocks.WATER)&&s.getFluidState().isSource()),
        LAVA("lava",s->s.is(Blocks.LAVA)&&s.getFluidState().isSource()),
        PORTAL("Nether portal",s->s.is(Blocks.NETHER_PORTAL)),
        END_FRAME("portal frames",s->s.is(Blocks.END_PORTAL_FRAME)),
        END_PORTAL("End portal",s->s.is(Blocks.END_PORTAL)),
        FORTRESS("fortress",s->s.is(Blocks.NETHER_BRICKS)||s.is(Blocks.NETHER_BRICK_FENCE)),
        SPAWNER("spawner",s->s.is(Blocks.SPAWNER)),
        HAY("hay",s->s.is(Blocks.HAY_BLOCK)),
        WORKBENCH("workbench",s->s.is(Blocks.CRAFTING_TABLE));
        final String label;
        final Predicate<BlockState> check;
        Find(String label,Predicate<BlockState> check) {this.label=label;this.check=check;}
    }
    private record Area(int x,int y,int z,double distance) {}
    private final ServerPlayer bot;
    private final Map<BlockPos,Integer> avoid=new HashMap<>();
    private final List<Area> areas=new ArrayList<>();
    private Find kind;
    private BlockPos center,best;
    private int cursor,r,h;
    private double nearest;
    private ServerLevel world;
    boolean done;
    Crew team;
    PortalSite protectedSite;

    Survey(ServerPlayer bot) {this.bot=bot;}

    void clear() { kind=null; done=false; best=null; areas.clear(); }
    void skip(BlockPos p) {
        avoid.put(p.immutable(),bot.tickCount+350);
        clear();
    }
    private static int dist(int v,int sec) { return Math.max(0,Math.max(sec*16-v,v-(sec*16+15))); }
    private static double sq(double x) { return x*x; }
    private void start(Find f,int radius,int height) {
        kind=f; center=bot.blockPosition(); r=radius; h=height; cursor=0; best=null; done=false;
        if (world!=bot.level()) {avoid.clear();world=bot.level();}
        avoid.entrySet().removeIf(e->e.getValue()<bot.tickCount);
        nearest=Double.POSITIVE_INFINITY;
        areas.clear();
        int cx=center.getX(),cy=center.getY(),cz=center.getZ();
        for(int x=(cx-r)>>4;x<=((cx+r)>>4);x++)
            for(int z=(cz-r)>>4;z<=((cz+r)>>4);z++)
                for(int y=Math.max(world.getMinSectionY(),(cy-h)>>4);y<=Math.min(world.getMaxSectionY(),(cy+h)>>4);y++) {
                    double d=sq(dist(cx,x))+sq(dist(cz,z))+1.6*sq(dist(cy,y));
                    areas.add(new Area(x,y,z,d));
                }
        areas.sort(Comparator.comparingDouble(Area::distance));
    }

    BlockPos seek(Find f,int radius,int height) {
        if (kind!=f || world!=bot.level() || r!=radius || h!=height) start(f,radius,height);
        if(done)return best;
        int checks=0, sections=0;
        boolean helper=bot instanceof Avatar av && av.helper;
        long end=System.nanoTime()+(helper?270_000L:550_000L);
        while(cursor<areas.size() && checks<(helper?2:5) && sections++<(helper?28:56)) {
            if((sections&3)==0 && System.nanoTime()>end)break;
            Area a=areas.get(cursor++);
            if(a.distance()>=nearest) { done=true; break; }
            LevelChunk chunk=world.getChunkSource().getChunkNow(a.x,a.z);
            if (chunk==null) continue;
            LevelChunkSection part=chunk.getSection(world.getSectionIndexFromSectionY(a.y));
            if (part.hasOnlyAir() || !part.maybeHas(f.check)) continue;
            checks++;
            int cx=center.getX(),cy=center.getY(),cz=center.getZ();
            for(int y=Math.max(0,cy-h-a.y*16);y<=Math.min(15,cy+h-a.y*16);y++) {
                int absY=y+a.y*16;
                double dy=sq(absY-cy)*1.6;
                if(dy>=nearest) continue;
                for(int z=Math.max(0,cz-r-a.z*16);z<=Math.min(15,cz+r-a.z*16);z++){
                    int absZ=z+a.z*16;
                    double d=dy+sq(absZ-cz);
                    if (d>=nearest) continue;
                    for(int x=Math.max(0,cx-r-a.x*16);x<=Math.min(15,cx+r-a.x*16);x++){
                        int absX=x+a.x*16;
                        double score=d+sq(absX-cx);
                        if(score>=nearest || !f.check.test(part.getBlockState(x,y,z))) continue;
                        BlockPos p=new BlockPos(absX,absY,absZ);
                        if(avoid.containsKey(p) || !world.getWorldBorder().isWithinBounds(p)
                                || team!=null && team.taken(bot,p) || protectedSite!=null && protectedSite.reserved(p))continue;
                        if(f==Find.LAVA) {
                            if(!Terrain.open(world,p.above()))continue;
                            boolean rim=false;
                            for(var dir:net.minecraft.core.Direction.Plane.HORIZONTAL) {
                                var bank=p.relative(dir);
                                if(Terrain.floor(world,bank) && world.getFluidState(bank).isEmpty()
                                        && Terrain.open(world,bank.above())) {rim=true;break;}
                            }
                            if(!rim)continue;
                        }
                        if(f==Find.WATER && !Terrain.open(world,p.above()))score+=55;
                        // Skip doomed drops now so a safer source can win this same search.
                        if(switch(f) {
                            case LOG,STONE,IRON,COAL,DIAMOND,GRAVEL,OBSIDIAN,HAY -> Terrain.burnsBelow(world,p);
                            default -> false;
                        })continue;
                        if (f==Find.LOG && absY>cy+4) score+=64;
                        if (absY<cy-1 && !Terrain.open(world,p.above())) score+=10;
                        if (score<nearest) { nearest=score; best=p; }
                    }
                }
            }
        }
        if(cursor>=areas.size())done=true;
        return done?best:null;
    }
}
