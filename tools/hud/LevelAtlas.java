import java.awt.*;
import java.awt.font.*;
import java.awt.geom.*;
import java.awt.image.*;
import java.io.*;
import javax.imageio.ImageIO;

/** Build with the pack's Pretendard font, using two source pixels per GUI unit. */
public class LevelAtlas {
    static Font font;
    static void draw(Graphics2D g, String value, float size, double center, int width, int height, int rgb) {
        var glyph = font.deriveFont(size).createGlyphVector(g.getFontRenderContext(), value).getOutline();
        var b = glyph.getBounds2D();
        var m = new AffineTransform();
        m.translate(26, center);
        m.scale(Math.min(1, width / b.getWidth()), Math.min(1,height / b.getHeight()));
        m.translate(-b.getCenterX(),-b.getCenterY());
        var shape=m.createTransformedShape(glyph);
        g.setColor(new Color(0x142021));
        g.setStroke(new BasicStroke(5.6f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
        g.draw(shape);
        g.setColor(new Color(rgb));
        g.fill(shape);g.setStroke(new BasicStroke(value.equals("LEVEL") ? 0.65f : 1.1f));g.draw(shape);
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
        var digits=new BufferedImage(20*52,20*48,2);
        var fx=new BufferedImage(11*104,64,2);
        for(int i=0;i<400;i++){
            int x=(i%20)*52,y=i/20*48,stage=i/100;
            Graphics2D g=digits.createGraphics();
            g.translate(x,y);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            draw(g,"LEVEL",12.8f,8.5,40,10,0xffffff);
            draw(g,""+(i%100),new float[]{26,31,29,27}[stage],32,stage==0?34:39,stage==0?20:23,new int[]{0xb0ff58,0xffffff,0xffed75,0xffed75}[stage]);
            g.dispose();
            // A nonzero alpha in the last column fixes the glyph advance below the fragment cutoff.
            digits.setRGB(x+51,y,0x01ffffff);
        }
        for(int i=0;i<11;i++){
            var g=fx.createGraphics();g.translate(i*104,0);g.clipRect(0,0,104,64);
            if(i>0)sparkle(g,i);
            g.dispose();fx.setRGB(i*104+103,0,0x01ffffff);
        }
        for(int i=0;i<400;i++)for(int y=0;y<48;y++)for(int x:new int[]{0,1,50,51})
            if((digits.getRGB(i%20*52+x,i/20*48+y)>>>24)>25)throw new AssertionError(i);
        for(int x=0;x<fx.getWidth();x++) for(int y:new int[]{0,1,62,63}) if((fx.getRGB(x,y)>>>24)>25) throw new AssertionError(x);
        ImageIO.write(digits,"png",new File(args[1],"hud_level.png"));
        ImageIO.write(fx,"png",new File(args[1],"hud_level_fx.png"));
    }
}
