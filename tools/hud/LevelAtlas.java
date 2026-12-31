import java.awt.*;
import java.awt.font.*;
import java.awt.geom.*;
import java.awt.image.*;
import java.io.*;
import javax.imageio.ImageIO;

/** Generate the two native HUD sizes from the pack font. */
public class LevelAtlas {
    static Font font;
    static void color(Graphics2D g, int rgb) { g.setColor(new Color(rgb)); }
 static void letters(Graphics2D g,String t,double y,int ht,int max,int c,int edge,float sw,float fw){
 var f=font.deriveFont(44f);
 if(t.equals("LEVEL"))f=f.deriveFont(java.util.Map.of(java.awt.font.TextAttribute.TRACKING,.04f));
 var path=f.createGlyphVector(g.getFontRenderContext(),t).getOutline();
 var b=path.getBounds2D();var tr=new java.awt.geom.AffineTransform();
 tr.translate(0,y);tr.scale(Math.min(ht/b.getHeight(),max/b.getWidth()),ht/b.getHeight());tr.translate(-b.getCenterX(),-b.getCenterY());
 var p=tr.createTransformedShape(path);
 if(sw>0){color(g,edge);g.setStroke(new BasicStroke(sw,1,1));g.draw(p);}
 color(g,c);g.fill(p);if(fw>0){g.setStroke(new BasicStroke(fw,1,1));g.draw(p);}
 }

    static void badge(Graphics2D g, String t, int stage) {
        int ink = 0x113147;
        g.setColor(new Color(16,44,57,175));
        g.fillRoundRect(-28,-43,56,20,10,10);
        letters(g,"LEVEL",-33,10,54,0xe1ffff,ink,0,.25f);
        int height = new int[]{30,34,32,31}[stage];
        int width = stage==0 ? 48 : 55;
        int fill = new int[]{0x83ffe6,0xffffff,0xffed75,0xffed75}[stage];
        letters(g,t,2,height,width,ink,ink,6,1.5f);
        letters(g,t,0,height,width,fill,ink,5,1.4f);
    }

    static void atlas(File dir, int scale) throws IOException {
        int w = 26 * scale, h = 24 * scale;
        var digits = new BufferedImage(20*w,20*h,BufferedImage.TYPE_INT_ARGB);
        for(int i=0;i<400;i++){
            int x=i%20*w,y=i/20*h;
            var g=digits.createGraphics();
            g.translate(x+w/2,y+16*scale);
            g.scale(scale/3.0,scale/3.0);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            badge(g,Integer.toString(i%100),i/100);
            g.dispose();
            // Preserve the advance without showing the last column.
            digits.setRGB(x+w-1,y,0x01ffffff);
        }
        for(int i=0;i<400;i++) for(int y=0;y<h;y++) for(int x=0;x<w;x++){
            if(x>0 && x<w-1 && y>0 && y<h-1) continue;
            if((digits.getRGB(i%20*w+x,i/20*h+y)>>>24)>25)throw new AssertionError(i);
        }
        ImageIO.write(digits,"png",new File(dir,scale==2?"hud_level.png":"hud_level_3.png"));
    }
    static void sparkle(Graphics2D g,int frame) {
        double t=(frame-1)/10.;
        double strength=Math.exp(-4.6*t);
        g.setPaint(new RadialGradientPaint(52,32,30,new float[]{0,.62f,1},new Color[]{new Color(255,255,213,(int)(226*strength)),new Color(255,215,64,(int)(194*strength)),new Color(255,220,64,0)}));
        g.fillRect(0,0,104,64);
        for(int j=0;j<10;j++){
            double phase=t-j%3*.055;
            if(phase<=0)continue;
            double a=(j+.22)*Math.PI/5,reach=12+36*(1-Math.pow(1-phase,3));
            int x=(int)Math.round(52+Math.cos(a)*reach);
            int y=(int)Math.round(32+Math.sin(a)*reach*.24-phase*6);
            int r=(int)Math.round((j%2==0?7:5)*Math.sin(Math.min(1,phase*2.4)*Math.PI*.5)*(1-phase));
            if(r<1 || (Math.abs(x-52)<17 && y<10))continue;
            g.setColor(new Color(j%2==0?0xffe877:0xfffee5));
            g.fillRect(x-1,y-r,2,r*2);g.fillRect(x-r,y-1,r*2,2);
            if(r>4)g.fillRect(x-2,y-2,4,4);
        }
    }
    public static void main(String[] args)throws Exception{
        font=Font.createFont(0,new File(args[0]));
        atlas(new File(args[1]),2);
        atlas(new File(args[1]),3);
        var fx=new BufferedImage(11*104,64,2);
        for(int i=0;i<11;i++){
            var g=fx.createGraphics();g.translate(i*104,0);g.clipRect(0,0,104,64);
            if(i>0)sparkle(g,i);
            g.dispose();fx.setRGB(i*104+103,0,0x01ffffff);
        }
        for(int x=0;x<fx.getWidth();x++) for(int y:new int[]{0,1,62,63}) if((fx.getRGB(x,y)>>>24)>25) throw new AssertionError(x);
        ImageIO.write(fx,"png",new File(args[1],"hud_level_fx.png"));
    }
}
