package dev.astraplay;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import net.minecraft.core.BlockPos;

/** A single team's plan in local block coordinates. Y=0 is the first layer
 * above the foundation. Doors and the castle gate face the low Z edge. */
final class Blueprint {
    // Local workspace for one site. Geometry, world loading and reach determine
    // feasibility. There is no second quota on the volume of a valid shape.
    static final int MAX_SIDE=64, MAX_HEIGHT=Integer.SIZE, MAX_BLOCKS=MAX_SIDE*MAX_SIDE*MAX_HEIGHT;
    enum Kind { CASTLE, HOUSE, TOWER, WALL, PLATFORM, CUSTOM }
    enum Material { ANY, STONE, WOOD }
    final Kind kind;
    final Material material;
    final List<BlockPos> blocks;
    private final byte[] columns;
    byte[] columns(){return columns.clone();}
    final int width,depth,height;

    // Retain a byte per column while a plan is queued. Only the active site
    // needs the block index. Index entries are in stable y,z,x placement order.
    private final class Layers extends AbstractList<BlockPos> {
        private final int[] ends=new int[height];
        private final short[][] byLayer=new short[height][];
        Layers(){
            for(byte h:columns)if(h>0)ends[h-1]++;
            for(int i=height-2;i>=0;i--)ends[i]+=ends[i+1];
            for(int i=1;i<height;i++)ends[i]+=ends[i-1];
        }
        @Override public int size(){return ends[height-1];}
        @Override public BlockPos get(int i) {
            java.util.Objects.checkIndex(i,size());
            int y=Arrays.binarySearch(ends,i+1);
            if(y<0)y=-y-1;
            int start=y==0?0:ends[y-1];
            if(byLayer[y]==null){
                // A layer contains at most one entry per column. Indexing
                // the first layer never expands the rest of a tall design.
                short[] positions=new short[ends[y]-start];
                int n=0;
                for(int j=0;j<columns.length;j++)if(columns[j]>y)positions[n++]=(short)j;
                byLayer[y]=positions;
            }
            int col=byLayer[y][i-start];
            return new BlockPos(col%width,y,col/width);
        }
    }

    private Blueprint(Kind kind,Material material,int[][] heights) {
        if(kind==null || material==null || heights==null || heights.length==0 || heights[0]==null)
            throw new IllegalArgumentException("Missing building data");
        this.kind=kind;this.material=material;
        width=heights.length;depth=heights[0].length;
        if(width>MAX_SIDE || depth<1 || depth>MAX_SIDE)throw new IllegalArgumentException("Invalid plot size");
        columns=new byte[width*depth];
        int high=0;
        for(int x=0;x<width;x++){
            if(heights[x]==null || heights[x].length!=depth)throw new IllegalArgumentException("Uneven plot");
            for(int z=0;z<depth;z++){
                int h=heights[x][z];
                if(h<0 || h>MAX_HEIGHT)throw new IllegalArgumentException("Invalid column height");
                columns[z*width+x]=(byte)h;
                high=Math.max(high,h);
            }
        }
        if(high==0)throw new IllegalArgumentException("Empty building");
        height=high;
        blocks=new Layers();
    }

    static Blueprint platform(Material material,int width,int depth) {
        if(width<1 || width>MAX_SIDE || depth<1 || depth>MAX_SIDE)throw new IllegalArgumentException("Invalid platform size");
        int[][] heights=new int[width][depth];
        for(var row:heights)Arrays.fill(row,1);
        return new Blueprint(Kind.PLATFORM,material,heights);
    }

    static Blueprint of(Kind kind,Material material,int size) {
        if(kind==null || kind==Kind.CUSTOM)throw new IllegalArgumentException("Choose a building pattern");
        if(size!=0 && (size<5 || size>MAX_SIDE))throw new IllegalArgumentException("Invalid pattern size");
        int n=size==0?switch(kind){case CASTLE->11;case HOUSE->7;case TOWER->5;default->9;}
                     :size;
        int[][] heights=new int[n][kind==Kind.WALL?1:n];
        for(int x=0;x<n;x++)for(int z=0;z<heights[x].length;z++) {
            int dx=Math.min(x,n-1-x),dz=Math.min(z,n-1-z);
            int center=Math.abs(2*x-(n-1));
            heights[x][z]=switch(kind){
                case CASTLE -> castle(dx,dz,n,z,center);
                case PLATFORM -> 1;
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
        // On a long wall the two-block notches near the towers need
        // their own approach from the courtyard on each side.
        if(n>15 && (dx==2 && dz==4 || dx==4 && dz==2))return 1;
        int inset=tower-2;
        if(dx!=inset && dz!=inset)return 0;
        if(z==inset && center<=(n>=11?2:1))return 0;
        return 3-((Math.max(dx,dz)-tower)%2);
    }

    /** Inclusive cuboids. Resolve intersections first so box order never
     * changes the material count or prevents a later box supporting another. */
    static Blueprint custom(Material material,List<int[]> boxes) {
        if(boxes==null || boxes.isEmpty())throw new IllegalArgumentException("No building boxes");
        int left=MAX_SIDE,front=MAX_SIDE,right=0,back=0;
        for(var b:boxes) {
            if(b==null || b.length!=6 || b[0]<0 || b[1]<0 || b[2]<0 || b[3]>=MAX_SIDE || b[4]>=MAX_HEIGHT || b[5]>=MAX_SIDE
                    || b[0]>b[3] || b[1]>b[4] || b[2]>b[5])
                throw new IllegalArgumentException("Invalid box coordinates");
            left=Math.min(left,b[0]);right=Math.max(right,b[3]);
            front=Math.min(front,b[2]);back=Math.max(back,b[5]);
        }
        // One bit per height. A supported column has a contiguous run of
        // low bits, including the full 32-bit case. Overlaps cost nothing.
        int[][] heights=new int[right-left+1][back-front+1];
        for(var b:boxes){
            int mask=(-1 << b[1]) & (-1 >>> (MAX_HEIGHT-1-b[4]));
            for(int x=b[0];x<=b[3];x++)for(int z=b[2];z<=b[5];z++)heights[x-left][z-front]|=mask;
        }
        for(var row:heights)for(int z=0;z<row.length;z++){
            int bits=row[z];
            if((bits & (bits+1))!=0)throw new IllegalArgumentException("Unsupported building block");
            row[z]=Integer.bitCount(bits);
        }
        return new Blueprint(Kind.CUSTOM,material,heights);
    }

    static Blueprint restore(Kind kind,Material material,int[][] heights){
        return new Blueprint(kind,material,heights);
    }

    static Blueprint restore(Kind kind,Material material,List<BlockPos> blocks) {
        if(kind==null || blocks==null || blocks.isEmpty() || blocks.size()>MAX_BLOCKS)
            throw new IllegalArgumentException("Invalid saved building");
        int left=MAX_SIDE,front=MAX_SIDE,width=0,depth=0;
        for(var p:blocks) {
            if(p==null || p.getX()<0 || p.getX()>=MAX_SIDE || p.getZ()<0 || p.getZ()>=MAX_SIDE || p.getY()<0 || p.getY()>=MAX_HEIGHT)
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
        "(?:(small|little|mini|medium|big|large|huge|giant|massive|[0-9]{1,2}(?:[x×][0-9]{1,2}|[ -]blocks?(?: wide)?)?) )?(?:(stone|cobblestone|wood|wooden) )?"+
        "(castle|house|tower|wall|platform)(?: for me| for us)?"+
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
        String scale=match.group(1);
        if(scale!=null && Character.isDigit(scale.charAt(0))){
            String[] sides=scale.replaceFirst("[ -]blocks?(?: wide)?$","").split("[x×]");
            int x=Integer.parseInt(sides[0]),z=sides.length==2?Integer.parseInt(sides[1]):x;
            if(x<1 || x>MAX_SIDE || z<1 || z>MAX_SIDE)return null;
            if(kind==Kind.PLATFORM)return platform(material,x,z);
            if(x<5 || x!=z || (kind==Kind.WALL && sides.length>1))return null;
            return of(kind,material,x);
        }
        int size=switch(scale){
            case null -> 0;
            case "medium" -> 0;
            case "small","little","mini" -> kind==Kind.CASTLE?9:5;
            case "huge","giant","massive" -> 41;
            default -> kind==Kind.HOUSE?11:kind==Kind.TOWER?9:15;
        };
        return of(kind,material,size);
    }
}
