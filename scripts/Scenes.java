/*
 * TideTV, 2026-12-27. Original offline scenes. No network, fonts or third-party artwork.
 * Run from the project root using JDK 17+ and FFmpeg (libx264/libwebp):
 *   java -Djava.awt.headless=true scripts/Scenes.java
 * Pass a scene name after the source file to rebuild only that scene.
 * Use -DheroesOnly=true to render only the full-size showcase artwork.
 */
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.lang.Math.*;

class Scenes {
    static final int W=960, H=540, FRAMES=192;
    static final String[] ALL={"beacon","balloon","rail","aurora","wind","orbit"};
    static final double TAU=2*PI;
    static final BufferedImage frame = new BufferedImage(W,H,BufferedImage.TYPE_3BYTE_BGR);
    static Graphics2D g;
    static double a, t;
    static Color c(int rgb) {return new Color(rgb);}
    static Color fade(int rgb, double v) {return new Color(rgb&0xffffff | ((int)(255*max(0,min(1,v)))<<24),true);}
    static Paint grad(int top,int bottom,float y0,float y1) {
        return new GradientPaint(0,y0,c(top),0,y1,c(bottom));
    }
    static Paint sky(int a,int b,int d,float horizon) {
        return new LinearGradientPaint(0,0,0,horizon,new float[]{0,0.62f,1},new Color[]{c(a),c(b),c(d)});
    }
    static void fill(Shape s,Paint p){g.setPaint(p);g.fill(s);}
    static void rect(double x,double y,double w,double h,Paint p){fill(new Rectangle2D.Double(x,y,w,h),p);}
    static void box(double x,double y,double w,double h,double r,int col){fill(new RoundRectangle2D.Double(x,y,w,h,r,r),c(col));}
    static void oval(double x,double y,double rx,double ry,Paint p){fill(new Ellipse2D.Double(x-rx,y-ry,2*rx,2*ry),p);}
    static void dot(double x,double y,double r,Paint p){oval(x,y,r,r,p);}
    static void glow(double x,double y,double radius,int color,double power) {
        dot(x,y,radius,new RadialGradientPaint((float)x,(float)y,(float)radius,new float[]{0,0.45f,1},
                new Color[]{fade(color,power),fade(color,power*.33),fade(color,0)}));
    }
    static void line(double x,double y,double u,double v,double w,Paint p) {
        g.setColor(Color.BLACK);g.setPaint(p);g.setStroke(new BasicStroke((float)w,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(x,y,u,v));
    }
    static Path2D poly(double... pts){
        Path2D p=new Path2D.Double();
        p.moveTo(pts[0],pts[1]);for(int i=2;i<pts.length;i+=2)p.lineTo(pts[i],pts[i+1]);p.closePath();return p;
    }
    static void path(int color,double... pts){fill(poly(pts),c(color));}
    static void cloud(double x,double y,double s,Paint p){
        AffineTransform old=g.getTransform();g.translate(x,y);g.scale(s,s*.72);
        Path2D q=new Path2D.Double();q.moveTo(-110,0);
        q.curveTo(-74,-4,-62,-1,-51,-10);q.curveTo(-42,-18,-29,-14,-22,-23);
        q.curveTo(-3,-50,24,-40,33,-19);q.curveTo(52,-25,59,-15,62,-9);
        q.curveTo(95,-6,97,-1,122,0);q.closePath();fill(q,p);g.setTransform(old);
    }
    static void birds(double x,double y,double w,Paint col){
        for(int i=0;i<5;i++) {
            double cx=x+40*i+16*sin(a+.2*i), cy=y+abs(2-i)*13+8*cos(a+i), span=w*(i%2==0?1:.7);
            double rise=span*(.35+.26*sin(a*4+.8*i));
            for(int sign:new int[]{-1,1}){
                g.setPaint(col);g.setStroke(new BasicStroke((float)(w*.13),1,1));
                g.draw(new QuadCurve2D.Double(cx,cy,cx+sign*span*.39,cy-rise-3,cx+sign*span,cy-rise));
            }
        }
    }
    // Piecewise smooth ridgelines and a thin jagged treeline.
    static void ridge(int color,double base,double amp,int seed,boolean sharp) {
        Random r=new Random(seed);Path2D q=new Path2D.Double();q.moveTo(-4,H+1);
        for(int x=-3;x<=W+4;x+=3){
            double y=base+amp*(sin(.006*x+seed)+.37*sin(.014*x+seed*.1)+.1*sin(x*.073+seed));
            q.lineTo(x,y-r.nextDouble()*(sharp?12:2));
        }
        q.lineTo(W+2,H+1);q.closePath();fill(q,c(color));
    }
    static void pine(double x,double y,double h,Paint color){
        rect(x-.026*h,y-h*.86,.052*h,h*.86,color);
        for(int i=0;i<4;i++){
            double w=h*(.074+.031*i),yy=y-h+h*.158*i;
            fill(poly(x,yy,x-w,yy+.357*h,x-w*.22,yy+.34*h,x+w,yy+.37*h),color);
        }
    }
    static void stars(int seed,int n,int floor){
        Random r=new Random(seed);
        for(int i=0;i<n;i++){
            double x=r.nextDouble()*W,y=r.nextDouble()*floor,s=.3+pow(r.nextDouble(),6)*1.5;
            double alpha=i%6==0?.61+.33*sin(a*(i%5+1)+i):.65;
            dot(x,y,s,fade(0xffffff,alpha));
            if(s>1.68){
                glow(x,y,13,0xaddaff,.42);line(x-4,y,x+4,y,.8,fade(0xffffff,.75));line(x,y-5,x,y+5,.8,fade(0xffffff,.75));
            }
        }
    }
    static void ripples(int seed,double x,double y,int span,int col,int high,int n){
        Random r=new Random(seed);
        for(int i=0;i<n;i++){
            double d=pow(r.nextDouble(),1.1);
            double w=(6+29*r.nextDouble())*(.5+d);
            double u=x+(r.nextDouble()-.5)*span*(1+.55*d)+sin(a*2+i)*4;
            double v=y+d*high+2*cos(a+i);
            oval(u,v,w,.7+1.3*d,fade(col,(.3+.22*sin(a*3+i))*(1-.3*d)));
        }
    }
    static void beacon(){
        rect(0,0,W,H,sky(0x614a9e,0xf08385,0xffd999,324));
        glow(321,268,215,0xffbd67,.9);dot(321,268,68,c(0xffefa8));
        cloud(581+9*sin(a),113,.92,fade(0xffc3a0,.48));cloud(322+7*sin(a),195,.73,fade(0xffebe0,.46));
        cloud(25+4*cos(a),143,1.15,fade(0xffbe9c,.32));cloud(790+6*cos(a),210,1.4,fade(0xffba94,.58));
        path(0xc1778a,-2,250,64,268,112,259,160,275,202,279,273,319,-2,340);
        path(0x9b6682,-1,268,123,301,184,302,226,326,0,342);
        rect(0,313,W,230,grad(0xf8a277,0x554478,312,490));
        rect(0,320,960,1,fade(0xffebe8,.8));
        ripples(45,467,313,912,0xfee2c8,225,101);
        ripples(8,323,315,92,0xffeda2,154,98);
        path(0x514174,467,336,558,302,585,309,756,293,909,244,963,251,963,456,503,382);
        path(0x312c52,557,358,608,285,711,279,797,269,842,280,962,254,962,543,487,544,533,461,513,414,573,380);
        path(0x654171,560,316,608,285,634,291,594,348,571,363,592,321,531,380);
        path(0x483059,691,295,758,294,653,464,612,471,642,378);
        path(0x1e233f,666,400,771,346,811,284,959,286,961,542,536,542);
        path(0x743953,614,279,722,269,771,258,865,249,951,215,963,267,803,289,750,284,602,302);
        for(int i=0;i<14;i++)pine(790+14*i,270-2.3*i,35+24*cos(i),c(0x392748));
        // Red and white tower and keeper's house.
        path(0xffdfbb,700,278,704,225,756,225,760,280);
        path(0xb56155,734,224,752,193,777,225);rect(754,223,22,56,c(0x85516d));
        path(0xcc4447,687,227,708,198,754,194,737,227);
        rect(713,240,10,17,c(0x573c55));rect(740,240,9,13,c(0xffbc62));
        path(0xffecd1,622,286,646,123,685,123,708,281);
        path(0xec5849,639,172,691,172,696,203,634,203);
        path(0xdf4848,629,245,703,245,707,275,624,275);
        fill(poly(667,123,685,123,708,282,676,283),fade(0x4d305b,.36));
        for(int i=0;i<3;i++)box(657,144+41*i,9,14,6,0x48365b);
        box(650,258,16,27,6,0x44354d);
        rect(635,118,60,9,c(0x392946));rect(641,113,48,6,c(0xc34440));
        rect(648,82,34,31,c(0xffd080));path(0x452e54,639,85,665,64,691,85);
        for(int i=0;i<4;i++)rect(646+i*12,82,3,32,c(0x46324e));
        line(665,63,665,49,3,c(0x47283e));dot(665,48,3,c(0xec5e40));
        line(635,102,696,102,2,c(0x48365b));
        for(int i=0;i<=6;i++)line(635+i*10,102,635+i*10,119,1.6,c(0x48365b));
        double lx=645*cos(a+PI), ly=37*sin(a);
        if(abs(lx)>18)fill(poly(664,96,664+lx,ly+19,664+lx,ly+172),
            new GradientPaint(664,96,fade(0xfff5c0,.5),(float)(664+lx),96,fade(0xfff5c0,0)));
        glow(664,96,51,0xffd457,.65);dot(664,96,6,c(0xffffcd));
        birds(110,112,12,fade(0x412445,.9));
        // Sail on the swell with a corresponding reflection.
        AffineTransform old=g.getTransform();g.translate(335+22*sin(a),392+2*cos(3*a));g.rotate(.038*sin(a*3));
        path(0x352748,-51,-12,49,-12,31,0,-34,0);line(2,-10,2,-104,2,c(0x5e3748));
        path(0xffefe0,-3,-94,-4,-20,-44,-20);path(0xffb774,6,-81,38,-20,7,-20);
        path(0x9c3d58,1,-102,17,-99,1,-94);g.setTransform(old);
        ripples(12,333+20*sin(a),399,47,0xfbb08d,24,11);
        path(0x171c35,-2,490,51,457,138,461,192,500,297,506,335,541,0,541);
        for(int i=0;i<8;i++)pine(2+16*i,493,148-i*11+12*cos(i),c(0x171c35));
    }
    static void balloon(double x,double y,double s,int bright,int shadow,int light){
        AffineTransform old=g.getTransform();g.translate(x,y);g.scale(s,s);
        for(int sign:new int[]{-1,1})line(28*sign,84,12*sign,127,2,c(0x7e4639));
        Path2D q=new Path2D.Double();q.moveTo(-18,96);q.curveTo(-54,50,-96,20,-96,-36);
        q.curveTo(-96,-152,96,-152,96,-36);q.curveTo(96,20,54,50,18,96);q.closePath();fill(q,c(shadow));
        Shape clip=g.getClip();g.clip(q);
        for(int i=0;i<7;i++){
            double k=1-i*.316;
            Path2D v=new Path2D.Double();v.moveTo(0,-124);
            v.curveTo(k*116,-117,k*124,-39,k*91,-2);
            v.curveTo(k*73,37,k*31,74,k*14,101);
            v.lineTo(-120,140);v.lineTo(-120,-155);v.closePath();
            fill(v,c(new int[]{bright,light,bright,light,bright,light,bright}[i]));
        }
        rect(-105,32,220,8,fade(shadow,.53));rect(-105,46,220,4,fade(shadow,.63));
        rect(-100,-132,200,235,new GradientPaint(-81,0,fade(0xffffff,.25),80,0,fade(0x682035,.37)));
        g.setClip(clip);
        rect(-19,92,38,7,c(0x773a3c));rect(-13,122,26,22,c(0x9e5535));rect(-16,120,32,6,c(0x713138));
        rect(-9,128,7,14,c(0xd97b39));g.setTransform(old);
    }
    static void valley(){
        rect(0,0,W,H,sky(0x318bb4,0xa6dce0,0xffeab0,382));
        glow(222,225,196,0xfff7d6,.86);dot(222,225,50,c(0xfff7d5));
        cloud(101+15*sin(a),98,.8,fade(0xf7ffea,.67));cloud(547+12*sin(a),178,.98,fade(0xfffce5,.83));
        cloud(756+20*sin(a),91,1.38,fade(0xe2faff,.72));cloud(357+20*sin(a),190,.7,fade(0xfff9eb,.79));
        ridge(0x91b9b8,309,39,6,false);ridge(0x6da5a9,336,46,15,false);ridge(0x458591,379,37,8,false);
        ridge(0x276775,433,44,11,true);
        fill(poly(0,433,165,407,275,433,525,417,727,435,849,323,962,277,962,541,0,541),grad(0x87b572,0x417866,366,491));
        path(0xf0be62,0,434,180,408,342,437,506,422,600,466,0,499);
        path(0x80a263,0,470,219,452,173,481,0,540);path(0xe5894c,255,453,513,438,541,464,203,480);
        ridge(0x205960,510,66,3,true);ridge(0x123e4a,549,45,10,true);
        for(int i=0;i<10;i++)pine(27*i,521-8*cos(i),48+32*cos(i),c(0x113e43));
        for(int i=0;i<11;i++)pine(749+23*i,527,46+52*sin(i)+i*9,c(0x16484c));
        balloon(291+7*sin(a),165+8*cos(a),.32,0xd46653,0x983d50,0xffcc81);
        balloon(119+7*cos(a),298+6*sin(a),.21,0x3f7fa4,0x144e70,0xffffff);
        balloon(432+11*cos(a),284+10*sin(a),.48,0xd99935,0xaf5a29,0xffffca);
        balloon(689+15*sin(a),204+14*sin(a+.62),1.22,0xe63834,0x9b2824,0xffdc8b);
        birds(230,244,7,c(0x33637a));
    }
    static void rail(){
        rect(0,0,W,H,sky(0x557ba9,0xc0d6da,0xffe4c2,310));
        cloud(170+11*sin(a),137,1.4,fade(0xfff9de,.63));cloud(797+9*cos(a),96,1,fade(0xf7fafb,.7));
        // Snow and rock faces.
        path(0x627692,109,292,214,234,302,178,382,157,480,49,568,146,633,174,787,272,852,345,66,345);
        path(0x304d74,480,49,568,146,633,174,787,272,833,345,438,335,494,205,463,172,512,157);
        path(0xc5e1ed,376,157,480,49,568,146,624,175,544,155,564,181,515,142,495,160,462,125,389,203,416,150,354,165);
        path(0xfafaf6,376,157,480,49,466,100,481,126,444,120,400,170,419,139,350,166);
        path(0xedf5f6,480,49,539,118,501,90,534,139,467,100);
        cloud(520+12*sin(a),206,1.71,fade(0xedf1de,.41));
        ridge(0x658892,270,29,16,true);ridge(0x355969,300,51,4,true);
        ridge(0x243e52,383,48,8,true);ridge(0xbb6843,420,64,9,true);
        ridge(0x8b3d3b,455,42,54,true);
        rect(0,342,W,11,c(0x271e30));rect(0,355,W,8,c(0x734443));
        for(int i=-1;i<=5;i++){
            int x=i*180;
            rect(x+71,353,36,187,c(0x29243a));
            rect(x+71,353,11,187,c(0x694142));
            Path2D q=new Path2D.Double();
            q.moveTo(x+107,454);q.curveTo(x+108,337,x+245,337,x+251,454);
            q.lineTo(x+251,361);q.lineTo(x+107,361);q.closePath();
            fill(q,c(0x3a2637));box(x+67,357,44,23,2,0x492e37);
        }
        line(0,328,W,328,1,c(0x201e31));
        for(int i=0;i<=W;i+=16)rect(i,328,2,15,c(0x2c2834));
        double pos=round(t*12*153)-272;
        // Exit on the right, re-enter on the left.
        for(int i=0;i<4;i++){
            double x=pos-i*153;
            box(x,292,149,44,6,0xc3342e);box(x+3,289,143,5,4,0x552a34);
            rect(x,300,149,16,c(0xffe0b1));
            for(int j=0;j<8;j++)box(x+7+j*17,301,13,13,2,j%4==1?0xffbb60:0x152d42);
            rect(x+3,325,142,2,c(0xffb344));rect(x+13,336,127,6,c(0x172037));
            if(i==0){
                fill(poly(x+125,292,x+143,292,x+156,324,x+155,336,x+125,336),c(0xd83e31));
                fill(poly(x+126,298,x+145,298,x+152,315,x+127,315),c(0x273148));
                dot(x+151,324,3,c(0xffea95));glow(x+153,324,11,0xffc642,.68);
            }
        }
        // Embankments conceal the seam when the train loops.
        path(0x342034,-1,238,78,277,172,347,234,541,-1,541);
        path(0x2e2133,803,542,852,348,956,240,968,271,968,540);
        Random r=new Random(12);
        for(int i=0;i<144;i++){
            int x=r.nextInt(172),y=(int)(245+x*1.23+r.nextInt(190));
            int col=new int[]{0xa73537,0xe55620,0xf49c32,0xcd4a1f,0x902431,0x662333}[i%6];
            dot(x,y,8+r.nextInt(25),c(col));dot(966-x,y+44,8+r.nextInt(24),c(col));
        }
        for(int i=0;i<7;i++){
            pine(i*26,555,380-i*39,c(0x221b2c));pine(W-i*24,560,289-i*26,c(0x1b2132));
        }
        birds(534,81,8,c(0x3c4963));
    }
    static void aurora(){
        rect(0,0,W,H,sky(0x080e36,0x183f67,0x6398a3,375));
        for(int band=0;band<3;band++){
            for(int x=0;x<W;x+=2){
                double p=x*.008+.115*sin(a)+band*.58;
                double y=195+sin(p)*61+sin(1.8*p+a*.0)*12+band*27+10*cos(a+band);
                float h=(float)(158+21*sin(x*.052+a)+3*sin(.3*x+a));
                int color=band==2?0x85fff0:band==1?0x31f7bb:0x967ae1;
                double f=(.22+.14*sin(x*.019+a))*(.72+.25*cos(x*2.8))*(band==0?.79:1);
                rect(x,y-h,2,h,new LinearGradientPaint(x,(float)(y-h),x,(float)y,new float[]{0,.89f,1},
                    new Color[]{fade(color,0),fade(color,f),fade(color,0)}));
            }
        }
        stars(29,244,287);
        glow(747,110,90,0xacedea,.38);dot(747,110,26,c(0xf6fbde));dot(758,99,24,c(0x1a3557));
        path(0x245473,0,400,11,312,93,265,169,328,205,289,245,315,315,228,417,327,480,278,548,335,683,264,706,277,762,222,930,344,970,331,970,411);
        path(0x89ced9,250,310,315,228,367,278,314,253,318,287,301,270);
        path(0xafdeea,718,268,762,222,872,303,763,242,778,268,747,250);
        ridge(0x163857,372,29,6,true);ridge(0x0c233c,402,33,11,true);
        rect(0,384,W,160,grad(0x1d6780,0x0a2040,385,533));ripples(11,499,384,637,0x4aa1a9,138,89);
        path(0x143450,0,360,197,376,392,406,558,477,0,549);
        path(0xa1d5df,0,373,255,356,392,372,508,397,404,411,0,401);
        for(int i=0;i<13;i++)pine(20+i*22,384,73+56*cos(i),c(0x09223e));
        rect(254,312,117,62,c(0x532940));path(0x301e33,351,376,351,307,402,316,403,378);
        path(0x1e1d3b,227,320,272,253,360,253,411,321);
        path(0x88bfce,223,319,272,248,362,248,417,318,403,312,361,259,282,261,247,318);
        path(0x743649,243,320,287,264,350,320);
        for(int i=0;i<4;i++){
            int x=263+34*i;rect(x,333,22,25,c(0xffb044));rect(x+10,333,2,25,c(0x973740));rect(x,343,22,3,c(0xbb4d3c));
            glow(x+11,345,35,0xffb033,.39);
        }
        rect(329,233,15,31,c(0x563048));
        for(int i=0;i<6;i++)dot(334+i*4+4*sin(a+i*.62),225-11*i,5+1.2*i,fade(0xb4e9e5,.28-i*.044));
        ripples(57,445,413,83,0xff9b32,69,34);
        for(int i=0;i<10;i++)pine(5+12*i,480,161+80*sin(i),c(0x071830));
        for(int i=0;i<13;i++)pine(965-13*i,514,211-14*i+22*cos(i),c(0x06182e));
        ridge(0x071631,544,46,2,false);
    }
    static void mill(double x,double y,double s,double w) {
        AffineTransform save=g.getTransform();g.translate(x,y);g.scale(s,s);
        path(0xffedd7,-48,0,-26,-116,25,-116,48,0);
        path(0xc7877d,8,0,6,-111,25,-111,48,0);
        path(0x524364,-40,-110,1,-155,39,-110);
        rect(-13,-31,23,31,c(0x654355));rect(-8,-65,14,20,c(0x45536c));
        g.translate(0,-109);g.rotate(w);
        for(int j=0;j<4;j++){
            line(0,0,0,-109,4,c(0x64414d));
            path(0x733f39,0,-32,-16,-36,-17,-113,0,-108);
            path(0x995047,-3,-38,-13,-40,-14,-108,-3,-104);
            for(int k=0;k<6;k++)line(0,-38-k*13,-15,-42-k*13,1.6,c(0x643749));
            g.rotate(PI*.5);
        }
        dot(0,0,9,c(0x602b3a));dot(0,0,4,c(0xffba57));g.setTransform(save);
    }
    static void wind(){
        rect(0,0,W,H,sky(0x59a4cc,0xf8cfbc,0xffde81,359));
        dot(275,209,58,c(0xfffcd7));glow(275,209,217,0xffedad,.45);
        for(int i=0;i<6;i++)cloud(i*195-30+11*cos(a+i),57+110*abs(sin(i)),.66+.66*abs(cos(i)),fade(0xffffff,.68));
        birds(279,111,9,c(0x4d607f));ridge(0x9596a8,328,42,13,false);ridge(0x6a8891,353,52,2,false);
        ridge(0x587b67,368,29,6,true);
        for(int i=0;i<13;i++){
            int x=391+i*37, h=(int)(22+44*abs(cos(i)));oval(x,331-h/2,7,h/2,c(0x254e57));
        }
        mill(217,341,.59,a*1.5);mill(389,346,.4,-.29+a);mill(666,333,1.21,a+.14);
        Path2D m=new Path2D.Double();m.moveTo(0,364);m.curveTo(382,355,577,275,963,342);
        m.lineTo(W,H);m.lineTo(0,H);m.closePath();fill(m,grad(0xb6993d,0x3b672d,313,430));
        for(int i=-5;i<16;i++){
            int x=497+i*33;int end=440+i*155;
            fill(poly(x,365,x+27,365,end+124,541,end,541),grad(0xb887c8,0x672d70,365,540));
        }
        Random r=new Random(12);
        for(int i=0;i<660;i++){
            double z=r.nextDouble(),x=r.nextDouble()*W,y=374+178*z;
            double d=pow(z,2.3)*52,dx=(.09*sin(2*a+1.4*x/W)+.26*cos(i))*d;
            line(x,y,x+dx,y-d,.8+1.8*z,c(0x355144));
            line(x+dx,y-d,x+dx*1.47,y-d*1.5,1.5+4.22*z,c(i%6==0?0xf7bbfc:i%3==1?0x5c2c6b:0xb781d0));
        }
    }
    static void orbit(){
        rect(0,0,W,H,sky(0x071336,0x321b57,0x8d3475,540));
        glow(257,274,491,0x8251b5,.63);stars(32,420,540);
        // The planet covers the far half of each elliptical ring.
        AffineTransform old=g.getTransform();
        g.translate(403,236);g.rotate(-.29);
        for(int i=0;i<46;i++){
            double s=224+i*2.8;g.setStroke(new BasicStroke(2.8f));
            g.setColor(fade(0xffad72,i%17==0?.89:.29+.13*cos(i*.51)));
            g.draw(new Ellipse2D.Double(-s,-s*.245,2*s,s*.49));
        }
        Shape clip=g.getClip();
        Ellipse2D planet=new Ellipse2D.Double(-185,-185,370,370);
        g.clip(planet);rect(-185,-185,370,370,sky(0xffda85,0xeb6170,0x703488,185));
        rect(-185,-185,370,185,grad(0xffdc95,0xff9963,-185,0));
        for(int i=0;i<48;i++){
            double v=sin(i*.89)*153;g.setPaint(fade(i%3==0?0xffeb9d:0xc73363,.18));
            g.setStroke(new BasicStroke(3+i%12));g.draw(new QuadCurve2D.Double(-250,v,0,v+66,250,v));
        }
        dot(0,0,185,new RadialGradientPaint(-103,-131,376,new float[]{0,.49f,.8f,1},
                new Color[]{fade(0xffef81,.26),fade(0x42144c,.12),fade(0x2a123c,.84),c(0x170e3b)}));
        g.setClip(clip);
        for(int i=0;i<46;i++){
            double s=224+i*2.8;g.setStroke(new BasicStroke(2.65f));
            g.setColor(fade(0xffdb97,i%17==0?.91:.48+.27*cos(i*.51)));
            g.draw(new Arc2D.Double(-s,-s*.245,2*s,s*.49,180,180,Arc2D.OPEN));
        }
        double mx=356*cos(a+.83),my=82*sin(a+.83);
        if(my>=0 || abs(mx)>178)dot(mx,my,13,grad(0xfffd9c,0xf8634b,(float)my-10,(float)my+13));
        g.setTransform(old);
        double satX=781+28*sin(a),satY=136+12*cos(a);g.translate(satX,satY);g.rotate(.35+.17*sin(a));
        rect(-97,-3,196,6,c(0xff995b));box(-19,-29,38,58,8,0xffcf8a);
        rect(-8,-27,17,54,c(0xf7955f));rect(-14,29,27,6,c(0x4f547e));
        for(int s:new int[]{-1,1})for(int i=0;i<5;i++)for(int j=0;j<3;j++){
            double x=s>0?32+i*14:-44-i*14;rect(x,-19+13*j,12,12,c(0x73dcf4));rect(x,-18+13*j,11,10,c(0x3354c5));
        }
        line(0,-36,0,-63,2,c(0xffb683));dot(0,-63,4,c(0xff6a4b));glow(0,-63,16,0xff7137,.4+.33*cos(a*5));
        fill(new Arc2D.Double(-23,-55,46,29,180,180,Arc2D.CHORD),c(0xfff4df));g.setTransform(old);
        dot(667,1486,1052,grad(0x9de7ff,0x1290c8,434,495));
        dot(667,1486,1043,grad(0x3088ca,0x071d52,443,565));glow(751,445,158,0x51e4ff,.65);
    }
    static void render(String name,int index) {
        render(name,index,frame);
    }
    static void render(String name,int index,BufferedImage image) {
        t=(double)index/FRAMES;a=t*TAU;
        g=image.createGraphics();
        g.scale(image.getWidth()/(double)W,image.getHeight()/(double)H);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
        switch(name){
            case "beacon" -> beacon(); case "balloon" -> valley(); case "rail" -> rail();
            case "aurora" -> aurora(); case "wind" -> wind(); case "orbit" -> orbit();
            default -> throw new IllegalArgumentException(name);
        }
        g.dispose();
    }
    public static void main(String[] args) throws Exception {
        var clips=Path.of("app/src/main/assets/trial");
        var stills=Path.of("app/src/main/res/drawable-nodpi");
        Files.createDirectories(clips);Files.createDirectories(stills);
        for(String name:args.length==0?ALL:args) {
            if(!Arrays.asList(ALL).contains(name))throw new IllegalArgumentException(name);
            var art=Files.createDirectories(Path.of("app/src/main/assets/gallery/posters")).resolve(name+".webp");
            var stillFrame=new BufferedImage(W*2,H*2,BufferedImage.TYPE_3BYTE_BGR);
            render(name,name.equals("rail")?90:29,stillFrame);
            var hero=new ProcessBuilder("ffmpeg","-v","error","-y","-f","rawvideo","-pixel_format","bgr24",
                    "-video_size","1920x1080","-i","pipe:0","-frames:v","1","-quality","92",art.toString())
                    .redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try(OutputStream stream=hero.getOutputStream()){
                stream.write(((DataBufferByte)stillFrame.getRaster().getDataBuffer()).getData());
            }
            if(hero.waitFor()!=0)throw new IOException("ffmpeg hero failed");
            if(Boolean.getBoolean("heroesOnly"))continue;
            var mp4=clips.resolve(name+".mp4");
            var webp=stills.resolve("sample_"+name+".webp");
            var proc=new ProcessBuilder("ffmpeg","-v","error","-y","-f","rawvideo","-pixel_format","bgr24",
                    "-video_size",W+"x"+H,"-framerate","24","-i","pipe:0","-c:v","libx264",
                    "-preset","medium","-threads","5","-crf",name.equals("wind")?"27":"24","-g","96","-profile:v","main","-pix_fmt","yuv420p",
                    "-movflags","+faststart","-an",mp4.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
            try(OutputStream stream=proc.getOutputStream()){
                byte[] data=((DataBufferByte)frame.getRaster().getDataBuffer()).getData();
                for(int i=0;i<FRAMES;i++){render(name,i);stream.write(data);}
            }
            if(proc.waitFor()!=0)throw new IOException("ffmpeg failed");
            var still=new ProcessBuilder("ffmpeg","-v","error","-y","-ss",name.equals("rail")?"3.75":"1.2",
                    "-i",mp4.toString(),"-vf","scale=640:360:flags=lanczos","-frames:v","1","-quality","92",
                    webp.toString()).inheritIO().start();
            if(still.waitFor()!=0)throw new IOException("ffmpeg still failed");
            System.out.println(name+" "+Files.size(mp4)+" bytes");
        }
    }
}
