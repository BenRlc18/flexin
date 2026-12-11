import java.awt.*; import java.awt.geom.*; import java.awt.image.BufferedImage; import javax.imageio.ImageIO; import java.io.File;
// Icône et bannière Flexin : logo F « Objectif » (halo, anneau, lecture) + nom en Bricolage Grotesque ExtraBold
public class Icons {
  static final Color ACCENT = new Color(0x7C, 0xC4, 0xFF), FOND = new Color(0x07, 0x0B, 0x14);
  static void logo(Graphics2D g, float cx, float cy, float size) {
    float u = size / 112f;
    g.setStroke(new BasicStroke(5 * u)); g.setColor(new Color(124, 196, 255, 110));
    g.draw(new Ellipse2D.Float(cx - 50 * u, cy - 50 * u, 100 * u, 100 * u));
    g.setStroke(new BasicStroke(7 * u)); g.setColor(new Color(124, 196, 255, 180));
    g.draw(new Ellipse2D.Float(cx - 38 * u, cy - 38 * u, 76 * u, 76 * u));
    g.setColor(Color.WHITE); g.fill(new Ellipse2D.Float(cx - 26 * u, cy - 26 * u, 52 * u, 52 * u));
    Path2D p = new Path2D.Float(); p.moveTo(cx - 6 * u, cy - 12 * u); p.lineTo(cx + 12 * u, cy); p.lineTo(cx - 6 * u, cy + 12 * u); p.closePath();
    g.setColor(FOND); g.fill(p);
  }
  static Graphics2D canvas(BufferedImage img, int w, int h) {
    Graphics2D g = img.createGraphics();
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    g.setColor(FOND); g.fillRect(0, 0, w, h);
    g.setPaint(new RadialGradientPaint(new Point2D.Float(w * 0.72f, h * 0.35f), Math.max(w, h) * 0.7f,
        new float[]{0f, 1f}, new Color[]{new Color(124, 196, 255, 60), new Color(124, 196, 255, 0)}));
    g.fillRect(0, 0, w, h);
    return g;
  }
  public static void main(String[] a) throws Exception {
    String r = a[0];
    Font font = Font.createFont(Font.TRUETYPE_FONT, new File(r + "/font/bricolage_extrabold.ttf"));
    // Bannière 320x180
    BufferedImage b = new BufferedImage(320, 180, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = canvas(b, 320, 180);
    logo(g, 72, 90, 84);
    g.setColor(Color.WHITE); g.setFont(font.deriveFont(58f));
    g.drawString("Flexin", 128, 110);
    g.dispose(); ImageIO.write(b, "png", new File(r + "/drawable-xhdpi/banner.png"));
    for (int[] s : new int[][]{{96, 0}, {192, 1}}) {
      BufferedImage i = new BufferedImage(s[0], s[0], BufferedImage.TYPE_INT_ARGB);
      Graphics2D gi = canvas(i, s[0], s[0]);
      logo(gi, s[0] / 2f, s[0] / 2f, s[0] * 0.86f);
      gi.dispose(); ImageIO.write(i, "png", new File(r + (s[1] == 0 ? "/mipmap-xhdpi" : "/mipmap-xxxhdpi") + "/ic_launcher.png"));
    }
  }
}
