package dev.astraplay;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** One local instruction. Match the entire request so a negation, second task
 * or unknown qualifier never silently turns into a different action. */
record GoalPrompt(Kind kind,int amount,int heading,int x,int y,int z,List<Formation.Offset> offsets) {
    GoalPrompt(Kind kind,int amount,int heading,int x,int y,int z){this(kind,amount,heading,x,y,z,List.of());}
    GoalPrompt {offsets=List.copyOf(offsets);}
    enum Kind { PROGRESS, SCOUT, WOOD, FOOD, DEFEND, IRON, STONE, DIAMONDS, GO, FOLLOW, FORMATION,
        BALANCED, RUSH, COUNTER, FLANK, RETREAT, CLEAR, STATUS }

    private static final Pattern GO=Pattern.compile(
        "(?:go|goto|walk|move|travel|head|run|come)(?: to)? ([+-]?\\d{1,8}),? ([+-]?\\d{1,4}),? ([+-]?\\d{1,8})");
    private static final Pattern SCOUT=Pattern.compile(
        "(?:explore|scout|go|walk|head|move|travel|run)(?: to(?: the)?| towards?(?: the)?)? "+
        "(north[ -]?east|north[ -]?west|south[ -]?east|south[ -]?west|north|south|east|west|ne|nw|se|sw|n|s|e|w)");
    private static final Pattern GATHER=Pattern.compile(
        "(?:(?:go )?(get|fetch|bring|collect|gather|find|mine|dig up|stock(?: up on)?|chop(?: down)?|cut down|look for|hunt for)(?: me| us)? )?"+
        "(?:(\\d{1,2}|a|an|one|two|three|four|five|six|seven|eight|nine|ten|some|more) )?"+
        "(?:pieces? of |blocks? of )?([a-z]+(?: [a-z]+)?)");
    private static final List<String> NUMBERS=List.of("zero","one","two","three","four","five","six","seven","eight","nine","ten");

    static GoalPrompt parse(String text){
        if(text==null || text.length()>256 || text.indexOf('\n')>=0 || text.indexOf('\r')>=0)return null;
        String s=text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ")
            .replaceFirst("[.?!]+$","")
            .replaceFirst("^(?:(?:please|pls|plz),? )?(?:(?:can|could|would) you )?(?:(?:please|pls|plz) )?","")
            .replaceFirst(",? (?:please|pls|plz|thanks)$","");
        Kind simple=switch(s){
            case "progress","continue","continue speedrun","continue the speedrun","speedrun","speed run",
                "beat minecraft","beat the game","finish the game","kill the dragon","defeat the ender dragon" -> Kind.PROGRESS;
            case "explore","scout","look around","roam","explore around","scout ahead" -> Kind.SCOUT;
            case "guard","defend","protect","defend me","guard me","protect me","keep me safe" -> Kind.DEFEND;
            case "follow","follow me","come here","come to me","stay with me" -> Kind.FOLLOW;
            case "balanced","balanced stance" -> Kind.BALANCED;
            case "rush","rush them","be aggressive" -> Kind.RUSH;
            case "counter","counterattack" -> Kind.COUNTER;
            case "flank","flank them" -> Kind.FLANK;
            case "retreat","back off","fall back" -> Kind.RETREAT;
            case "clear","clear goal","cancel","cancel goal","reset goal" -> Kind.CLEAR;
            case "status","current goal","what is your goal" -> Kind.STATUS;
            default -> null;
        };
        if(simple!=null)return new GoalPrompt(simple,0,-1,0,0,0);
        var go=GO.matcher(s.replaceAll(" ?, ?",", "));
        if(go.matches()){
            int x=Integer.parseInt(go.group(1)),y=Integer.parseInt(go.group(2)),z=Integer.parseInt(go.group(3));
            if(Math.abs(x)>=30_000_000 || Math.abs(z)>=30_000_000 || y< -2032 || y>2031)return null;
            return new GoalPrompt(Kind.GO,0,-1,x,y,z);
        }
        var scout=SCOUT.matcher(s);
        if(scout.matches()){
            int heading=switch(scout.group(1).replace("-","").replace(" ","")){
                case "s","south" -> 0; case "se","southeast" -> 1;
                case "e","east" -> 2; case "ne","northeast" -> 3;
                case "n","north" -> 4; case "nw","northwest" -> 5;
                case "w","west" -> 6; case "sw","southwest" -> 7;
                default -> throw new IllegalStateException();
            };
            return new GoalPrompt(Kind.SCOUT,0,heading,0,0,0);
        }
        if(s.equals("stock_wood"))s="wood";
        if(s.equals("forage"))s="food";
        var gather=GATHER.matcher(s);
        if(!gather.matches())return null;
        Kind kind=switch(gather.group(3)){
            case "wood","log","logs","tree","trees" -> Kind.WOOD;
            case "food" -> Kind.FOOD;
            case "iron","raw iron","iron ore","iron ores" -> Kind.IRON;
            case "stone","cobble","cobblestone" -> Kind.STONE;
            case "diamond","diamonds","diamond ore","diamond ores" -> Kind.DIAMONDS;
            default -> null;
        };
        if(kind==null)return null;
        String verb=gather.group(1);
        if(("chop".equals(verb)||"chop down".equals(verb)||"cut down".equals(verb)) && kind!=Kind.WOOD)return null;
        if(("mine".equals(verb)||"dig up".equals(verb)) && kind==Kind.FOOD)return null;
        String count=gather.group(2);
        int amount=kind==Kind.STONE?16:kind==Kind.FOOD?4:3;
        if(count!=null)amount=switch(count){
            case "some","more" -> amount;
            case "a","an" -> 1;
            default -> Character.isDigit(count.charAt(0))?Integer.parseInt(count):NUMBERS.indexOf(count);
        };
        return amount<1 || amount>64?null:new GoalPrompt(kind,amount,-1,0,0,0);
    }
}
