package dev.astraplay;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.EquipmentSlot;

/** Runs against Minecraft using Fabric GameTest in an isolated world. */
public class SmokeTest {
    @GameTest(maxTicks=40,skyAccess=true)
    public void selectors(GameTestHelper h) {
        var world=h.getLevel();
        var server=world.getServer();
        var start=Vec3.atBottomCenterOf(pad(h));
        var anchor=new Avatar(world,"Anchor",start,false);
        var near=new Avatar(world,"NearBot",start.add(2,0,0),false);
        var far=new Avatar(world,"FarBot",start.add(4,0,0),false);
        anchor.join();near.join();far.join();
        try {
            // Scope the commands to this test so concurrent GameTests can have their own bots.
            near.addTag("ap_test");
            far.addTag("ap_test");
            var src=server.createCommandSourceStack().withLevel(world).withEntity(anchor).withPosition(start);
            java.util.function.Consumer<String> run=cmd->server.getCommands().performPrefixedCommand(src,cmd);
            run.accept("effect give @a[tag=ap_test,sort=nearest,limit=1] minecraft:speed 60 0 true");
            var speed=net.minecraft.world.effect.MobEffects.SPEED;
            if(!near.hasEffect(speed) || far.hasEffect(speed) || anchor.hasEffect(speed))h.fail("Nearest tagged @a");
            run.accept("give @a[tag=ap_test,distance=..3] minecraft:emerald 1");
            if(near.getInventory().countItem(Items.EMERALD)!=1 || far.getInventory().countItem(Items.EMERALD)!=0)
                h.fail("Distance filter or duplicate player");
            run.accept("give @p[tag=ap_test] minecraft:diamond 1");
            if(near.getInventory().countItem(Items.DIAMOND)!=0 || far.getInventory().countItem(Items.DIAMOND)!=0)
                h.fail("Global @p changed");
            run.accept("tp @a[tag=astraplay,tag=ap_test] @s");
            if(!near.position().equals(start) || !far.position().equals(start))h.fail("Tagged @a teleport");
            far.retire();
            run.accept("execute as @a[tag=ap_test] run give @s minecraft:flint 1");
            if(near.getInventory().countItem(Items.FLINT)!=1 || far.getInventory().countItem(Items.FLINT)!=0)
                h.fail("Stopped bot or duplicate target");
        } finally {
            anchor.retire();near.retire();far.retire();
        }
        h.succeed();
    }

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

    // GameTest's mock server player always reports Creative. Use Survival players
    // with packet sinks so this test never adds accounts to the online player list.
    private static ServerPlayer huntRunner(ServerLevel world,String name,Vec3 pos) {
        var profile=new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(),name);
        var player=new ServerPlayer(world.getServer(),world,profile,net.minecraft.server.level.ClientInformation.createDefault());
        new net.minecraft.server.network.ServerGamePacketListenerImpl(world.getServer(),
                new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND),
                player,net.minecraft.server.network.CommonListenerCookie.createInitial(profile,false)) {
            @Override public boolean hasClientLoaded(){return true;}
            @Override public void send(net.minecraft.network.protocol.Packet<?> packet,io.netty.channel.ChannelFutureListener listener){}
        };
        player.gameMode.changeGameModeForPlayer(net.minecraft.world.level.GameType.SURVIVAL);
        player.snapTo(pos,0,0);
        player.setOnGround(true);
        return player;
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void teamManhunt(GameTestHelper h) {
        var world=h.getLevel();
        var start=Vec3.atBottomCenterOf(pad(h,28).offset(3,0,3));
        var host=huntRunner(world,"HuntHost",start);
        var one=huntRunner(world,"RunnerOne",start.add(-1,0,0));
        var two=huntRunner(world,"RunnerTwo",start.add(1,0,0));
        var runners=java.util.List.of(host,one,two);
        try(var game=Session.start(81,host,Session.Mode.MANHUNT,false,false,null)) {
            var hunt=game.hunt;
            hunt.create(6,false,java.util.List.of(one,two));
            var bots=hunt.bots();
            if(bots.size()!=6 || hunt.ready())h.fail("Hunters should wait for a runner");
            var origin=two.position();
            two.snapTo(origin.add(1.97,0,0),0,0);
            if(hunt.ready())h.fail("Released below two blocks");
            two.snapTo(origin.add(2,0,0),0,0);
            if(!hunt.ready())h.fail("Second guest did not start the hunt");
            for(var runner:runners)if(bots.stream().filter(b->hunt.targetOf(b)==runner).count()!=2)
                h.fail("Expected two hunters for "+runner.getPlainTextName());
            for(var runner:runners) {
                var hunter=bots.stream().filter(b->hunt.targetOf(b)==runner).findFirst().orElseThrow();
                if(!hunt.attacks(hunter,runner) || !hunt.knockout(runner,hunter) || runner.getHealth()!=2 ||
                        hunt.running(runner) || hunt.attacks(hunter,runner))h.fail("Invalid runner knockout");
                if(runner==two)break;
                if(!hunt.outcome().isEmpty() || !hunt.ready())h.fail("Hunt ended before the last runner");
                int expected=runner==host?3:6;
                if(bots.stream().filter(b->hunt.targetOf(b)==two).count()!=expected ||
                        bots.stream().anyMatch(b->!hunt.running(hunt.targetOf(b))))
                    h.fail("Hunters did not switch to the remaining runners");
            }
            if(!hunt.outcome().contains("Hunters win"))h.fail("No outcome after all three knockouts");
        } finally {
            for(var runner:runners)runner.getTextFilter().leave();
        }
        h.succeed();
    }

    @GameTest(maxTicks=40,skyAccess=true)
    public void sharedHunterInventory(GameTestHelper h) {
        var world=h.getLevel();
        var start=Vec3.atBottomCenterOf(pad(h,41).offset(3,0,3));
        var host=huntRunner(world,"PackHost",start);
        host.getInventory().setItem(9,new ItemStack(Items.ARROW,17));
        try(var game=Session.start(82,host,Session.Mode.MANHUNT,false,false,null)) {
            var hunt=game.hunt;
            hunt.create(3,false,java.util.List.of());
            var captain=game.a;
            var second=hunt.bots().get(1);
            var third=hunt.bots().get(2);
            captain.getInventory().setItem(0,new ItemStack(Items.BOW));
            captain.getInventory().setItem(9,new ItemStack(Items.ARROW));
            second.getInventory().setItem(10,new ItemStack(Items.ARROW,2));
            second.setItemSlot(EquipmentSlot.HEAD,new ItemStack(Items.IRON_HELMET));
            third.setItemSlot(EquipmentSlot.OFFHAND,new ItemStack(Items.SHIELD));
            third.getInventory().setItem(11,new ItemStack(Items.OAK_PLANKS,2));
            game.supplies.set(SupplyLink.Mode.FULL);
            game.armor(Gear.Mode.MANUAL,third);
            var bag=game.first.bag;
            if(bag.count(Items.ARROW)!=3 || bag.count(Items.OAK_PLANKS)!=2 || !bag.equip(Items.BOW))
                h.fail("Merged pack double counted or included the host");
            var ammo=second.getProjectile(second.getInventory().getItem(0));
            if(!ammo.is(Items.ARROW))h.fail("Helper could not use shared arrows");
            ammo.shrink(1);
            if(bag.count(Items.ARROW)!=2 || !bag.craft(1,Items.OAK_PLANKS,Items.OAK_PLANKS) ||
                    bag.craft(1,Items.OAK_PLANKS,Items.OAK_PLANKS) || bag.count(Items.STICK)!=4)
                h.fail("Shared ammunition or recipe spent more than once");

            // Advance just the hunt clock while the runners stand still.
            captain.kill(world);
            hunt.ready();
            if(game.a==captain || hunt.bots().size()!=2 || !captain.getInventory().isEmpty() ||
                    game.first.bag.count(Items.ARROW)!=2)h.fail("Captain death lost or duplicated the pack");
            for(int tick=1;tick<100;tick++)hunt.ready();
            if(hunt.bots().size()!=2)h.fail("Hunter respawned before the camp timer");
            hunt.ready();
            if(hunt.started || hunt.bots().size()!=3 || hunt.bots().stream().noneMatch(b->
                    b!=captain && b.getUUID().equals(captain.getUUID())))h.fail("Hunter did not return to camp");
            for(var bot:hunt.bots()) {
                if(bot.getInventory().countItem(Items.ARROW)!=2 || bot.getInventory().countItem(Items.STICK)!=4 ||
                        !bot.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) ||
                        !bot.getOffhandItem().is(Items.SHIELD) || hunt.gear(bot).mode!=Gear.Mode.MANUAL)
                    h.fail("Respawn did not preserve the shared pack and gear settings");
            }
            game.supplies.set(SupplyLink.Mode.OFF);
            for(var bot:hunt.bots())if(bot!=game.a && !bot.getInventory().isEmpty())
                h.fail("Unlink duplicated a helper inventory");
            var keep=game.a.getInventory();
            if(keep.countItem(Items.ARROW)!=2 || keep.countItem(Items.STICK)!=4 || keep.countItem(Items.BOW)!=1 ||
                    !game.a.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET) ||
                    !game.a.getOffhandItem().is(Items.SHIELD) || host.getInventory().countItem(Items.ARROW)!=17)
                h.fail("Unlink lost gear or changed the runner's arrows");
            keep.clearContent();
        } finally {
            host.getTextFilter().leave();
        }
        h.succeed();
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
