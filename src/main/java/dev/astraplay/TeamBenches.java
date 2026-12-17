package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/** Per-crew workstations. Only the builder searches and spends planks. Teammates
 * still have to walk to a real table and be within reach to craft. */
final class TeamBenches {
    private static final int REACH=18;
    record Choice(BlockPos table,boolean waiting) {}
    private static final Choice WAIT=new Choice(null,true), BUILD=new Choice(null,false);

    private static final class Table {
        final ServerLevel world;
        final BlockPos pos;
        final int owner;
        long sharedUntil;
        Table(ServerLevel level,BlockPos pos,int owner){
            world=level;this.pos=pos.immutable();this.owner=owner;
        }
    }
    private record Claim(ServerLevel world,BlockPos origin,ServerPlayer builder,Survey scan,long expires) {}
    private final List<Table> tables=new ArrayList<>();
    private final List<Claim> claims=new ArrayList<>();

    static boolean nearby(BlockPos from,BlockPos to){
        return Math.abs(from.getY()-to.getY())<=6 && from.distSqr(to)<=REACH*REACH;
    }
    private static boolean present(ServerLevel world,BlockPos pos){
        return world.isLoaded(pos) && world.getBlockState(pos).is(Blocks.CRAFTING_TABLE);
    }
    void release(ServerPlayer bot){claims.removeIf(c->c.builder==bot);}
    void placed(ServerPlayer bot,BlockPos pos){
        release(bot);
        remember(bot.level(),pos,bot.getId());
    }
    private Table remember(ServerLevel level,BlockPos pos,int owner){
        for(var table:tables)if(table.world==level && table.pos.equals(pos))return table;
        if(tables.size()>=128)tables.removeFirst();
        var table=new Table(level,pos,owner);
        tables.add(table);
        return table;
    }
    void using(ServerPlayer bot,BlockPos pos) {
        var table=remember(bot.level(),pos,-1);
        if(table.owner!=bot.getId())table.sharedUntil=bot.level().getGameTime()+200;
    }
    boolean shared(ServerPlayer bot,BlockPos pos) {
        for(var table:tables)if(table.world==bot.level() && table.pos.equals(pos))
            return table.owner!=bot.getId() || table.sharedUntil>table.world.getGameTime();
        return false;
    }

    Choice choose(ServerPlayer bot,Set<BlockPos> blocked) {
        ServerLevel level=bot.level();
        BlockPos here=bot.blockPosition();
        long now=level.getGameTime();
        Table best=null;
        double cost=Double.MAX_VALUE;
        for(int i=tables.size()-1;i>=0;i--){
            Table t=tables.get(i);
            if(t.world!=level || !nearby(here,t.pos) || blocked.contains(t.pos))continue;
            if(!present(level,t.pos)){tables.remove(i);continue;}
            double d=here.distSqr(t.pos);
            if(Terrain.see(bot,t.pos)!=null)d-=REACH*REACH;
            if(d<cost){best=t;cost=d;}
        }
        if(best!=null){
            release(bot);
            return new Choice(best.pos,false);
        }

        // Bound the lease even if a builder changes jobs, gets stuck or dies.
        // The server clock is common to every member, including late arrivals.
        claims.removeIf(c->c.expires<=now || !c.builder.isAlive() || c.builder.isRemoved()
                || c.builder.level()!=c.world || !nearby(c.origin,c.builder.blockPosition()));
        Claim mine=null;
        for(var c:claims)if(c.world==level && nearby(here,c.origin)){
            if(c.builder==bot){mine=c;break;}
            return WAIT;
        }
        if(mine==null){
            mine=new Claim(level,here.immutable(),bot,new Survey(bot),now+60);
            claims.add(mine);
        }
        // This bounded palette search is separate from the worker's ore search.
        // Do it once per local building request, even for a hundred runners.
        var found=mine.scan.seek(Survey.Find.WORKBENCH,REACH,6);
        if(!mine.scan.done)return WAIT;
        if(found!=null && blocked.contains(found)){mine.scan.skip(found);return WAIT;}
        if(found!=null && nearby(here,found) && present(level,found)){
            release(bot);
            return new Choice(found,false);
        }
        return BUILD;
    }
}
