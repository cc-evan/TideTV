// TideTV 1.4.0. A looping, procedurally drawn night sky. Run with JDK 17 and FFmpeg.
import java.io.*;
import java.nio.file.*;
import java.util.Random;
import static java.lang.Math.*;

class Aurora {
    static final int W=768,H=432,HORIZON=328,F=60;
    static final double TAU=2*PI;
    static final Random random=new Random(4137);
    static final int[] stars=new int[W*H], ridge=new int[W], woods=new int[W];
    static int clamp(double c){return min(255,max(0,(int)c));}
    static int color(double r,double g,double b){return (clamp(r)<<16)|(clamp(g)<<8)|clamp(b);}
    static double peak(double x,double center,double width) {
        return exp(-pow(abs((x-center)/width),1.35));
    }
    static {
        for(int j=0;j<790;j++){
            int x=random.nextInt(W),y=random.nextInt(HORIZON-68);
            stars[y*W+x]=20+(int)(210*pow(random.nextDouble(),3));
        }
        for(int x=0;x<W;x++){
            double d=x/(double)W;
            double shape=peak(d,.87,.113)*87+peak(d,.69,.075)*51+peak(d,.03,.18)*45;
            ridge[x]=(int)(303-shape-6*cos(d*41)-4*sin(d*105)-2*sin(d*305)-random.nextInt(3));
            woods[x]=(int)(319-21*peak(d,.08,.14)-17*peak(d,.93,.145)-4*cos(d*28)-random.nextInt(4));
        }
    }
    public static void main(String[] args) throws Exception {
        Path file=Path.of(args.length==0?"app/src/main/assets/gallery/north.gif":args[0]);
        Files.createDirectories(file.toAbsolutePath().getParent());
        Process p=new ProcessBuilder("ffmpeg","-y","-v","error","-f","rawvideo","-pix_fmt","rgb24",
            "-s",W+"x"+H,"-r","10","-i","pipe:0","-filter_complex",
            "[0:v]scale=640:360:flags=lanczos,split[a][b];[a]palettegen=stats_mode=full:reserve_transparent=1[p];[b][p]paletteuse=dither=bayer:bayer_scale=5:diff_mode=rectangle",
            "-loop","0",file.toString()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        int[] pixels=new int[W*H];
        byte[] rgb=new byte[W*H*3];
        try(OutputStream out=new BufferedOutputStream(p.getOutputStream())){
            for(int i=0;i<F;i++){
                double t=TAU*i/F;
                for(int x=0;x<W;x++){
                    double u=x/(double)W;
                    double wave=157+45*sin(4.3*u)+34*cos(10*u-1+.28*sin(t))+14*cos(16*u+.55*cos(t));
                    double strength=(.48+.48*sin(u*6.2-2+.5*sin(t)))*(.8+.2*cos(u*37+t));
                    strength+=.52*peak(u,.76+.025*cos(t),.24);
                    double tex=.91+.05*sin(127*u+t)+.03*cos(u*377+cos(t))+.05*sin(u*60-t);
                    for(int y=0;y<HORIZON;y++){
                        double d=y/(double)HORIZON;
                        double r=4+47*d*d,g=7+58*d*d,b=26+82*d;
                        double ray=y-wave;
                        double band=exp(ray<0?ray/52:-ray/9)*strength*tex;
                        double broad=exp(-pow((ray+18)/81,2))*strength;
                        double curl=exp(-abs(ray+46+18*sin(12*u+t))/30)*strength;
                        r+=band*33+broad*32+curl*69;
                        g+=band*145+broad*58+curl*4;
                        b+=band*94+broad*82+curl*63;
                        double f=stars[y*W+x]*(.80+.20*sin(t*2+x+y))*(1-d*.45);
                        double moon=hypot(x-603,y-71);
                        double halo=exp(-moon/14);
                        f+=halo*80;
                        if(moon<15 && hypot(x-609,y-66)>14.5)f=230;
                        r+=f;g+=f;b+=f;
                        if(y>=ridge[x]){
                            double snow=sin(.86*x+.75*y)+cos(.19*x+.27*y)+sin(.03*x+.13*y);
                            double light=(y-ridge[x])<(6+snow*4)?22+10*snow:0;
                            r=19+light;g=26+light;b=56+light;
                        }
                        if(y>=woods[x]){r=8;g=13;b=29;}
                        if(y>=HORIZON-2){r=15;g=24;b=44;}
                        pixels[y*W+x]=color(r,g,b);
                    }
                }
                for(int y=HORIZON;y<H;y++){
                    int v=y-HORIZON;
                    for(int x=0;x<W;x++){
                        double ripple=sin(y*2.3+x*.044+t*2)+.6*sin(y*7-x*.03-t);
                        int sy=HORIZON-1-max(0,(int)(v*1.88+ripple*(1+v*.1)));
                        int c=pixels[sy*W+x];
                        double k=.55-.15*v/100+.055*ripple;
                        pixels[y*W+x]=color((c>>16)*k+1,((c>>8)&255)*k+4,(c&255)*k+11);
                    }
                }
                int pos=0;
                for(int c:pixels){rgb[pos++]=(byte)(c>>16);rgb[pos++]=(byte)(c>>8);rgb[pos++]=(byte)c;}
                out.write(rgb);
            }
        }
        if(p.waitFor()!=0)throw new IOException("FFmpeg encoding failed");
    }
}
