package org.echoreborn.preview;

import org.echoreborn.display.core.ui.Painter;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.io.File;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

/** Java2D implementation of {@link Painter} for desktop/CI previews. */
public final class AwtPainter implements Painter {
    private final Graphics2D g;
    private final Map<Weight, Font> fonts = new HashMap<>();
    private final Deque<Object[]> stack = new ArrayDeque<>();

    public AwtPainter(Graphics2D g, File fontDir) throws Exception {
        this.g = g;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        fonts.put(Weight.LIGHT, Font.createFont(Font.TRUETYPE_FONT, new File(fontDir, "jost-300.ttf")));
        fonts.put(Weight.REGULAR, Font.createFont(Font.TRUETYPE_FONT, new File(fontDir, "jost-400.ttf")));
        fonts.put(Weight.MEDIUM, Font.createFont(Font.TRUETYPE_FONT, new File(fontDir, "jost-500.ttf")));
    }

    private void color(int c) {
        g.setColor(new Color(c, true));
    }

    private void stroke(float w) {
        g.setStroke(new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
    }

    @Override public void fillRect(float l, float t, float r, float b, int c) {
        color(c);
        g.fill(new Rectangle2D.Float(l, t, r - l, b - t));
    }

    @Override public void fillRoundRect(float l, float t, float r, float b, float rad, int c) {
        color(c);
        g.fill(new RoundRectangle2D.Float(l, t, r - l, b - t, rad * 2, rad * 2));
    }

    @Override public void strokeRoundRect(float l, float t, float r, float b, float rad, float w, int c) {
        color(c);
        stroke(w);
        g.draw(new RoundRectangle2D.Float(l, t, r - l, b - t, rad * 2, rad * 2));
    }

    @Override public void line(float x1, float y1, float x2, float y2, float w, int c) {
        color(c);
        stroke(w);
        g.draw(new Line2D.Float(x1, y1, x2, y2));
    }

    @Override public void circle(float cx, float cy, float r, float w, int c) {
        color(c);
        Shape s = new Ellipse2D.Float(cx - r, cy - r, r * 2, r * 2);
        if (w <= 0) g.fill(s); else { stroke(w); g.draw(s); }
    }

    @Override public void arc(float cx, float cy, float r, float start, float sweep, float w, int c) {
        color(c);
        stroke(w);
        // Java2D angles are counter-clockwise; ours are clockwise like Android.
        g.draw(new Arc2D.Float(cx - r, cy - r, r * 2, r * 2, -start, -sweep, Arc2D.OPEN));
    }

    @Override public void poly(float[] xy, boolean closed, float w, int c) {
        Path2D.Float path = new Path2D.Float();
        path.moveTo(xy[0], xy[1]);
        for (int i = 2; i < xy.length; i += 2) path.lineTo(xy[i], xy[i + 1]);
        if (closed || w <= 0) path.closePath();
        color(c);
        if (w <= 0) g.fill(path); else { stroke(w); g.draw(path); }
    }

    private Font font(float size, Weight w, float tracking) {
        Map<TextAttribute, Object> attrs = new HashMap<>();
        attrs.put(TextAttribute.SIZE, size);
        attrs.put(TextAttribute.TRACKING, tracking);
        attrs.put(TextAttribute.KERNING, TextAttribute.KERNING_ON);
        return fonts.get(w).deriveFont(attrs);
    }

    @Override public void text(String s, float x, float baseline, float size, Weight w, int c, int align, float tracking) {
        Font f = font(size, w, tracking);
        g.setFont(f);
        float width = measure(s, size, w, tracking);
        float dx = align == CENTER ? -width / 2 : align == RIGHT ? -width : 0;
        color(c);
        g.drawString(s, x + dx, baseline);
    }

    @Override public float measure(String s, float size, Weight w, float tracking) {
        if (s.isEmpty()) return 0;
        Font f = font(size, w, tracking);
        return (float) f.getStringBounds(s, g.getFontRenderContext()).getWidth();
    }

    @Override public void save() {
        stack.push(new Object[]{g.getTransform(), g.getClip()});
    }

    @Override public void clip(float l, float t, float r, float b) {
        g.clip(new Rectangle2D.Float(l, t, r - l, b - t));
    }

    @Override public void translate(float dx, float dy) {
        g.translate(dx, dy);
    }

    @Override public void restore() {
        Object[] s = stack.pop();
        g.setTransform((AffineTransform) s[0]);
        g.setClip((Shape) s[1]);
    }
}
