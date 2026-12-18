package xyz.etworks.studio.viewport;

import xyz.etworks.studio.core.StudioTheme;
import javax.swing.JPanel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Headless-safe, interactive CPU mesh preview used by the cuboid modeler. */
public final class ModelPreviewPanel extends JPanel {
    public record Box(String name, double x, double y, double z, double width, double height, double depth,
                      double rotationX, double rotationY, double rotationZ, boolean mirrored) {}
    private record Point(double x, double y, double depth) {}
    private record Face(Point[] points, double depth, Color color) {}
    private volatile List<Box> boxes = List.of();
    private volatile BufferedImage texture;
    private volatile StudioTheme theme = StudioTheme.ROSE_DARK;
    private double yaw = Math.PI / 4, pitch = Math.atan(1 / Math.sqrt(2));
    private int lastX, lastY;

    public ModelPreviewPanel() {
        setOpaque(true); setBackground(Color.decode(theme.background()));
        addMouseListener(new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { lastX = e.getX(); lastY = e.getY(); requestFocusInWindow(); }
        });
        addMouseMotionListener(new MouseAdapter() {
            @Override public void mouseDragged(MouseEvent e) {
                yaw += (e.getX() - lastX) * .01; pitch = Math.max(-1.3, Math.min(1.3, pitch + (e.getY() - lastY) * .01));
                lastX = e.getX(); lastY = e.getY(); repaint();
            }
        });
    }

    public void setBoxes(List<Box> boxes) { this.boxes = boxes == null ? List.of() : List.copyOf(boxes); repaint(); }
    public void setTexture(BufferedImage image) { texture = image; repaint(); }
    public void setTheme(StudioTheme next) { theme = next; setBackground(Color.decode(next.background())); repaint(); }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int w = getWidth(), h = getHeight();
        g.setColor(Color.decode(theme.surface())); g.fillRect(0, 0, w, h);
        drawGrid(g, w, h);
        List<Face> visible = new ArrayList<>();
        for (Box box : boxes) addFaces(box, w, h, visible);
        visible.sort(Comparator.comparingDouble(Face::depth));
        for (Face face : visible) {
            Polygon polygon = new Polygon();
            for (Point point : face.points()) polygon.addPoint((int)Math.round(point.x()), (int)Math.round(point.y()));
            if (face.color() == null && texture != null) {
                Rectangle bounds = polygon.getBounds();
                g.setPaint(new TexturePaint(texture, new Rectangle(bounds.x, bounds.y,
                    Math.max(1, texture.getWidth()), Math.max(1, texture.getHeight()))));
            } else g.setColor(face.color());
            g.fillPolygon(polygon); g.setColor(Color.decode(theme.text())); g.setStroke(new BasicStroke(1.2f)); g.drawPolygon(polygon);
        }
        g.setColor(Color.decode(theme.text()));
        g.drawString("Drag to orbit · CPU mesh preview · " + boxes.size() + " cuboids", 12, 20);
        g.dispose();
    }

    private void addFaces(Box box, int w, int h, List<Face> output) {
        List<Point> points = new ArrayList<>(8);
        double cx = box.x() + box.width() / 2, cy = box.y() + box.height() / 2, cz = box.z() + box.depth() / 2;
        for (int i = 0; i < 8; i++) {
            double x = cx + ((i & 1) == 0 ? -box.width() / 2 : box.width() / 2);
            double y = cy + ((i & 2) == 0 ? -box.height() / 2 : box.height() / 2);
            double z = cz + ((i & 4) == 0 ? -box.depth() / 2 : box.depth() / 2);
            double[] rotated = rotate(x - cx, y - cy, z - cz, box.rotationX(), box.rotationY(), box.rotationZ());
            points.add(project(cx + rotated[0], cy + rotated[1], cz + rotated[2], w, h));
        }
        int[][] faces = {{0,2,6,4},{1,5,7,3},{0,1,3,2},{4,6,7,5},{0,4,5,1},{2,3,7,6}};
        Color[] colors = {new Color(0x76568E), new Color(0x593E70), new Color(0x3F3150),
            new Color(0xDB78B3), new Color(0x7E5A97), null};
        for (int i = 0; i < faces.length; i++) {
            double depth = 0;
            for (int index : faces[i]) depth += points.get(index).depth();
            Point[] polygon = new Point[4];
            for (int j = 0; j < 4; j++) polygon[j] = points.get(faces[i][j]);
            output.add(new Face(polygon, depth / 4, colors[i]));
        }
    }
    private Point project(double x, double y, double z, int w, int h) {
        double rx = x * Math.cos(yaw) - z * Math.sin(yaw);
        double rz = x * Math.sin(yaw) + z * Math.cos(yaw);
        double py = y * Math.cos(pitch) - rz * Math.sin(pitch);
        double depth = y * Math.sin(pitch) + rz * Math.cos(pitch);
        double scale = Math.max(1, Math.min(w, h) / 25.0);
        return new Point(w / 2.0 + rx * scale, h / 2.0 - py * scale, depth);
    }
    private static double[] rotate(double x, double y, double z, double rx, double ry, double rz) {
        double a = Math.toRadians(rx), b = Math.toRadians(ry), c = Math.toRadians(rz);
        double y1 = y * Math.cos(a) - z * Math.sin(a), z1 = y * Math.sin(a) + z * Math.cos(a);
        double x2 = x * Math.cos(b) + z1 * Math.sin(b), z2 = -x * Math.sin(b) + z1 * Math.cos(b);
        return new double[]{x2 * Math.cos(c) - y1 * Math.sin(c), x2 * Math.sin(c) + y1 * Math.cos(c), z2};
    }
    private void drawGrid(Graphics2D g, int w, int h) {
        g.setColor(new Color(Color.decode(theme.orchid()).getRed(), Color.decode(theme.orchid()).getGreen(),
            Color.decode(theme.orchid()).getBlue(), 55));
        int centerX = w / 2, centerY = h / 2;
        for (int i = -10; i <= 10; i++) {
            g.drawLine(centerX + i * 24, centerY + 120, centerX + i * 12, centerY);
            g.drawLine(centerX - 120, centerY + i * 12, centerX + 120, centerY + i * 12);
        }
    }
}
