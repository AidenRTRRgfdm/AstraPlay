package dev.astraplay;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EquipmentSlot;

/** Runs against Minecraft using Fabric GameTest in an isolated world. */
public class SmokeTest {
    @GameTest(maxTicks=95,skyAccess=true)
    public void walk(GameTestHelper test) {
        ServerLevel w = test.getLevel();
        BlockPos start = test.absolutePos(new BlockPos(2,2,1));
        for(int x=-1; x<=2; x++) for(int z=-1; z<=5; z++) w.setBlockAndUpdate(start.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        Avatar bot = new Avatar(w,"AstraBot",Vec3.atBottomCenterOf(start),false);
        bot.join();
        test.onEachTick(()->{
            bot.idle();
            if (bot.getZ()<start.getZ()+4) bot.steer(new Vec3(0,0,1),1,true,false);
        });
        test.runAfterDelay(50,()->{
            System.out.println("FINAL walk delta "+bot.position().subtract(Vec3.atBottomCenterOf(start)));
            bot.retire();
            if(bot.getZ()<start.getZ()+3.5 || Math.abs(bot.getY()-start.getY())>0.1) test.fail("Unable to walk");
            test.succeed();
        });
    }

    private static BlockPos pad(GameTestHelper h) {return pad(h,3);}
    private static BlockPos pad(GameTestHelper h,int height) {
        BlockPos p=h.absolutePos(new BlockPos(1,height,1));
        for(int x=-1;x<=6;x++) for(int z=-1;z<=6;z++) h.getLevel().setBlockAndUpdate(p.offset(x,-1,z),Blocks.STONE.defaultBlockState());
        return p;
    }
    @GameTest(maxTicks=250,skyAccess=true)
    public void path(GameTestHelper h) {
        ServerLevel w=h.getLevel();
        BlockPos start=pad(h);
        for (int z=-1;z<=3;z++) for(int dy=0;dy<3;dy++) w.setBlockAndUpdate(start.offset(2,dy,z),Blocks.STONE.defaultBlockState());
        for (int z=-1;z<=6;z++) w.setBlockAndUpdate(start.offset(4,0,z),Blocks.STONE.defaultBlockState());
        Avatar a=new Avatar(w,"Walker",Vec3.atBottomCenterOf(start),false);
        a.join();
        Navigator n=new Navigator(a);
        BlockPos dest=start.offset(5,0,0);
        h.onEachTick(()->{
            if(a.isRemoved())return;
            a.idle();n.go(dest,0.35);

            if(a.position().distanceTo(Vec3.atBottomCenterOf(dest))<0.62 && a.onGround()) {
                System.out.println("PATH OK "+a.tickCount);
                a.retire(); h.succeed();
            }
        });
    }
    @GameTest(maxTicks=450, skyAccess=true)
    public void gear(GameTestHelper h){
        var p=pad(h); var a=new Avatar(h.getLevel(),"Armorer",Vec3.atBottomCenterOf(p.offset(2,0,2)),false);
        a.join();
        var r=new Runner(new Worker(a));
        r.w.gear.mode=Gear.Mode.FULL;
        for(var i:java.util.List.of(Items.IRON_PICKAXE,Items.STONE_SWORD,Items.BUCKET,Items.FLINT_AND_STEEL,Items.CRAFTING_TABLE))
            r.bag.give(new ItemStack(i));
        r.bag.give(new ItemStack(Items.IRON_INGOT,25));
        r.bag.give(new ItemStack(Items.OAK_PLANKS,6));
        boolean[] done={false};
        h.onEachTick(()->{
            if(a.isRemoved())return;
            if(!done[0])r.tick();
            else r.w.begin();

            if(!done[0] && a.getArmorValue()==15 && a.getOffhandItem().is(Items.SHIELD)) {
                if(r.bag.has(Items.IRON_INGOT) || r.bag.has(Items.OAK_PLANKS) || !a.getItemBySlot(EquipmentSlot.CHEST).is(Items.IRON_CHESTPLATE))h.fail("Incorrect crafting inputs");
                done[0]=true;
                for(int j=0;j<36;j++)if(a.getInventory().getItem(j).isEmpty())a.getInventory().setItem(j,new ItemStack(Items.DIRT,64));
                a.getInventory().setItem(34,new ItemStack(Items.DIAMOND_HELMET));
                a.getInventory().setItem(35,new ItemStack(Items.LEATHER_BOOTS));
                r.w.gear.mode=Gear.Mode.MANUAL;
                r.w.gear.equip();
                if(!a.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET))h.fail("Manual changed head");
                r.w.gear.mode=Gear.Mode.AUTO;
            }
            if(done[0] && a.getItemBySlot(EquipmentSlot.HEAD).is(Items.DIAMOND_HELMET)) {
                if(!a.getInventory().getItem(34).is(Items.IRON_HELMET) || r.bag.count(Items.IRON_HELMET)!=1 ||
                !a.getItemBySlot(EquipmentSlot.FEET).is(Items.IRON_BOOTS) || !a.getInventory().getItem(35).is(Items.LEATHER_BOOTS))
                    h.fail("Item missing or downgraded");
                System.out.println("ARMOR PASS four recipes and shield, full pack swap, manual and upgrade. ticks="+a.tickCount);
                a.getInventory().clearContent();a.retire();h.succeed();
            }
        });
    }

    @GameTest(maxTicks=100,skyAccess=true)
    public void sharedBench(GameTestHelper h) {
        // Keep the team's workbench search above the gear and furnace fixtures.
        var level=h.getLevel();
        var camp=pad(h,15).offset(3,0,3);
        var host=new Avatar(level,"BenchHost",Vec3.atBottomCenterOf(camp.north(3)),false);
        host.join();
        var game=Session.start(7,host,Session.Mode.RUN,false,false,null);
        game.team.resize(4,Crew.Job.SPEEDRUNNER);
        var actors=game.actors();
        BlockPos[] spots={camp,camp.west(2),camp.east(2),camp.north(2),camp.south(2)};
        for(int i=0;i<actors.size();i++){
            var bot=actors.get(i);
            bot.snapTo(Vec3.atBottomCenterOf(spots[i]),0,0);
            bot.connection.resetPosition();
            // Each runner has enough to independently build a table and a pick.
            var inv=bot.getInventory();
            inv.setItem(0,new ItemStack(Items.OAK_PLANKS,40));
            inv.setItem(1,new ItemStack(Items.STICK,4));
            inv.setItem(2,new ItemStack(Items.COBBLESTONE,5));
        }
        h.onEachTick(()->{
            if(host.isRemoved())return;
            boolean live=game.tick();
            long picks=actors.stream().filter(a->a.getInventory().countItem(Items.STONE_PICKAXE)==1).count();
            if(live && actors.size()==5 && picks<5 && h.getTick()<80)return;
            int tables=0;
            for(var pos:BlockPos.betweenClosed(camp.offset(-4,-1,-4),camp.offset(4,2,4))){
                if(!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE))continue;
                tables++;
                level.setBlockAndUpdate(pos.immutable(),Blocks.AIR.defaultBlockState());
            }
            int spare=actors.stream().mapToInt(a->a.getInventory().countItem(Items.CRAFTING_TABLE)).sum();
            int planks=actors.stream().mapToInt(a->a.getInventory().countItem(Items.OAK_PLANKS)).sum();
            actors.forEach(a->a.getInventory().clearContent());
            game.close();host.retire();
            String result="picks="+picks+" tables="+tables+" spare="+spare+" planks="+planks;
            if(!live || picks!=5 || tables!=1 || spare!=0 || planks!=5*40-4)h.fail("Shared workbench "+result);
            System.out.println("TEAMWORK PASS "+result);
            h.succeed();
        });
    }

    @GameTest(maxTicks=1200,skyAccess=true)
    public void twin(GameTestHelper h) {
        var p=pad(h);
        Avatar bot=new Avatar(h.getLevel(),"Twin",Vec3.atBottomCenterOf(p.offset(2,0,2)),false);
        bot.join();Runner r=new Runner(new Worker(bot));
        for(var i:java.util.List.of(Items.STONE_PICKAXE,Items.STONE_SWORD,Items.CRAFTING_TABLE,Items.FLINT))
            r.bag.give(new ItemStack(i));
        r.bag.give(new ItemStack(Items.COBBLESTONE,16));
        r.bag.give(new ItemStack(Items.OAK_PLANKS,6));
        r.bag.give(new ItemStack(Items.COAL,2));
        r.bag.give(new ItemStack(Items.RAW_IRON,7));
        int[] concurrent={0};
        h.onEachTick(()->{
            if(bot.isRemoved())return;
            r.tick();
            int lit=0;int ores=0;
            for(var q:r.fire.stations)if(q!=null && h.getLevel().getBlockState(q).is(Blocks.FURNACE)){
               if(h.getLevel().getBlockState(q).getValue(net.minecraft.world.level.block.FurnaceBlock.LIT))lit++;
               var tile=(net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)h.getLevel().getBlockEntity(q);
               ores+=tile.getItem(0).getCount();
            }
            if(lit==2 && ores==7)concurrent[0]++;

            if(r.best>=7){
                if(r.fire.parallel<1 || concurrent[0]<80 || r.fire.sideWork<1 || bot.tickCount>900 ||
                    !r.bag.has(Items.FLINT_AND_STEEL) || !r.bag.has(Items.BUCKET) || !r.bag.has(Items.IRON_PICKAXE) ||
                    r.bag.has(Items.IRON_INGOT) || r.bag.has(Items.RAW_IRON) || r.bag.has(Items.COAL) || r.bag.has(Items.COBBLESTONE))h.fail("incomplete parallel batch");
                System.out.println("TWIN PASS 7 raw to portal tools in "+bot.tickCount+" ticks with two real furnaces and "+r.fire.sideWork+" side tasks");
                bot.retire();h.succeed();
            }
        });
    }
}
