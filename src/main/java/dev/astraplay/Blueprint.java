package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;

/** A single team's plan in local block coordinates. Y=0 is the first layer
 * above the foundation. Doors and the castle gate face the low Z edge. */
final class Blueprint {
    enum Kind { CASTLE, HOUSE, TOWER, WALL, CUSTOM }
    enum Material { ANY, STONE, WOOD }
    final Kind kind;
    final Material material;
    final List<BlockPos> blocks;
    final int width,depth;

    private Blueprint(Kind kind,Material material,int[][] heights) {
        if(material==null)throw new IllegalArgumentException("Missing building material");
        this.kind=kind;this.material=material;
        width=heights.length;depth=heights[0].length;
        var plan=new ArrayList<BlockPos>();
        for(int y=0;y<5;y++)for(int z=0;z<depth;z++)for(int x=0;x<width;x++)
            if(heights[x][z]>y)plan.add(new BlockPos(x,y,z));
        if(plan.isEmpty() || plan.size()>420)throw new IllegalArgumentException("Use 1 to 420 building blocks");
        blocks=List.copyOf(plan);
    }

    static Blueprint of(Kind kind,Material material,int size) {
        if(kind==null || kind==Kind.CUSTOM)throw new IllegalArgumentException("Choose a building pattern");
        int n=size==0?switch(kind){case CASTLE->11;case HOUSE->7;case TOWER->5;default->9;}
                     :Math.clamp(size,5,15);
        int[][] heights=new int[n][kind==Kind.WALL?1:n];
        for(int x=0;x<n;x++)for(int z=0;z<heights[x].length;z++) {
            int dx=Math.min(x,n-1-x),dz=Math.min(z,n-1-z);
            int center=Math.abs(2*x-(n-1));
            heights[x][z]=switch(kind){
                case CASTLE -> castle(dx,dz,n,z,center);
                case WALL -> 3-(dx%2);
                case TOWER -> {
                    if(dx>0 && dz>0)yield stairs(dx,dz,n);
                    if(z==0 && center<=1)yield 0;
                    yield 5-((dx+dz)%2);
                }
                case HOUSE -> {
                    if(z==0 && center<=1)yield 0;
                    if(dz==0)yield 3+Math.min(2,dx);
                    if(dx==0)yield dz==(n-1)/2?1:3;
                    yield stairs(dx,dz,n);
                }
                case CUSTOM -> throw new IllegalArgumentException("Custom plans require boxes");
            };
        }
        return new Blueprint(kind,material,heights);
    }

    private static int stairs(int dx,int dz,int n) {
        // From the central aisle walk to the first step, then into a corner.
        // For long walls add another pair of steps facing the courtyard.
        if(dx==1 && dz<=2)return 3-dz;
        if(n>=11 && dx==4 && dz<=2)return 3-dz;
        if(n>=11 && dz==4 && dx<=2)return 3-dx;
        return 0;
    }

    private static int castle(int dx,int dz,int n,int z,int center) {
        // Four projecting corner towers. Each stairwell opens into the
        // courtyard so builders can reach the battlements and get back out.
        int tower=n<9?2:3;
        if(dx<tower && dz<tower) {
            if(dx==0 || dz==0)return dx+dz==tower-1 || dx+dz==0?5:4;
            if(dx==2 && dz==1)return 4;
            return tower==3?stairs(dx,dz,n):0;
        }
        int inset=tower-2;
        if(dx!=inset && dz!=inset)return 0;
        if(z==inset && center<=(n>=11?2:1))return 0;
        return 3-((Math.max(dx,dz)-tower)%2);
    }

    /** Inclusive cuboids. Resolve intersections first so box order never
     * changes the material count or prevents a later box supporting another. */
    static Blueprint custom(Material material,List<int[]> boxes) {
        if(boxes==null || boxes.isEmpty() || boxes.size()>24)
            throw new IllegalArgumentException("Use 1 to 24 boxes");
        boolean[][][] solid=new boolean[15][15][5];
        int left=15,front=15,right=0,back=0;
        for(var b:boxes) {
            if(b==null || b.length!=6 || b[0]<0 || b[1]<0 || b[2]<0 || b[3]>14 || b[4]>4 || b[5]>14
                    || b[0]>b[3] || b[1]>b[4] || b[2]>b[5])
                throw new IllegalArgumentException("Box outside the 15 × 5 × 15 build area");
            left=Math.min(left,b[0]);right=Math.max(right,b[3]);
            front=Math.min(front,b[2]);back=Math.max(back,b[5]);
            for(int x=b[0];x<=b[3];x++)for(int z=b[2];z<=b[5];z++)for(int y=b[1];y<=b[4];y++)
                solid[x][z][y]=true;
        }
        int[][] heights=new int[right-left+1][back-front+1];
        for(int x=left;x<=right;x++)for(int z=front;z<=back;z++)for(int y=0;y<5;y++) {
            if(!solid[x][z][y])continue;
            if(y>0 && !solid[x][z][y-1])throw new IllegalArgumentException("Unsupported building block");
            heights[x-left][z-front]++;
        }
        return new Blueprint(Kind.CUSTOM,material,heights);
    }

    static Blueprint restore(Kind kind,Material material,List<BlockPos> blocks) {
        if(kind==null || blocks==null || blocks.isEmpty() || blocks.size()>420)
            throw new IllegalArgumentException("Invalid saved building");
        int left=15,front=15,width=0,depth=0;
        for(var p:blocks) {
            if(p==null || p.getX()<0 || p.getX()>14 || p.getZ()<0 || p.getZ()>14 || p.getY()<0 || p.getY()>4)
                throw new IllegalArgumentException("Saved block outside the build area");
            left=Math.min(left,p.getX());front=Math.min(front,p.getZ());
            width=Math.max(width,p.getX()+1);depth=Math.max(depth,p.getZ()+1);
        }
        if(left!=0 || front!=0)throw new IllegalArgumentException("Invalid saved building origin");
        int[][] heights=new int[width][depth];
        for(var p:blocks) {
            if(heights[p.getX()][p.getZ()]!=p.getY())
                throw new IllegalArgumentException("Duplicate or unsupported saved block");
            heights[p.getX()][p.getZ()]++;
        }
        var plan=new Blueprint(kind,material,heights);
        if(!plan.blocks.equals(blocks))throw new IllegalArgumentException("Invalid saved layer order");
        return plan;
    }

    // Only resolve complete, unambiguous requests locally. Leave any extra
    // design details for the optional planner rather than silently losing them.
    private static final Pattern BUILD=Pattern.compile(
        "(?:(?:please|pls|plz),? )?(?:(?:can|could|would) you )?(?:please )?"+
        "(?:(?:all(?: bots| of you)?|everyone|everybody|bots|you all),? )?"+
        "(?:(?:work together|team up) (?:to |and )?)?"+
        "(?:build|make|construct|put up)(?: me| us)? (?:a |an |the )?"+
        "(?:(small|little|mini|medium|big|large) )?(?:(stone|cobblestone|wood|wooden) )?"+
        "(castle|house|tower|wall)(?: for me| for us)?"+
        "(?: together| as a team| and (?:all )?work together on it)?(?:,? (?:please|pls|plz|thanks))?[.!?]*");

    static Blueprint parse(String text) {
        if(text==null || text.length()>256 || text.codePoints().anyMatch(Character::isISOControl))return null;
        var match=BUILD.matcher(text.strip().toLowerCase(Locale.ROOT).replaceAll(" +"," "));
        if(!match.matches())return null;
        Kind kind=Kind.valueOf(match.group(3).toUpperCase(Locale.ROOT));
        Material material=switch(match.group(2)){
            case null -> Material.ANY;
            case "wood","wooden" -> Material.WOOD;
            default -> Material.STONE;
        };
        int size=switch(match.group(1)){
            case null -> 0;
            case "medium" -> 0;
            case "small","little","mini" -> kind==Kind.CASTLE?9:5;
            default -> kind==Kind.HOUSE?11:kind==Kind.TOWER?9:15;
        };
        return of(kind,material,size);
    }
}
