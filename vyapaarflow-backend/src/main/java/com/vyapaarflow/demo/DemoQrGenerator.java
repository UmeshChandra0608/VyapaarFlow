package com.vyapaarflow.demo;

import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;

/**
 * Generates a clearly labelled synthetic PNG demo payment QR banner for VyapaarFlow Demo Mart
 * so demo payment reminders demonstrate QR attachment, preview, and manual download safely.
 */
public final class DemoQrGenerator {

    private DemoQrGenerator() {}

    public static byte[] createDemoQrPngBytes() {
        int size = 240;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, size, size);

            // Top banner
            g.setColor(new Color(15, 118, 110));
            g.fillRect(0, 0, size, 28);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
            g.drawString("VYAPAARFLOW DEMO MART", 32, 19);

            // Deterministic finder patterns + synthetic matrix modules
            int originX = 48;
            int originY = 40;
            int cell = 6;
            int modules = 24;
            g.setColor(new Color(15, 23, 42));
            drawFinderBox(g, originX, originY, cell);
            drawFinderBox(g, originX + (modules - 7) * cell, originY, cell);
            drawFinderBox(g, originX, originY + (modules - 7) * cell, cell);

            for (int r = 0; r < modules; r++) {
                for (int c = 0; c < modules; c++) {
                    boolean inFinder = (r < 8 && c < 8)
                            || (r < 8 && c >= modules - 8)
                            || (r >= modules - 8 && c < 8);
                    if (inFinder) continue;
                    int hash = ((r * 31 + c * 17) ^ (r * c + 7)) & 0xFF;
                    if (hash % 3 == 0 || (r == 6 && c % 2 == 0) || (c == 6 && r % 2 == 0)) {
                        g.fillRect(originX + c * cell, originY + r * cell, cell, cell);
                    }
                }
            }

            // Bottom label clearly marking synthetic demo nature
            g.setColor(new Color(180, 83, 9));
            g.fillRect(0, size - 30, size, 30);
            g.setColor(Color.WHITE);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
            g.drawString("DEMO DATA ONLY - SAMPLE QR", 28, size - 11);
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try {
            ImageIO.write(img, "png", baos);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to render demo QR image", ex);
        }
        return baos.toByteArray();
    }

    private static void drawFinderBox(Graphics2D g, int x, int y, int cell) {
        g.fillRect(x, y, 7 * cell, 7 * cell);
        g.setColor(Color.WHITE);
        g.fillRect(x + cell, y + cell, 5 * cell, 5 * cell);
        g.setColor(new Color(15, 23, 42));
        g.fillRect(x + 2 * cell, y + 2 * cell, 3 * cell, 3 * cell);
    }

    public static MultipartFile asMultipartFile(byte[] pngBytes) {
        return new InMemoryPngMultipartFile("file", "demo-mart-qr.png", "image/png", pngBytes);
    }

    private record InMemoryPngMultipartFile(
            String name,
            String originalFilename,
            String contentType,
            byte[] content
    ) implements MultipartFile {

        @Override public String getName() { return name; }
        @Override public String getOriginalFilename() { return originalFilename; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return content == null || content.length == 0; }
        @Override public long getSize() { return content.length; }
        @Override public byte[] getBytes() { return content.clone(); }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(content); }
        @Override public void transferTo(File dest) throws IOException {
            Files.write(dest.toPath(), content);
        }
    }
}
