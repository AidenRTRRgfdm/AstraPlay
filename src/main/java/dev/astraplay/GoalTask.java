package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** One temporary order for the selected leader. The normal mode and the crew's
 * jobs stay intact. Only gameplay ticks count against the time limit. */
final class GoalTask {
    private final GoalPrompt goal;
    private final Runner skills;
    private final ServerLevel level;
    private final BlockPos destination;
    private final int start;
    private int remaining;
    private boolean failed;
    boolean failed(){return failed;}
    private String failure(String reason){failed=true;return reason;}

    static List<String> examples(Session s) {
        var choices=new ArrayList<>(List.of("status","clear","rush","counter","flank","balanced","retreat"));
        if(s!=null && s.runner!=null)choices.addAll(List.of("progress","beat the game","stock_wood","forage","scout","defend"));
        if(s==null || s.team!=null) {
            choices.addAll(List.of("build me a castle","build a wooden tower","build a stone wall","build a house","get 8 logs","mine 3 iron","mine 16 stone","mine 2 diamonds",
                "find food","explore north","explore south","explore east","explore west","go to 100 64 -30","protect me"));
            if(s==null || !s.self)choices.add("follow me");
        }
        if(s!=null && s.pilot!=null)choices.add("ai ");
        return choices;
    }

    static String problem(Session s,GoalPrompt g) {
        if(g.kind()==GoalPrompt.Kind.FOLLOW && s.self)return "You already control this character. Try explore north.";
        if(g.kind()==GoalPrompt.Kind.FOLLOW || g.kind()==GoalPrompt.Kind.DEFEND) {
            if(s.owner.level()!=s.a.level())return "Your bot must be in your dimension.";
        }
        if(g.kind()==GoalPrompt.Kind.GO) {
            var p=new BlockPos(g.x(),g.y(),g.z());
            var world=s.a.level();
            if(!world.isInWorldBounds(p) || !world.getWorldBorder().isWithinBounds(p))
                return "That destination is outside this world.";
            if(s.mode!=Session.Mode.RUN && !s.self && !p.closerThan(s.owner.blockPosition(),126))
                return "Choose a destination within 125 blocks of you in this mode.";
        }
        var bag=s.first.bag;
        return switch(g.kind()) {
            case IRON -> bag.find(i->i.is(ItemTags.PICKAXES) && i.isCorrectToolForDrops(Blocks.IRON_ORE.defaultBlockState()))<0
                ?"Give the leader a stone pickaxe or better to mine iron.":null;
            case DIAMONDS -> !bag.hasYieldPick(Blocks.DIAMOND_ORE.defaultBlockState())
                ?"Give the leader an iron pickaxe or better without Silk Touch.":null;
            case STONE -> !bag.hasYieldPick(Blocks.STONE.defaultBlockState())
                ?"Give the leader a pickaxe without Silk Touch to collect cobblestone.":null;
            default -> null;
        };
    }

    GoalTask(Session s,GoalPrompt g) {
        goal=g;
        level=s.a.level();
        skills=s.runner!=null?s.runner:new Runner(s.first);
        destination=g.kind()==GoalPrompt.Kind.GO?new BlockPos(g.x(),g.y(),g.z()):null;
        remaining=g.amount()>0 || destination!=null?2400:600;
        start=count();
        if(g.heading()>=0)s.first.setCourse(g.heading());
    }

    private int count() {
        var bag=skills.bag;
        return switch(goal.kind()) {
            case WOOD -> bag.count(ItemTags.LOGS_THAT_BURN);
            case FOOD -> bag.count(Bag::edible);
            case IRON -> OreSupply.ironStock(bag);
            case STONE -> bag.count(ItemTags.STONE_TOOL_MATERIALS);
            case DIAMONDS -> bag.count(Items.DIAMOND);
            default -> 0;
        };
    }
    String label() {
        if(destination!=null)return "Go to "+destination.toShortString();
        if(goal.kind()==GoalPrompt.Kind.SCOUT)return "Explore"+(goal.heading()<0?"":" "+
            List.of("south","southeast","east","northeast","north","northwest","west","southwest").get(goal.heading()));
        String item=goal.kind()==GoalPrompt.Kind.WOOD?"logs":goal.kind().name().toLowerCase(Locale.ROOT);
        return goal.amount()==0?item:item+" "+Math.max(0,count()-start)+"/"+goal.amount();
    }

    // A non-null result ends this goal and returns control to the session.
    String tick(Session s) {
        Worker w=s.first;
        if(s.a.level()!=level || (goal.kind()==GoalPrompt.Kind.DEFEND || goal.kind()==GoalPrompt.Kind.FOLLOW)
                && s.owner.level()!=level)return failure("Goal stopped • dimension changed");
        if(goal.amount()>0 && count()-start>=goal.amount())return "Collected • "+label();
        if(destination!=null && s.a.position().distanceToSqr(Vec3.atBottomCenterOf(destination))<=1.5)
            return "Arrived • "+destination.toShortString();
        if(remaining--<=0)return destination!=null || goal.amount()>0?failure("Timed out • "+label()):"Finished • "+label();
        if(s.mode!=Session.Mode.RUN && !s.self && s.a.distanceToSqr(s.owner)>126*126)
            return failure("Goal stopped • returning to you");
        if(s.runner!=null && (skills.fire.busy() || skills.trip.casting())) {
            skills.tick();
            return null;
        }
        w.begin();
        if(w.escapeHazard() || skills.trip.escapeLava() || skills.trip.dodge())return null;
        if(goal.kind()==GoalPrompt.Kind.DEFEND && s.guardOwner())return null;
        if(skills.defend(goal.kind()==GoalPrompt.Kind.DEFEND?15:8))return null;
        if(w.bag.eat()){w.action="Eating";return null;}
        if(w.recovery.check(null,goal.amount()>0))return null;
        switch(goal.kind()) {
            case GO -> {w.action=label();w.travel(destination,1,false);}
            case WOOD -> w.gather(Survey.Find.LOG);
            case IRON -> w.gather(Survey.Find.IRON);
            case STONE -> w.gather(Survey.Find.STONE);
            case DIAMONDS -> w.gather(Survey.Find.DIAMOND);
            case FOOD -> skills.forage(true);
            case SCOUT -> {w.action=label();w.explore();}
            case FOLLOW,DEFEND -> {
                if(!s.self && s.a.distanceToSqr(s.owner)>8){
                    w.action="Following";w.travel(s.owner.blockPosition(),2,false);
                } else w.action=goal.kind()==GoalPrompt.Kind.DEFEND?"Guarding":"Standing by";
            }
            default -> throw new IllegalStateException("Unexpected leader goal");
        }
        return null;
    }
}
