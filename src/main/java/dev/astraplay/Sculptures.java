package dev.astraplay;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import static dev.astraplay.Blueprint.Kind;
import static dev.astraplay.Blueprint.Material;

/** Local Creative patterns. Requests with extra design details go to the planner intact. */
final class Sculptures {
    private static final List<String> COLORS=List.of("white","orange","magenta","light blue","yellow",
            "lime","pink","gray","light gray","cyan","purple","blue","brown","green","red","black");
    private static final int AIR=0,WHITE=1,ORANGE=2,YELLOW=5,PINK=7,LIGHT_GRAY=9,CYAN=10,
            GREEN=14,RED=15,BLACK=16,STONE=17,OAK=18,GLASS=19,LOG=20,SPRUCE=21,
            BRICK=22,COBBLE=23,GOLD=24,LIGHT=25;
    private static final Pattern REQUEST=Pattern.compile(
            "(?:(?:please|pls|plz),? )?(?:(?:can|could|would) you )?(?:please )?"+
            "(?:(?:all(?: bots| of you)?|everyone|everybody|bots|you all),? )?"+
            "(?:(?:work together|team up) (?:to |and )?)?"+
            "(?:(?:build|make|construct|put up|create|sculpt)(?: me| us)? )?(?:a |an |the )?"+
            "(?:(small|little|mini|tiny|medium|big|large|huge|giant|massive) )?"+
            "(?:cute )?(?:("+String.join("|",COLORS)+") )?(?:rubber )?"+
            "(duck|ducky|duckling|house|cottage)(?: statue| sculpture)?(?: for me| for us)?"+
            "(?: together| as a team| and (?:all )?work together on it)?(?:,? (?:please|pls|plz|thanks))?[.!?]*");

    static Blueprint parse(String text){
        if(text==null || text.length()>256 || text.codePoints().anyMatch(Character::isISOControl))return null;
        var line=text.strip().toLowerCase(Locale.ROOT).replaceAll(" +"," ");
        var match=REQUEST.matcher(line);
        if(!match.matches()){
            var standard=Blueprint.parse(line);
            if(standard==null || standard.kind!=Kind.HOUSE)return null;
            // Keep explicit dimensions, including a literal 7x7.
            return line.matches(".*[0-9].*")?cottage(standard.width,standard.material,0):house(standard);
        }
        int size=switch(match.group(1)){
            case null -> 11;
            case "medium" -> 11;
            case "mini","tiny","small","little" -> 7;
            case "big","large" -> 17;
            default -> 29;
        };
        int color=match.group(2)==null?0:COLORS.indexOf(match.group(2))+1;
        return match.group(3).startsWith("duck")?duck(size,color==0?YELLOW:color):cottage(size,Material.ANY,color);
    }

    static Blueprint house(Blueprint original){
        if(original.kind!=Kind.HOUSE || original.painted())return original;
        return cottage(original.defaultSize?11:original.width,original.material,0);
    }

    private final List<int[]> boxes=new ArrayList<>();
    private void box(int x,int y,int z,int x1,int y1,int z1,int paint){
        boxes.add(new int[]{x,y,z,x1,y1,z1,paint});
    }

    private static Blueprint cottage(int n,Material material,int color){
        var b=new Sculptures();
        int lo=n<7?0:1,hi=n-1-lo,mid=(n-1)/2,other=n/2;
        int wall=color!=0?color:switch(material){case WOOD->OAK;case STONE->STONE;default->WHITE;};
        // Stone foundation, raised timber floor, recessed entry and a lit lintel.
        b.box(lo,0,lo,hi,0,hi,COBBLE);
        b.box(lo+1,0,lo+1,hi-1,0,hi-1,OAK);
        b.box(mid-1,0,0,other+1,0,lo,STONE);
        int stride=(mid+15)/16;
        for(int i=0;i<n;i++){
            int rise=(Math.min(i,n-1-i)+stride-1)/stride;
            int roof=4+rise;
            if(i>=lo && i<=hi){
                boolean corner=i==lo || i==hi;
                boolean post=corner || i==mid-1 || i==other+1 || (n>13 && (i-lo)%5==0);
                for(int edge:new int[]{lo,hi}){
                    // Front and back gables with oak posts and a high glass light.
                    b.box(i,1,edge,i,roof-1,edge,post?LOG:wall);
                    if(!post)b.box(i,2,edge,i,3,edge,GLASS);
                    b.box(i,4,edge,i,4,edge,LOG);
                    if(i>=mid && i<=other && roof>=7)b.box(i,5,edge,i,roof-2,edge,GLASS);
                    if(corner)continue;
                    boolean pier=(i-lo)%4==0;
                    b.box(edge,1,i,edge,3,i,pier?LOG:wall);
                    if(!pier)b.box(edge,2,i,edge,3,i,GLASS);
                    b.box(edge,4,i,edge,4,i,LOG);
                }
            }
            // A two-block stepped roof closes the ridge and projects past the walls.
            b.box(i,roof,0,i,roof+1,n-1,SPRUCE);
            if(i!=0 && i!=n-1)for(int edge:new int[]{0,n-1})
                b.box(i,roof+1,edge,i,roof+1,edge,OAK);
            if(n>=11 && i>0 && i<n-1 && i!=mid && i!=other)
                b.box(i,roof+1,1,i,roof+1,n-2,BRICK);
        }
        b.box(mid,1,lo,other,3,lo,AIR);
        b.box(mid,4,lo,other,4,lo,LIGHT);
        if(n>=7){
            int x=hi-1,z=hi-1,top=8+(n-1-x+stride-1)/stride;
            b.box(x,4,z,x,top-1,z,BRICK);
            b.box(x,top,z,x,top,z,STONE);
        }
        if(n>=11)b.details(n,mid,other);
        return Blueprint.painted(Kind.HOUSE,material,b.boxes);
    }

    private void details(int n,int mid,int other){
        // A hood over the entry, supported by a pair of lit porch posts.
        for(int x:new int[]{mid-1,other+1}){
            box(x,1,0,x,1,0,COBBLE);
            box(x,2,0,x,2,0,LOG);
            box(x,3,0,x,3,0,LIGHT);
        }
        box(mid-2,4,0,other+2,4,0,SPRUCE);
        box(mid-1,5,0,other+1,5,0,OAK);
        box(mid,6,0,other,6,0,SPRUCE);
        for(int edge:new int[]{0,n-1}){
            // Box planters under the front glass and sill courses along each side.
            int dir=edge==0?1:-1;
            int x=edge+2*dir;
            int left=Math.min(x,x+dir),right=Math.max(x,x+dir);
            box(left,0,0,right,0,0,SPRUCE);
            box(left,1,0,right,1,0,GREEN);
            box(x,2,0,x,2,0,edge==0?RED:PINK);
            box(edge,0,1,edge,0,n-2,COBBLE);
            box(edge,1,2,edge,1,n-3,SPRUCE);
            for(int z:new int[]{1,n-2})box(edge,1,z,edge,3,z,LOG);
            // A timber-framed dormer projects from each slope of the tiled roof.
            int a=edge+dir,c=edge+3*dir;
            box(Math.min(a,c),5,mid-1,Math.max(a,c),6,other+1,LOG);
            box(a,5,mid,a,6,other,GLASS);
            box(Math.min(a,c),7,mid-1,Math.max(a,c),7,other+1,SPRUCE);
            box(Math.min(a,c),8,mid,Math.max(a,c),8,other,OAK);
        }
        // A woven floor inset leaves the central walkway level. The bench,
        // reading table and masonry hearth all sit against the side walls.
        for(int x=mid-2;x<=other+2;x++)for(int z=mid-2;z<=other+2;z++){
            int r=Math.min(Math.abs(x-mid),Math.abs(x-other))+Math.min(Math.abs(z-mid),Math.abs(z-other));
            box(x,0,z,x,0,z,switch(r){case 0->YELLOW;case 2->WHITE;case 4->CYAN;default->RED;});
        }
        int back=n-3;
        box(2,1,back,5,1,back,SPRUCE);
        box(3,1,back,4,1,back,CYAN);
        box(2,2,back,2,2,back,LOG);
        box(5,2,back,5,2,back,LOG);
        box(2,1,back-2,3,1,back-2,OAK);
        box(back,1,back-2,back,3,back,BRICK);
        box(back,2,back-1,back,2,back-1,LIGHT);
        box(back-1,1,back-2,back-1,1,back,STONE);
        box(1,4,mid,n-2,4,mid,LOG);
        box(mid,3,mid,other,3,mid,LIGHT);
    }

    // Some generated ducks repeat the face on both cheeks. Only undo a
    // mirrored second pair over solid feathers. Keep intentional eye counts,
    // dark plumage, glasses and other designs exactly as requested.
    static Blueprint checkDuck(String request,Blueprint original,List<int[]> boxes){
        if(request==null || !request.matches("(?i).*\\bduck(?:y|ling)?\\b.*") ||
                request.matches("(?i).*(eye|cyclops|glasses|alien|mutant|monster|pirate|black).*"))return original;
        var dark=boxes.stream().filter(b->b[6]==BLACK)
                .sorted(java.util.Comparator.comparingInt(b->b[0])).toList();
        if(dark.size()!=4)return original;
        var left=dark.get(0);
        var front=dark.get(1);
        int center=left[0]+dark.get(3)[3];
        for(int i=0;i<2;i++){
            var a=dark.get(i);
            var b=dark.get(3-i);
            if(a[0]+b[3]!=center || a[3]+b[0]!=center || a[3]>=b[0]-1 ||
                    a[2]!=b[2] || a[5]!=b[5] || a[3]-a[0]>2 || a[5]-a[2]>2)return original;
        }
        if(left[3]+1>=front[0] || left[2]<=front[5] || left[2]>front[5]+3 ||
                front[1]<original.height/2 || front[4]-front[1]>3 ||
                dark.stream().anyMatch(b->b[1]!=front[1] || b[4]!=front[4]))return original;
        var clean=new ArrayList<>(boxes);
        clean.remove(left);
        clean.remove(dark.get(3));
        var restored=Blueprint.painted(original.kind,original.material,clean);
        return restored.width==original.width && restored.depth==original.depth &&
                restored.height==original.height && restored.blocks.size()==original.blocks.size()?restored:original;
    }

    private static Blueprint duck(int size,int feathers){
        var b=new Sculptures();
        int wing=feathers==YELLOW?GOLD:feathers==WHITE?LIGHT_GRAY:WHITE;
        int eyes=feathers==BLACK?WHITE:BLACK;
        // Spread toes, thin legs, a pale breast and an upturned tail.
        for(int x:new int[]{3,7}){
            b.box(x-1,0,2,x+1,0,4,ORANGE);
            b.box(x,0,4,x,1,5,ORANGE);
        }
        b.box(3,2,4,7,2,9,feathers);
        b.box(2,3,3,8,5,10,feathers);
        b.box(1,3,4,9,4,9,feathers);
        b.box(3,3,10,7,5,11,feathers);
        b.box(4,5,11,6,6,12,feathers);
        b.box(4,2,3,6,4,3,WHITE);
        for(int x:new int[]{0,9}){
            b.box(x,3,5,x+1,4,8,wing);
            b.box(x,4,9,x+1,4,9,wing);
            b.box(x,5,7,x+1,5,10,wing);
        }
        // A single front-facing pair of eyes with highlights and rosy cheeks.
        b.box(3,5,2,7,5,7,feathers);
        b.box(2,6,2,8,9,7,feathers);
        b.box(1,7,3,9,8,6,feathers);
        b.box(3,10,3,7,10,6,feathers);
        for(int x:new int[]{2,7}){
            b.box(x,8,2,x+1,9,2,eyes);
            b.box(x,9,2,x,9,2,eyes==BLACK?WHITE:LIGHT_GRAY);
            b.box(x,7,2,x+1,7,2,PINK);
        }
        b.box(3,6,1,7,6,2,ORANGE);
        b.box(4,6,0,6,6,0,RED);
        b.box(4,7,0,6,7,2,ORANGE);
        // Map the same silhouette to the requested width. Keep thin details
        // at least one block wide when shrinking the duckling.
        if(size!=11)for(var box:b.boxes)for(int axis=0;axis<3;axis++){
            box[axis]=Math.round(box[axis]*size/11f);
            box[axis+3]=Math.max(box[axis],Math.round((box[axis+3]+1)*size/11f)-1);
        }
        return Blueprint.painted(Kind.CUSTOM,Material.ANY,b.boxes);
    }
}
