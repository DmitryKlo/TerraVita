// Regenerate the original 16x16 sprites with java verification/art/ForestArt.java
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.*;
import java.util.*;

public class ForestArt {
    static final Path OUT=Path.of("src/main/resources/assets/terravita/textures/block");
    static BufferedImage img;
    static SplittableRandom r;
    static int shade(int color,int shift) {
        int out=0xff000000;
        for (int i=0;i<24;i+=8) out|=Math.clamp(((color>>i)&255)+shift,0,255)<<i;
        return out;
    }
    static void pixel(int x,int y,int c) {
        if (x>=0 && x<16 && y>=0 && y<16) img.setRGB(x,y,c|0xff000000);
    }
    static void stem(int x,int y,int u,int v,int c) {
        int d=Math.max(1,Math.max(Math.abs(u-x),Math.abs(v-y)));
        for (int i=0;i<=d;i++) {
            int a=x+Math.round((u-x)*i/(float)d),b=y+Math.round((v-y)*i/(float)d);
            pixel(a,b,shade(c,-32));pixel(a+1,b,shade(c,r.nextInt(-8,12)));
        }
    }
    static void cluster(int x,int y,int w,int h,int c) {
        for (int j=-h;j<=h;j++) for (int i=-w;i<=w;i++) {
            double d=i*i/(double)(w*w)+j*j/(double)(h*h);
            if (d<.55 || d<1.5 && r.nextDouble()>.27) pixel(x+i,y+j,shade(c,r.nextInt(-14,15)-j*17-i*5));
        }
    }
    static void sapling(String name,int color,int bark,int style,int flower) throws Exception {
        img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        r=new SplittableRandom(name.hashCode());
        int x=7+(style==3?2:style==2?1:0);
        stem(7,15,x,6,bark);
        if (style==1) {
            for (int y=11;y>=2;y-=3) {
                int w=y/3+1;
                for (int s:new int[]{-1,1}) {
                    stem(7,y-3,7+s*w,y,bark);
                    for (int i=0;i<=w;i++) {
                        int a=7+s*i,b=y-2+(i*2)/w;
                        pixel(a,b+1,shade(color,-23)); pixel(a,b,color);
                        pixel(a,b-1,shade(color,14));
                        if (r.nextBoolean()) pixel(a+s,b-1,shade(color,30));
                    }
                }
            }
        } else {
            int start=style==3?7:style==2?10:9;
            for (int i=0;i<4;i++) {
                int side=(i%2==0?-1:1), width=r.nextInt(3,6);
                int tx=Math.clamp(x+side*width,2,13),ty=start-i*2+(i==3?1:0);
                stem(7,Math.min(13,ty+3),tx,ty,bark);
                cluster(tx,ty-1,style==3?3:2,style==2?2:1,shade(color,-9+i*5));
                if (style==4) for (int j=0;j<2;j++) {
                    int a=tx+side*(j+1);
                    for (int b=ty;b<ty+3+j;b++) pixel(a,b,shade(color,r.nextInt(-21,13)));
                }
                if (flower!=0 && i!=0) {
                    pixel(tx,ty-1,flower);pixel(tx+1,ty,shade(flower,29));
                }
            }
            cluster(x,style==2?2:3,2,2,shade(color,18));
        }
        ImageIO.write(img,"png",OUT.resolve(name+"_sapling.png").toFile());
    }
    static void litter(int age) throws Exception {
        r=new SplittableRandom(711);
        img=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
        int[] palette={0xd38538,0xb45125,0xe2ad4b,0x9b6431,0xb78c36,0x95632c};
        for (int i=0;i<21;i++) {
            int x=r.nextInt(16),y=r.nextInt(16),color=shade(palette[r.nextInt(6)],-age*26);
            if (age==2) color=shade(0x724726,r.nextInt(-16,16));
            int sign=r.nextBoolean()?1:-1;
            if (i>20-3*age) continue;
            for (int j=-2;j<=2;j++) {
                int u=x+j,v=y+sign*j;
                pixel(u,v,shade(color,-16));
                if (Math.abs(j)<2 && age<2) {
                    pixel(u,v+1,color);pixel(u,v-1,shade(color,18));
                    pixel(u+sign,v,shade(color,25));pixel(u-sign,v,shade(color,-5));
                }
                if (age==2 && r.nextBoolean()) pixel(u-1,v,color);
            }
        }
        ImageIO.write(img,"png",OUT.resolve("leaf_litter_"+age+".png").toFile());
    }
    public static void main(String[] args) throws Exception {
        Files.createDirectories(OUT);
        sapling("oak",0x76a43d,0x805332,0,0);
        sapling("birch",0x84b444,0xe2d9bb,2,0);
        sapling("spruce",0x366c51,0x6a412b,1,0);
        sapling("acacia",0x8b9846,0xab613c,3,0);
        sapling("dark_oak",0x497530,0x5f3c24,0,0);
        sapling("jungle",0x509f2b,0x8c523a,2,0xebb23e);
        sapling("cherry",0xe990ad,0x67404d,3,0xffd5e4);
        sapling("mangrove",0x579442,0x93492c,0,0x9fcb55);
        sapling("azalea",0x699b38,0x7b502d,3,0xe680c2);
        sapling("autumnal_oak",0xc58326,0x866133,0,0xeeb64e);
        sapling("yellow_birch",0xcead31,0xe8dabc,2,0);
        sapling("pale_cherry",0xe8c1bc,0x724948,4,0xffeaed);
        sapling("walnut",0x708635,0x765138,0,0x956832);
        sapling("cypress",0x51774e,0x844e35,2,0);
        sapling("willow",0x82a647,0x87664a,4,0);
        sapling("alder",0x4f8f4c,0x734937,2,0x9c793d);
        sapling("cedar",0x407d67,0x7a4d35,1,0);
        sapling("maple",0xe68e2b,0x916637,2,0xe8be3a);
        sapling("red_maple",0xbd4031,0x6d423a,0,0xe8743c);
        for (int age=0;age<3;age++) litter(age);
    }
}
