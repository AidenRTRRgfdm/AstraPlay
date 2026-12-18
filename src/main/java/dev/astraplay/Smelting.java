package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;

/** Up to two furnaces owned and placed by this runner. No free smelts or tick changes. */
final class Smelting {
    private final Runner run;
    private final Worker w;
    private final ServerPlayer bot;
    private final Bag bag;
    private static final Object C=ItemTags.STONE_TOOL_MATERIALS;
    final BlockPos[] stations=new BlockPos[2];
    private final int[] misses={0,0};
    private BlockPos side;
    private int stoneUntil,goal,amount,setup,checkAt,scanAt,workUntil,output,allowed;
    private boolean split;
    int batches,parallel,sideWork;

    Smelting(Runner r){run=r;w=r.w;bag=r.bag;bot=r.bot;}
    boolean busy(){return goal>0;}
    void clear(){stations[0]=stations[1]=side=supportOre=null;stoneUntil=goal=checkAt=coalUntil=coalRetry=supportAt=0;misses[0]=misses[1]=0;}
    private int restoreUntil,coalUntil,coalRetry,supportAt;
    private BlockPos supportOre;

    CompoundTag saveTask(){
        var d=new CompoundTag();
        int t=bot.tickCount;
        for(int i=0;i<2;i++)TaskState.put(d,"Furnace"+i,stations[i]);
        d.putInt("Batches",batches);d.putInt("Parallel",parallel);d.putInt("SideWork",sideWork);
        TaskState.deadline(d,"Stone",t,stoneUntil);
        if(busy()){
            d.putInt("Goal",goal);d.putInt("Amount",amount);d.putInt("Output",output);
            d.putInt("Age",t-setup);d.putBoolean("Split",split);
            TaskState.put(d,"Side",side);TaskState.deadline(d,"Work",t,workUntil);
        }
        return d;
    }

    void loadTask(CompoundTag d){
        clear();
        int t=bot.tickCount;
        batches=TaskState.number(d,"Batches",Integer.MAX_VALUE);
        parallel=TaskState.number(d,"Parallel",Integer.MAX_VALUE);
        sideWork=TaskState.number(d,"SideWork",Integer.MAX_VALUE);
        stoneUntil=TaskState.until(d,"Stone",t,300);
        // Ingredients, burn time and output slots live exclusively in the world.
        for(int i=0;i<2;i++)stations[i]=TaskState.target(d,"Furnace"+i,bot,32,s->s.is(Blocks.FURNACE));
        if(stations[0]==null || stations[0].equals(stations[1])){
            stations[0]=stations[1];stations[1]=null;
        }
        amount=TaskState.number(d,"Amount",64);
        if(stations[0]==null || amount==0)return;
        goal=TaskState.number(d,"Goal",64);
        if(goal<amount){goal=0;return;}
        output=TaskState.number(d,"Output",amount);
        split=amount>=4 && d.getBooleanOr("Split",false);
        allowed=split?(amount+1)/2:amount;
        setup=t-TaskState.number(d,"Age",231);
        side=TaskState.pos(d,"Side",bot,6);workUntil=TaskState.until(d,"Work",t,5);
        restoreUntil=t+60;
        if(busy() && bag.link!=null)bag.link.restoreSmelt(bot,this);
    }

    private AbstractFurnaceBlockEntity furnace(int i) {
        var p=stations[i];
        if(p!=null && bot.level().isLoaded(p) && bot.level().getBlockState(p).is(Blocks.FURNACE) &&
                 bot.level().getBlockEntity(p) instanceof AbstractFurnaceBlockEntity tile)return tile;
        return null;
    }
    private boolean lit(int i){return bot.level().getBlockState(stations[i]).getValue(FurnaceBlock.LIT);}
    private int fuel(){return bag.count(ItemTags.COALS)*8+bag.count(ItemTags.PLANKS)*3/2+6*bag.count(ItemTags.LOGS_THAT_BURN);}
    private boolean makeFurnace(){
        if(bag.has(Items.FURNACE))return true;
        if(!run.rock(8))return false;
        if(run.bench())run.make("Crafting furnace",3,C,C,C,C,null,C,C,C,C);
        return false;
    }
    private boolean place(int i){
        stations[i]=w.hands.station(Items.FURNACE);
        w.action=i==0?"Placing furnace":"Adding a second furnace";
        if(stations[i]!=null)misses[i]=0;
        else if(i==0 && w.hands.digging==null)w.explore();
        return stations[i]!=null;
    }
    // Hand off the order, never the contents. The world owns the furnace slots.
    boolean takeOver(Smelting old){
        if(!old.busy() || old.bot.level()!=bot.level() || old.stations[0]==null)return false;
        for(int i=0;i<old.stations.length;i++){
            var p=old.stations[i];
            if(p!=null && (p.distSqr(bot.blockPosition())>18*18 || old.furnace(i)==null))return false;
        }
        int jobs=batches,dual=parallel,work=sideWork;
        loadTask(old.saveTask());
        batches=jobs;parallel=dual;sideWork=work;
        if(!busy())return false;
        old.clear();return true;
    }

    boolean start(int need){
        if(busy())return advance() && bag.count(Items.IRON_INGOT)>=need;
        int count=need-bag.count(Items.IRON_INGOT);
        if(count<=0)return true;
        if(bag.link!=null && !bag.link.claimSmelt(bot,this)){support(count);return false;}
        if(busy())return advance() && bag.count(Items.IRON_INGOT)>=need;
        supportOre=null;
        for(int i=0;i<2;i++){
            if(furnace(i)==null || stations[i].distSqr(bot.blockPosition())>18*18)stations[i]=null;
        }
        if(stations[0]==null && stations[1]!=null){stations[0]=stations[1];stations[1]=null;}
        if(stations[0]==null && !bag.has(Items.FURNACE) && count>=4 &&
            bag.count(ItemTags.STONE_TOOL_MATERIALS)<16) {
            if(stoneUntil==0)stoneUntil=bot.tickCount+300;
            if(bot.tickCount<stoneUntil && !run.rock(16))return false;
        }
        if(stations[0]==null && !makeFurnace())return false;
        stoneUntil=0;
        // Reserve fuel before putting ore in a furnace. One coal is sufficient for
        // a single batch of eight, but two active furnaces need two fuel sources.
        int planks=bag.count(ItemTags.PLANKS),coals=bag.count(ItemTags.COALS);
        if(coals==0 && planks*3/2<count && bag.hasYieldPick(Blocks.COAL_ORE.defaultBlockState())) {
            int t=bot.tickCount;
            if(t>=coalRetry && bag.count(OreSupply::coalOre)>0){
                coalUntil=t+100;coalRetry=t+250;
            }
            if(t<coalUntil){w.gather(Survey.Find.COAL);return false;}
        }
        if(fuel()<count && !(stations[0]!=null && lit(0))) {
            int needed=(Math.max(1,count-coals*8)*2+2)/3;
            if(!run.planks(needed))return false;
        }
        if(stations[0]==null && !place(0))return false;
        if(Terrain.see(bot,stations[0])==null) {approach(0);return false;}
        goal=need;amount=count;batches++;setup=bot.tickCount;checkAt=0;side=null;output=0;
        split=count>=4 && (coals>=2 || coals==1 && planks>=((count/2)*2+2)/3 ||
            planks>=((count+1)/2*2+2)/3+(count/2*2+2)/3 || bag.has(ItemTags.LOGS_THAT_BURN) ||
            (stations[1]!=null && (lit(1) || lit(0))));
        allowed=split?(count+1)/2:count;
        return advance();
    }
    // Give a small group the missing materials, not 100 competing
    // workbenches and 100 searches for the same piece of gravel.
    private void support(int count){
        int now=bot.tickCount;
        if(w.survey.team!=null && w.survey.team.slot(bot)<=5){
            if(!bag.has(Items.FLINT) && !bag.has(Items.FLINT_AND_STEEL)){w.gather(Survey.Find.GRAVEL);return;}
            if(fuel()<count && !bag.has(ItemTags.LOGS_THAT_BURN)){w.gather(Survey.Find.LOG);return;}
            if(bag.count(ItemTags.STONE_TOOL_MATERIALS)<16 && bag.hasYieldPick(Blocks.STONE.defaultBlockState())){
                w.gather(Survey.Find.STONE);return;
            }
        }
        var world=bot.level();
        if(supportOre!=null && (!world.isLoaded(supportOre) ||
                !Survey.Find.IRON.check.test(world.getBlockState(supportOre)) &&
                !Survey.Find.COAL.check.test(world.getBlockState(supportOre))))supportOre=null;
        if(supportOre==null && now>=supportAt){
            supportAt=now+19+Math.floorMod(bot.getId(),17);
            if(w.collect(s->OreSupply.iron(s) || OreSupply.diamondOre(s) || s.is(Items.DIAMOND) ||
                    s.is(Items.IRON_INGOT) || s.is(Items.FLINT) || s.is(ItemTags.COALS),5,true)){
                supportAt=now+2;return;
            }
            boolean iron=OreSupply.ironStock(bag)<16,coal=bag.count(ItemTags.COALS)<3;
            if(iron || coal)for(var p:BlockPos.withinManhattan(bot.blockPosition(),2,1,2)){
                if(!world.isLoaded(p))continue;
                var state=world.getBlockState(p);
                if(!(iron && Survey.Find.IRON.check.test(state) || coal && Survey.Find.COAL.check.test(state)))continue;
                if(w.hands.unsafe(p) || w.survey.team!=null && w.survey.team.taken(bot,p) || Terrain.see(bot,p)==null)continue;
                supportOre=p.immutable();break;
            }
        }
        if(supportOre!=null){
            if(w.hands.mine(supportOre)){w.action="Gathering ore for the team";return;}
            supportOre=null;
        }
        w.action="Guarding";
    }

    private void approach(int i) {
        w.action="Returning to furnace "+(i+1);
        if(++misses[i]>160 || !w.travel(stations[i],1.25,false)){
            w.nav.reset();
            if(misses[i]>160){stations[i]=null;misses[i]=0;goal=0;}
        }
    }
    private boolean fuel(int i,AbstractFurnaceBlockEntity tile) {
        if(!tile.getItem(1).isEmpty() || lit(i))return true;
        int from=bag.find(st->st.is(ItemTags.COALS));
        if(from<0)from=bag.find(st->st.is(ItemTags.PLANKS));
        if(from<0) {run.planks(2);return false;}
        tile.setItem(1,bag.inv.removeItem(from,1));
        tile.setChanged();bot.swing(InteractionHand.MAIN_HAND,!(bot instanceof Avatar));
        return true;
    }

    boolean advance() {
        if(!busy())return true;
        if(bag.link!=null && !bag.link.claimSmelt(bot,this)){
            w.action="Waiting for team furnace";
            return false;
        }
        int now=bot.tickCount;
        if(now<restoreUntil){
            for(BlockPos p:stations)if(p!=null && !bot.level().isLoaded(p)){
                w.action="Returning to furnace";return false;
            }
            restoreUntil=0;
        }
        if(now<checkAt) {whileCooking();return false;}
        boolean adding=split && stations[1]==null;
        int in=0,litCount=0;
        for(int i=0;i<2;i++) {
            if(stations[i]==null)continue;
            var tile=furnace(i);
            if(tile==null) {stations[i]=null;if(i==0){goal=0;return false;}split=false;continue;}
            if(Terrain.see(bot,stations[i])==null) {
                if(i==1 && tile.getItem(0).isEmpty() && tile.getItem(2).isEmpty()){split=false;stations[i]=null;continue;}
                approach(i);return false;
            }
            misses[i]=0;
            if(tile.getItem(2).is(Items.IRON_INGOT)) {
                Drive.look(bot,Vec3.atCenterOf(stations[i]));
                int n=tile.getItem(2).getCount();output+=n;
                bag.give(tile.removeItem(2,n));tile.awardUsedRecipesAndPopExperience(bot);tile.setChanged();
            }
            if(OreSupply.iron(tile.getItem(0))) {
                in+=tile.getItem(0).getCount();
                if(!fuel(i,tile))return false;
                litCount++;
            }
        }
        int remaining=goal-bag.count(Items.IRON_INGOT)-in;
        if(in==0 && (remaining<=0 || output>=amount)) {goal=0;side=null;return true;}
        if(remaining>0 && output+in<amount) {
            for(int i=0;i<(split?2:1) && remaining>0;i++) {
                var tile=furnace(i);
                if(tile==null || !tile.getItem(0).isEmpty())continue;
                int slot=bag.find(OreSupply::iron);
                if(slot<0)break;
                int take=i==0 && split?Math.min(remaining,Math.max(0,allowed-output)):remaining;
                take=Math.min(take,amount-output-in);
                if(take<=0)continue;
                Drive.look(bot,Vec3.atCenterOf(stations[i]));
                var stack=bag.inv.removeItem(slot,take);
                in+=stack.getCount();remaining-=stack.getCount();
                tile.setItem(0,stack);tile.setChanged();
                if(!fuel(i,tile))return false;
                litCount++;
                if(i==1 && litCount>=2){
                    parallel++;
                    AstraPlay.note((bot instanceof Avatar?bot.getPlainTextName():"You")+" • Split "+amount+" iron between two furnaces");
                }
            }
        }
        if(adding && remaining>0) {
            if(now-setup>230)split=false;
            else if(bag.has(Items.FURNACE)) {place(1);return false;}
            else if(bag.count(ItemTags.STONE_TOOL_MATERIALS)>=8) {
                if(run.bench())run.make("Crafting second furnace",3,C,C,C,C,null,C,C,C,C);
                return false;
            } else if(sideTask(true))return false;
            else if(now-setup>52)split=false;
        }
        if(in==0 && remaining>0) {goal=0;return false;}
        checkAt=now+(adding?2:10);
        whileCooking();return false;
    }

    private void whileCooking(){
        w.action=(split && stations[1]!=null?"2 furnaces":"Smelting")+" • iron "+bag.count(Items.IRON_INGOT)+"/"+goal;
        if(split && stations[1]==null){sideTask(true);return;}
        if(bot.tickCount<workUntil)return;
        if(bag.count(Items.STICK)<2 && bag.count(ItemTags.PLANKS)>=4 && fuel()>amount-output+3) {
            run.make("Smelting • crafting sticks",1,ItemTags.PLANKS,ItemTags.PLANKS);
            sideWork++;workUntil=bot.tickCount+5;return;
        }
        if(bag.has(ItemTags.LOGS_THAT_BURN) && bag.count(ItemTags.PLANKS)<5) {
            run.make("Smelting • making planks",1,ItemTags.LOGS_THAT_BURN);
            sideWork++;workUntil=bot.tickCount+5;return;
        }
        sideTask(false);
    }

    // Only use reachable blocks and drops. Keep both loaded furnaces within reach.
    private boolean sideTask(boolean stone) {
        if(stations[0]==null)return false;
        var world=bot.level();
        if(side!=null && (!world.isLoaded(side) || !useful(side,stone) || Terrain.see(bot,side)==null))side=null;
        if(side==null && bot.tickCount>=scanAt) {
            scanAt=bot.tickCount+12;
            var here=bot.blockPosition();
            for(var item:world.getEntitiesOfClass(ItemEntity.class,bot.getBoundingBox().inflate(2.6,1.1,2.6),e->
                    e.isAlive() && !PackSpace.left(e) && !e.isInLava() && !e.hasPickUpDelay() && bot.hasLineOfSight(e) &&
                    (e.getItem().is(ItemTags.STONE_TOOL_MATERIALS)||e.getItem().is(Items.FLINT)||OreSupply.iron(e.getItem())||
                     e.getItem().is(ItemTags.COALS)||e.getItem().is(ItemTags.LOGS_THAT_BURN)||Bag.edible(e.getItem())))) {
                var p=item.blockPosition();
                if(stations[0].distSqr(p)<=9 && (stations[1]==null || stations[1].distSqr(p)<=9) && Terrain.stand(world,p)){
                    w.nav.go(p,.24);w.action="Smelting • gathering drops";return true;
                }
            }
            for(var p:BlockPos.withinManhattan(here,3,2,3)) {
                if(!world.isLoaded(p) || p.getY()<here.getY() || !useful(p,stone) || p.equals(here) || w.hands.unsafe(p) ||
                        w.survey.team!=null && w.survey.team.taken(bot,p))continue;
                if(Terrain.see(bot,p)!=null){side=p.immutable();break;}
            }
        }
        if(side!=null) {
            String item=world.getBlockState(side).getBlock().getName().getString();
            if(w.hands.mine(side,stone)){
                if(world.getBlockState(side).isAir()){sideWork++;side=null;}
                w.action="Smelting • mining "+item;return true;
            }
            side=null;
        }
        return false;
    }
    private boolean useful(BlockPos pos,boolean stone){
        var state=bot.level().getBlockState(pos);
        if(stone)return Survey.Find.STONE.check.test(state);
        return Survey.Find.GRAVEL.check.test(state) && !bag.has(Items.FLINT) && !bag.has(Items.FLINT_AND_STEEL)
            || Survey.Find.IRON.check.test(state) && bag.count(OreSupply::iron)<9
            || Survey.Find.COAL.check.test(state) && bag.count(ItemTags.COALS)<4
            || Survey.Find.LOG.check.test(state) && bag.count(ItemTags.LOGS_THAT_BURN)<3;
    }
}
