package dev.astraplay;

import net.minecraft.nbt.CompoundTag;

import net.minecraft.server.level.ServerPlayer;

import java.util.Comparator;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import static dev.astraplay.Survey.Find;

final class Runner {
    enum Goal { PROGRESS, FORAGE, STOCK_WOOD, SCOUT, DEFEND }
    final Worker w;
    final ServerPlayer bot;
    final Bag bag;
    final Expedition trip;
    private static final Object P=ItemTags.PLANKS, S=Items.STICK, C=ItemTags.STONE_TOOL_MATERIALS, I=Items.IRON_INGOT;
    private BlockPos table,placedTable;
    private ServerLevel tableWorld;
    private final java.util.Map<BlockPos,Integer> blockedTables=new java.util.HashMap<>();
    private int packUntil,packRetry;
    final Smelting fire;
    private int waitUntil, tableMiss, gathered, goalUntil, goalStart;
    private boolean stocked;
    private int avoidMob,avoidUntil,armorSearch;
    private boolean armorDone;
    private Gear.Mode lastMode;
    private ServerLevel previous;
    private Goal intent=Goal.PROGRESS;
    int best;
    String milestone="Start";

    Runner(Worker worker) {
        w=worker;bot=w.bot;bag=w.bag;trip=new Expedition(this);fire=new Smelting(this);
        previous=tableWorld=bot.level();
    }

    CompoundTag saveTask() {
        var d=new CompoundTag();
        int t=bot.tickCount;
        d.putString("Level",previous.dimension().identifier().toString());
        d.putInt("Best",best);d.putString("Milestone",milestone);
        d.putString("Goal",goal().name());d.putInt("Gathered",gathered);
        d.putInt("GoalAge",t-goalStart);TaskState.deadline(d,"GoalTime",t,goalUntil);
        d.putBoolean("Stocked",stocked);d.putBoolean("ArmorDone",armorDone);
        d.putInt("ArmorSearch",armorSearch);
        if(lastMode!=null)d.putString("ArmorMode",lastMode.name());
        if(tableWorld==previous){
            TaskState.put(d,"Table",table);TaskState.put(d,"Placed",placedTable);
            TaskState.deadline(d,"Pack",t,packUntil);TaskState.deadline(d,"Retry",t,packRetry);
            d.putInt("Miss",tableMiss);
        }
        TaskState.deadline(d,"Wait",t,waitUntil);
        if(kitUntil!=0)d.putInt("Kit",Math.max(0,kitUntil-t));
        d.put("Fire",fire.saveTask());d.put("Trip",trip.saveTask());
        return d;
    }

    void loadTask(CompoundTag d) {
        if(d.isEmpty())return;
        int t=bot.tickCount;
        best=TaskState.number(d,"Best",17);
        String saved=d.getStringOr("Milestone","Start");
        if(!saved.isBlank() && saved.length()<=64)milestone=saved;
        intent=TaskState.choice(d,"Goal",Goal.class,Goal.PROGRESS);
        gathered=TaskState.number(d,"Gathered",4096);
        goalStart=t-TaskState.number(d,"GoalAge",600);
        goalUntil=TaskState.until(d,"GoalTime",t,600);
        stocked=d.getBooleanOr("Stocked",false);
        lastMode=TaskState.choice(d,"ArmorMode",Gear.Mode.class,null);
        armorDone=d.getBooleanOr("ArmorDone",false);armorSearch=TaskState.number(d,"ArmorSearch",1800);
        previous=tableWorld=bot.level();
        if(!d.getStringOr("Level","").equals(previous.dimension().identifier().toString())){
            trip.arrived();return;
        }
        table=TaskState.target(d,"Table",bot,64,Find.WORKBENCH.check);
        placedTable=TaskState.target(d,"Placed",bot,64,Find.WORKBENCH.check);
        tableMiss=TaskState.number(d,"Miss",150);
        packUntil=TaskState.until(d,"Pack",t,230);packRetry=TaskState.until(d,"Retry",t,260);
        waitUntil=TaskState.until(d,"Wait",t,30);
        if(d.contains("Kit"))kitUntil=Math.max(1,t+TaskState.number(d,"Kit",1200));
        fire.loadTask(d.getCompoundOrEmpty("Fire"));trip.loadTask(d.getCompoundOrEmpty("Trip"));
    }

    void goal(Goal plan,int ticks) {
        intent=plan; goalStart=bot.tickCount; goalUntil=bot.tickCount+ticks;
        gathered=bag.count(ItemTags.LOGS_THAT_BURN);
    }
    Goal goal() {return bot.tickCount<goalUntil?intent:Goal.PROGRESS;}

    void mark(int number,String label) {
        if (number>best) {
            best=number;milestone=label;
            AstraPlay.LOG.info("Astra milestone {} at {} ticks",label,bot.tickCount);
        }
    }

    Mob mob(double range,Predicate<Mob> select) {
        return bot.level().getEntitiesOfClass(Mob.class,bot.getBoundingBox().inflate(range),
            e->e.isAlive() && !e.isRemoved() && !e.hasCustomName() && select.test(e) && bot.hasLineOfSight(e))
            .stream().min(Comparator.comparingDouble(e->bot.distanceToSqr(e))).orElse(null);
    }

    boolean defend(double radius) {
        Mob enemy=mob(radius,e->e instanceof Enemy && (e.getId()!=avoidMob || bot.tickCount>=avoidUntil) && (e.getTarget()==bot || (e.isAggressive() && bot.distanceToSqr(e)<16)
                || e.getType()==EntityType.CREEPER && bot.distanceToSqr(e)<25));
        if (enemy==null) {w.combat.release();return false;}
        if(w.combat.focusId==enemy.getId() && bot.tickCount-w.combat.contact>160) {
            avoidMob=enemy.getId();avoidUntil=bot.tickCount+140;w.combat.focusId=-1;
            w.combat.release();w.nav.reset();return false;
        }
        if (bot.isUsingItem() && Bag.edible(bot.getUseItem())) bot.stopUsingItem();
        w.combat.fight(enemy);w.action=w.combat.action+" • "+enemy.getType().getDescription().getString();return true;
    }

    boolean forage(boolean required) {
        if (w.collect(Bag::edible,9))return true;
        if (bag.has(Items.HAY_BLOCK)) { make("Turning hay into wheat",1,Items.HAY_BLOCK);return true; }
        if (bag.count(Items.WHEAT)>=3 && bench()) {make("Baking bread",3,Items.WHEAT,Items.WHEAT,Items.WHEAT);return true;}
        var crew=w.survey.team;
        Mob food=mob(23,e->!e.isBaby() && (crew==null || crew.canHunt(bot,e)) && (e.getType()==EntityType.COW || e.getType()==EntityType.PIG ||
                e.getType()==EntityType.SHEEP || e.getType()==EntityType.CHICKEN));
        if(food==null) {
            if(required) {w.action="Looking for food";w.explore();}
            return required;
        }
        if(crew!=null)crew.hunting(bot,food);
        w.combat.fight(food);w.action="Hunting for food";return true;
    }

    void replan(boolean persistent) {
        if(persistent) {
            if(table!=null && Terrain.see(bot,table)==null)abandonBench();
            trip.retry();goalUntil=0;
        }
        waitUntil=0;
    }

    void tick() {
        w.begin();
        if (bot.level()!=previous) {
            previous=bot.level();checkTableWorld();fire.clear();
            trip.arrived();
        }
        if(w.escapeHazard())return;
        if(trip.escapeLava() || trip.clearDoorway())return;
        if (trip.dodge() || defend(goal()==Goal.DEFEND?15:8))return;
        if (bag.eat()) {w.action="Eating";return;}
        if (bot.tickCount<waitUntil)return;
        if(fire.busy()){fire.advance();return;}
        // Finish a pour before taking an unrelated planner detour. The casting
        // sequence has its own timeouts, including attempts to recover water.
        if(trip.frameReady() || trip.relaying() || trip.goingBack()) {trip.tick();return;}
        if(w.recovery.check(this,true) || !w.collectingPriority() && w.gear.nearby())return;
        if (bot.level().dimension()!=Level.OVERWORLD) {trip.tick();return;}
        if (goal()==Goal.SCOUT && bot.tickCount-goalStart<160) {w.action="Scouting";w.explore();return;}
        if (goal()==Goal.STOCK_WOOD && bag.count(ItemTags.LOGS_THAT_BURN)<gathered+3) {w.gather(Find.LOG);return;}
        if (goal()==Goal.FORAGE && bag.count(Bag::edible)<4 && forage(true)) return;
        if (bot.getFoodData().getFoodLevel()<13 && bag.count(Bag::edible)==0 && forage(false))return;
        if (trip.inFinalApproach()) {trip.tick();return;}
        if (!outfit()) return;
        trip.tick();
    }

    private int kitUntil=0,scavengeAt,visitUntil;
    private Mob supply;
    // Use recovered supplies for the End. Waiting for a missing optional item
    // must never keep a runner away from an open portal.
    boolean prepareEndKit(){
        int now=bot.tickCount;
        if(kitUntil==0)kitUntil=now+1200;
        if(now>kitUntil)return false;
        boolean bow=bag.has(Items.BOW),arrows=bag.count(Items.ARROW)<40;
        if(bow && !arrows)return false;
        int wood=bag.count(ItemTags.LOGS_THAT_BURN)*4+bag.count(ItemTags.PLANKS);
        boolean canBow=!bow && bag.count(Items.STRING)>=3;
        boolean canCraftArrows=arrows && bag.has(Items.FEATHER) && bag.has(Items.FLINT);
        boolean needTable=table==null && !bag.has(Items.CRAFTING_TABLE);
        int need=canBow?3:1;
        if((canBow || canCraftArrows) && wood>=((bag.count(Items.STICK)<need?2:0)+(needTable?4:0))) {
            if(!sticks(need) || !bench())return true;
            if(canBow)make("Crafting a bow",3,null,S,Items.STRING,S,null,Items.STRING,null,S,Items.STRING);
            else make("Crafting arrows",1,Items.FLINT,S,Items.FEATHER);
            return true;
        }
        if(now>=scavengeAt || supply!=null) {
            if(w.collect(s->!bow && (s.is(Items.BOW) || s.is(Items.STRING)) ||
                    arrows && (s.is(Items.ARROW) || s.is(Items.FLINT) || s.is(Items.FEATHER)),7))return true;
            if(supply!=null && (!supply.isAlive() || supply.level()!=bot.level() || now>visitUntil ||
                bot.distanceToSqr(supply)>19*19 || !bot.hasLineOfSight(supply))) {
                supply=null;scavengeAt=now+75;return false;
            }
            if(supply==null){
                scavengeAt=now+50;
                if(bot.getHealth()<12)return false;
                supply=mob(13,m->!bow && !canBow && (m.getType()==EntityType.SPIDER || m.getType()==EntityType.CAVE_SPIDER) ||
                    arrows && (m.getType()==EntityType.SKELETON || m.getType()==EntityType.STRAY ||
                    m.getType()==EntityType.CHICKEN && !m.isBaby() && bag.has(Items.FLINT) && !bag.has(Items.FEATHER)));
                visitUntil=now+105;
            }
            if(supply!=null){
                w.action="Gathering supplies for the End";w.combat.fight(supply);return true;
            }
        }
        return false;
    }

    boolean starter(boolean helper) {
        if(bot.tickCount<waitUntil)return false;
        int wood=bag.count(ItemTags.LOGS_THAT_BURN)*4+bag.count(ItemTags.PLANKS);
        boolean iron=bag.has(Items.IRON_PICKAXE) || bag.has(Items.DIAMOND_PICKAXE);
        boolean stone=iron || bag.has(Items.STONE_PICKAXE);
        boolean pick=stone || bag.has(ItemTags.PICKAXES);
        if (wood>0 || pick) mark(1,"Wood");
        // In a big group, a ten-log stockpile per runner strips the same
        // forest before most runners have made a single tool.
        int reserve=helper?16:bot.tickCount<1550?40:20;
        if(w.survey.team!=null && w.survey.team.size()>10) {
            boolean extra=bot instanceof Avatar a && a.helper;
            // A shared team spends logs as soon as they're available. Let the
            // leader start with three logs before the other runners consume them.
            boolean pooled=bag.link!=null && bag.link.includes(bot);
            reserve=Math.min(reserve,extra?16:pooled?12:24);
        }
        if(!stocked && !pick && wood<reserve){w.gather(Find.LOG);return false;}
        stocked=true;
        if(!pick && bag.count(ItemTags.STONE_TOOL_MATERIALS)<3) {
            if(!sticks(2) || !planks(3) || !bench() || !planks(3))return false;
            make("Crafting wooden pickaxe",3,P,P,P,null,S,null,null,S,null);return false;
        }
        mark(2,"Wooden pickaxe");
        if(!stone) {
            if(!rock(3) || !sticks(2) || !bench())return false;
            make("Crafting stone pickaxe",3,C,C,C,null,S,null,null,S,null);return false;
        }
        mark(3,"Stone pickaxe");
        return true;
    }

    private boolean outfit() {
        if(!starter(false))return false;
        boolean iron=bag.has(Items.IRON_PICKAXE) || bag.has(Items.DIAMOND_PICKAXE);
        // Long staircases can spend a whole iron pick on common stone.
        // Make a cheap backup before losing the last tool that can mine diamonds.
        if(iron && !bag.has(Items.DIAMOND_PICKAXE) && bag.remaining(Items.IRON_PICKAXE)<105 &&
                bag.remaining(Items.STONE_PICKAXE)<17 && bag.count(ItemTags.STONE_TOOL_MATERIALS)>=3 &&
                (bag.count(Items.STICK)>=4 || bag.has(ItemTags.LOGS_THAT_BURN) || bag.count(ItemTags.PLANKS)>=2) &&
                (bag.has(Items.CRAFTING_TABLE) || table!=null && bot.blockPosition().distSqr(table)<25 ||
                    bag.count(ItemTags.LOGS_THAT_BURN)*4+bag.count(ItemTags.PLANKS)>=6)) {
            if(!sticks(2) || !bench())return false;
            make("Crafting spare stone pickaxe",3,C,C,C,null,S,null,null,S,null);return false;
        }
        if (!bag.has(ItemTags.SWORDS)) {
            if(!rock(2)||!sticks(1)||!bench())return false;
            make("Crafting stone sword",1,C,C,S);return false;
        }
        mark(4,"Stone gear");
        int need=(iron?0:3)+(bucket()?0:3)+(bag.has(Items.FLINT_AND_STEEL)?0:1);
        if (bag.count(Items.IRON_INGOT)<need) {
            if (OreSupply.ironStock(bag)<need) {
                w.gather(Find.IRON);return false;
            }
            mark(5,"Raw iron");
            if (!fire.start(need))return false;
        }
        if (!iron) {
            if(!sticks(2)||!bench())return false;
            make("Crafting iron pickaxe",3,I,I,I,null,S,null,null,S,null);return false;
        }
        mark(6,"Iron pickaxe");
        if (!bucket()) {
            if(!bench())return false;
            make("Crafting bucket",3,I,null,I,null,I,null);return false;
        }
        if (!bag.has(Items.FLINT_AND_STEEL)) {
            if(!bag.has(Items.FLINT)) {
                w.gather(Find.GRAVEL);return false;
            }
            make("Making flint and steel",2,I,null,null,Items.FLINT);return false;
        }
        mark(7,"Portal tools");
        return protection();
    }

    int ironForArmor() {
        if(w.gear.mode==Gear.Mode.MANUAL || armorDone)return 0;
        int desired=bot.getItemBySlot(EquipmentSlot.CHEST).isEmpty()?8:0;
        if(bot.getOffhandItem().isEmpty() && !bag.has(Items.SHIELD))desired++;
        if(w.gear.mode==Gear.Mode.FULL) {
            if(bot.getItemBySlot(EquipmentSlot.LEGS).isEmpty())desired+=7;
            if(bot.getItemBySlot(EquipmentSlot.HEAD).isEmpty())desired+=5;
            if(bot.getItemBySlot(EquipmentSlot.FEET).isEmpty())desired+=4;
        }
        return desired;
    }

    // Reserve portal tools before spending iron. Auto budgets up to 90s looking for
    // materials for the chest and shield. Full keeps gathering for all empty slots.
    boolean protection() {
        var mode=w.gear.mode;
        if(lastMode!=mode) {armorDone=false;armorSearch=0;lastMode=mode;}
        if(armorDone && mode==Gear.Mode.AUTO && OreSupply.ironStock(bag)>=4 &&
           (bot.getItemBySlot(EquipmentSlot.FEET).isEmpty() || bot.getItemBySlot(EquipmentSlot.HEAD).isEmpty() ||
            bot.getItemBySlot(EquipmentSlot.LEGS).isEmpty() || bot.getItemBySlot(EquipmentSlot.CHEST).isEmpty()))armorDone=false;
        if(mode==Gear.Mode.MANUAL || armorDone || bot.isUsingItem())return true;
        w.gear.equip();
        int ingots=bag.count(Items.IRON_INGOT);
        int have=ingots+bag.count(OreSupply::iron);
        int required=ironForArmor();
        boolean gather=mode==Gear.Mode.FULL || armorSearch<1800;
        boolean chest=bot.getItemBySlot(EquipmentSlot.CHEST).isEmpty();
        boolean legs=bot.getItemBySlot(EquipmentSlot.LEGS).isEmpty();
        boolean head=bot.getItemBySlot(EquipmentSlot.HEAD).isEmpty();
        boolean feet=bot.getItemBySlot(EquipmentSlot.FEET).isEmpty();
        boolean shield=bot.getOffhandItem().isEmpty() && !bag.has(Items.SHIELD);
        // Optional armor should not send an equipped runner back up a
        // hundred blocks for planks while there is a portal to finish.
        if(mode==Gear.Mode.AUTO && bot.getY()<40 && !bot.level().canSeeSky(bot.blockPosition().above())) {
            int wood=bag.count(ItemTags.PLANKS)+4*bag.count(ItemTags.LOGS_THAT_BURN);
            int benchCost=bag.has(Items.CRAFTING_TABLE) || table!=null && table.distSqr(bot.blockPosition())<36?0:4;
            if(wood<benchCost) return true;
            if(wood<benchCost+6 && shield && have<8 && !bag.has(Items.SHIELD)){
                shield=false;
                if(!chest && have<4)return true;
            }
            if(ingots==0 && wood==benchCost && !bag.has(ItemTags.COALS))return true;
        }
        if(have<required && gather && (have<8 || !chest) && !(shield && have>=1)) {
            armorSearch++; w.gather(Find.IRON);return false;
        }
        int cost=chest && have>=8?8:shield && have>0?1:
            legs && have>=7?7:head && have>=5?5:feet && have>=4?4:0;
        if(cost==0) {
            if(gather && required>0) {armorSearch++;w.gather(Find.IRON);return false;}
            armorDone=true;return true;
        }
        if(ingots<cost) {
            if(!fire.start(cost))return false;
        }
        if(cost==1 && !planks(6))return false;
        if(!bench())return false;
        switch(cost) {
            case 8 -> make("Crafting iron chestplate",3,I,null,I,I,I,I,I,I,I);
            case 7 -> make("Crafting iron leggings",3,I,I,I,I,null,I,I,null,I);
            case 5 -> make("Crafting iron helmet",3,I,I,I,I,null,I);
            case 4 -> make("Crafting iron boots",3,I,null,I,I,null,I);
            case 1 -> make("Crafting shield",3,P,I,P,P,P,P,null,P,null);
        }
        w.gear.equip();
        return false;
    }


    private boolean bucket() {return bag.has(Items.BUCKET)||bag.has(Items.WATER_BUCKET)||bag.has(Items.LAVA_BUCKET);}
    boolean rock(int count) {
        if (bag.count(ItemTags.STONE_TOOL_MATERIALS)>=count) return true;
        // Plain stone is not a furnace ingredient. A wooden backup turns a
        // Silk Touch team's stored stone into cobblestone through real mining.
        if(!bag.hasYieldPick(Blocks.STONE.defaultBlockState())) {
            if(!sticks(2) || !planks(3) || !bench() || !planks(3))return false;
            make("Crafting a pick for cobblestone",3,P,P,P,null,S,null,null,S,null);
            return false;
        }
        w.gather(Find.STONE);return false;
    }

    boolean prepareDiamondPick() {
        if(bag.hasYieldPick(Blocks.DIAMOND_ORE.defaultBlockState()))return true;
        // An iron pick with Silk Touch can collect diamond ore, but the
        // crafting table needs actual diamonds. Reserve a dedicated pick.
        if(OreSupply.ironStock(bag)<3){w.gather(Find.IRON);return false;}
        if(!fire.start(3) || !sticks(2) || !bench())return false;
        make("Crafting a pick for diamond drops",3,I,I,I,null,S,null,null,S,null);
        return false;
    }
    boolean planks(int count) {
        if (bag.count(ItemTags.PLANKS)>=count) return true;
        if (bag.has(ItemTags.LOGS_THAT_BURN)) make("Crafting planks",1,ItemTags.LOGS_THAT_BURN);
        else w.gather(Find.LOG);
        return false;
    }
    boolean sticks(int count) {
        if(bag.count(Items.STICK)>=count)return true;
        if(planks(2))make("Crafting sticks",1,P,P);
        return false;
    }
    void make(String name,int width,Object... grid) {
        boolean ok=bag.craft(width,grid);
        w.action=ok?name:"Recipe unavailable • "+name;
        if (!ok) AstraPlay.LOG.debug("Recipe could not be assembled: {}",name);
        waitUntil=bot.tickCount+(ok?4:30);
    }

    // Reuse a bench the runner personally placed. A shared or existing table
    // never gets broken just because a runner is about to leave for a mine.
    boolean packBench() {
        checkTableWorld();
        var shared=teamBenches();
        int now=bot.tickCount;
        if(bag.has(Items.CRAFTING_TABLE)){packUntil=0;return true;}
        if(placedTable!=null && now>=packRetry && placedTable.distSqr(bot.blockPosition())<12*12
                && bot.level().isLoaded(placedTable) && bot.level().getBlockState(placedTable).is(Blocks.CRAFTING_TABLE)
                && (shared==null || !shared.shared(bot,placedTable))
                && (w.survey.team==null || bag.count(ItemTags.PLANKS)+bag.count(ItemTags.LOGS_THAT_BURN)*4<4)) {
            if(packUntil==0)packUntil=now+230;
            if(now<packUntil){
                w.action="Packing workbench";
                if(w.hands.mine(placedTable)){
                    if(!bot.level().getBlockState(placedTable).is(Blocks.CRAFTING_TABLE)) {
                        if(placedTable.equals(table))table=null;
                        placedTable=null;packUntil=now+100;w.nav.reset();
                    }
                    return false;
                }
                if(w.travel(placedTable,1.6,false))return false;
            }
            packUntil=0;packRetry=now+260;
        }
        if(packUntil>now && w.collect(item->item.is(Items.CRAFTING_TABLE),7))return false;
        packUntil=0;
        if(planks(4))make("Packing a workbench",2,P,P,P,P);
        return false;
    }

    private TeamBenches teamBenches(){
        Crew crew=w.survey.team;
        return crew!=null && (crew.size()>0 || crew.pending()>0)?crew.benches:null;
    }
    // Miner helpers can call starter() directly without passing through tick().
    private void checkTableWorld(){
        if(tableWorld==bot.level())return;
        tableWorld=bot.level();table=placedTable=null;
        blockedTables.clear();tableMiss=packUntil=packRetry=0;
    }
    private void abandonBench(){
        if(table!=null && teamBenches()!=null)blockedTables.put(table,bot.tickCount+350);
        table=null;tableMiss=0;
    }
    BlockPos station(){return tableWorld==bot.level()?table:null;}
    void useStation(BlockPos other){
        checkTableWorld();
        if(other!=null && table==null && other.distSqr(bot.blockPosition())<=46 &&
                blockedTables.getOrDefault(other,0)<=bot.tickCount)table=other;
    }
    boolean bench() {
        checkTableWorld();
        ServerLevel world=bot.level();
        TeamBenches shared=teamBenches();
        if(table!=null && (!world.isLoaded(table) || !world.getBlockState(table).is(Blocks.CRAFTING_TABLE)
                || (shared==null?table.distSqr(bot.blockPosition())>=13*13:!TeamBenches.nearby(bot.blockPosition(),table)))){
            table=null;tableMiss=0;
        }
        if(table==null && shared!=null){
            blockedTables.entrySet().removeIf(e->e.getValue()<=bot.tickCount);
            var choice=shared.choose(bot,blockedTables.keySet());
            if(choice.waiting()){w.action="Waiting for team workbench";return false;}
            table=choice.table();
        }
        if(table!=null) {
            if(shared!=null)shared.using(bot,table);
            if(Terrain.see(bot,table)!=null) {
                Drive.look(bot,Vec3.atCenterOf(table));tableMiss=0;return true;
            }
            if(++tableMiss<(shared==null?150:90) && w.travel(table,1.6,false)) {
                w.action=shared==null?"Returning to workbench":"Going to team workbench";return false;
            }
            // A blocked table is only blocked for this worker. Other workers
            // can still reach it, and this one can retry a different route.
            abandonBench();
            if(shared!=null){w.nav.reset();return false;}
        }
        if(!bag.has(Items.CRAFTING_TABLE)) {
            if(planks(4))make("Crafting workbench",2,P,P,P,P);
            else if(shared!=null)shared.release(bot);
            return false;
        }
        table=w.hands.station(Items.CRAFTING_TABLE);
        if(table!=null){
            placedTable=table;packUntil=packRetry=0;
            if(shared!=null)shared.placed(bot,table);
        }
        w.action="Placing workbench";
        if(table==null && w.hands.digging==null){
            if(shared!=null)shared.release(bot);
            w.explore();
        }
        return false;
    }
}
