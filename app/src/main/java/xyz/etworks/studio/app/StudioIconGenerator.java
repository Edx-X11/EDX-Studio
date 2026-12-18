package xyz.etworks.studio.app;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Java2D implementation of the packaged EDX Studio vector badge for PNG/ICO/ICNS outputs. */
public final class StudioIconGenerator {
    private static final int[] SIZES = {16, 24, 32, 48, 64, 128, 256, 512};

    public List<BufferedImage> images() {
        return Arrays.stream(SIZES).mapToObj(this::render).toList();
    }

    public static void main(String[] args) throws IOException {
        new StudioIconGenerator().writeAll(Path.of(args.length == 0 ? "app/build/generated/icons" : args[0]));
    }

    public void writeAll(Path directory) throws IOException {
        Files.createDirectories(directory);
        List<BufferedImage> icons = images();
        for (int i = 0; i < SIZES.length; i++) {
            ImageIO.write(icons.get(i), "png", directory.resolve("edx-studio-" + SIZES[i] + ".png").toFile());
        }
        writeIco(List.of(icons.get(0), icons.get(2), icons.get(3), icons.get(6)), directory.resolve("edx-studio.ico"));
        writeIcns(icons, directory.resolve("edx-studio.icns"));
    }

    public BufferedImage render(int size) {
        if (size < 1 || size > 4096) throw new IllegalArgumentException("Icon size out of range");
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(size / 512d, size / 512d);
        g.setPaint(new GradientPaint(50, 30, new Color(0x38, 0x2B, 0x48), 460, 480, new Color(0x18, 0x13, 0x1D)));
        g.fillRoundRect(18, 18, 476, 476, 112, 112);
        g.setColor(new Color(0x89, 0x6C, 0x9D));
        g.setStroke(new BasicStroke(8));
        g.drawRoundRect(22, 22, 468, 468, 108, 108);
        g.setColor(new Color(0xC0, 0x84, 0xFC));
        g.setStroke(new BasicStroke(24, BasicStroke.CAP_SQUARE, BasicStroke.JOIN_MITER));
        Path2D left = new Path2D.Float();
        left.moveTo(150, 172); left.lineTo(116, 172); left.lineTo(116, 340); left.lineTo(150, 340);
        g.draw(left);
        Path2D right = new Path2D.Float();
        right.moveTo(362, 172); right.lineTo(396, 172); right.lineTo(396, 340); right.lineTo(362, 340);
        g.draw(right);
        g.setPaint(new GradientPaint(150, 350, new Color(0xF4, 0x72, 0xB6), 360, 150, new Color(0xF9, 0xA8, 0xD4)));
        g.setStroke(new BasicStroke(5));
        Path2D cube = new Path2D.Float();
        cube.moveTo(256, 118); cube.lineTo(368, 183); cube.lineTo(368, 312);
        cube.lineTo(256, 377); cube.lineTo(144, 312); cube.lineTo(144, 183); cube.closePath();
        g.draw(cube);
        Path2D top = new Path2D.Float();
        top.moveTo(144, 183); top.lineTo(256, 248); top.lineTo(368, 183);
        g.draw(top);
        Path2D leftFace = new Path2D.Float();
        leftFace.moveTo(144, 183); leftFace.lineTo(256, 248); leftFace.lineTo(256, 377); leftFace.lineTo(144, 312); leftFace.closePath();
        g.fill(leftFace);
        g.setColor(new Color(0xC0, 0x84, 0xFC, 150));
        Path2D rightFace = new Path2D.Float();
        rightFace.moveTo(256, 248); rightFace.lineTo(368, 183); rightFace.lineTo(368, 312); rightFace.lineTo(256, 377); rightFace.closePath();
        g.fill(rightFace);
        g.dispose();
        return image;
    }

    private static void writeIco(List<BufferedImage> icoImages, Path target) throws IOException {
        List<byte[]> payloads = new ArrayList<>(icoImages.size());
        for (BufferedImage img : icoImages) payloads.add(png(img));
        int count = icoImages.size();
        int headerSize = 6 + count * 16;
        int totalSize = headerSize + payloads.stream().mapToInt(p -> p.length).sum();
        ByteBuffer buf = ByteBuffer.allocate(totalSize).order(ByteOrder.LITTLE_ENDIAN);
        buf.putShort((short) 0);
        buf.putShort((short) 1);
        buf.putShort((short) count);
        int offset = headerSize;
        for (int i = 0; i < count; i++) {
            BufferedImage img = icoImages.get(i);
            byte[] pngBytes = payloads.get(i);
            buf.put((byte) (img.getWidth() >= 256 ? 0 : img.getWidth()));
            buf.put((byte) (img.getHeight() >= 256 ? 0 : img.getHeight()));
            buf.put((byte) 0);
            buf.put((byte) 0);
            buf.putShort((short) 1);
            buf.putShort((short) 32);
            buf.putInt(pngBytes.length);
            buf.putInt(offset);
            offset += pngBytes.length;
        }
        for (byte[] pngBytes : payloads) buf.put(pngBytes);
        Files.write(target, buf.array());
    }

    private static void writeIcns(List<BufferedImage> images, Path target) throws IOException {
        String[] types = {"icp4", "icp5", "icp6", "ic07", "ic08", "ic09"};
        int[] sizes = {16, 32, 64, 128, 256, 512};
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        DataOutputStream chunks = new DataOutputStream(body);
        for (int i = 0; i < types.length; i++) {
            int size = sizes[i];
            byte[] png = png(images.stream().filter(x -> x.getWidth() == size).findFirst().orElseThrow());
            chunks.writeBytes(types[i]);
            chunks.writeInt(png.length + 8);
            chunks.write(png);
        }
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(target))) {
            out.writeBytes("icns");
            out.writeInt(body.size() + 8);
            out.write(body.toByteArray());
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
