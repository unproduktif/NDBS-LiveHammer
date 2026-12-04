import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.nio.file.Files;
import java.util.Base64;
import java.util.Iterator;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;

/** Utilitas gambar bersama untuk Admin & Bidder. */
public final class ImageUtil {
    private ImageUtil() {}

    public static final int MAX_W = 480, MAX_H = 320;
    private static final int MAX_BYTES = 8 * 1024 * 1024;

    /**
     * Baca file gambar -> perkecil (maks 480x320) -> JPEG -> Base64 (aman dikirim lewat TCP 1
     * baris).
     */
    public static String fileToBase64(File file) throws IOException {
        try (InputStream in = Files.newInputStream(file.toPath())) {
            return compress(in);
        }
    }

    /**
     * Modul 2: unduh resource melalui URLConnection, lalu gunakan jalur yang sama dengan file
     * lokal.
     */
    public static String urlToBase64(String address) throws IOException {
        URI uri = URI.create(address);
        if (!"https".equalsIgnoreCase(uri.getScheme()) && !"http".equalsIgnoreCase(uri.getScheme()))
            throw new IOException("Gunakan URL HTTP/HTTPS.");
        HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(7000);
        conn.setInstanceFollowRedirects(false);
        try {
            if (conn.getResponseCode() != 200)
                throw new IOException(
                        "HTTP " + conn.getResponseCode() + "; gunakan URL langsung ke gambar.");
            if (conn.getContentLengthLong() > MAX_BYTES)
                throw new IOException("Ukuran maksimum 8 MB.");
            try (InputStream in = conn.getInputStream()) {
                return compress(in);
            }
        } finally {
            conn.disconnect();
        }
    }

    private static BufferedImage decode(byte[] bytes, long pixelLimit) throws IOException {
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new IOException("Format gambar tidak dikenali.");
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if ((long) reader.getWidth(0) * reader.getHeight(0) > pixelLimit)
                    throw new IOException("Resolusi foto terlalu besar.");
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        }
    }

    private static String compress(InputStream in) throws IOException {
        byte[] bytes = in.readNBytes(MAX_BYTES + 1);
        if (bytes.length > MAX_BYTES) throw new IOException("Ukuran maksimum 8 MB.");
        BufferedImage src = decode(bytes, 16000000);
        double scale =
                Math.min(
                        1.0,
                        Math.min(
                                (double) MAX_W / src.getWidth(), (double) MAX_H / src.getHeight()));
        int w = Math.max(1, (int) (src.getWidth() * scale));
        int h = Math.max(1, (int) (src.getHeight() * scale));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(out, "jpg", bos);
        return Base64.getEncoder().encodeToString(bos.toByteArray());
    }

    public static BufferedImage base64ToImage(String b64) {
        try {
            byte[] data = Base64.getDecoder().decode(b64.trim());
            return decode(data, MAX_W * MAX_H);
        } catch (Exception e) {
            return null;
        }
    }

    /** Ilustrasi papan penawar untuk barang tanpa foto; tetap terbaca saat dipotong ke tengah. */
    public static BufferedImage placeholder(String name, String category, int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        g.setColor(LiveHammerStyle.INK);
        g.fillRect(0, 0, w, h);
        int d = Math.min(w, h) / 2, x = w * 3 / 4, y = h / 2;
        g.setColor(new Color(0x49677F));
        g.drawOval(x - d, y - d, 2 * d, 2 * d);
        g.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, h / 12)));
        g.setColor(LiveHammerStyle.PAPER);
        g.drawString(category == null ? "" : category, w / 16, y);
        g.setFont(g.getFont().deriveFont(Font.PLAIN, Math.max(11, h / 17f)));
        g.drawString("Foto belum tersedia", w / 16, y + h / 10);
        g.rotate(-0.18, x, y);
        g.setColor(LiveHammerStyle.PAPER);
        g.fillRoundRect(x - d / 15, y, d / 7, d, d / 12, d / 12);
        g.fillRoundRect(x - d / 2, y - d / 3, d, 2 * d / 3, d / 4, d / 4);
        g.setColor(LiveHammerStyle.BLUE);
        g.setFont(new Font("Segoe UI", Font.BOLD, d / 3));
        String letters = initials(name);
        g.drawString(letters, x - g.getFontMetrics().stringWidth(letters) / 2, y + d / 9);
        g.dispose();
        return img;
    }

    private static String initials(String name) {
        StringBuilder sb = new StringBuilder();
        for (String w : name.trim().split("\\s+")) {
            if (sb.length() >= 2) break;
            if (!w.isEmpty() && Character.isLetterOrDigit(w.charAt(0)))
                sb.append(Character.toUpperCase(w.charAt(0)));
        }
        return sb.length() == 0 ? "?" : sb.toString();
    }

    /** Lukis gambar memenuhi area (crop tengah, seperti CSS object-fit: cover). */
    public static void paintCover(Graphics2D g, Image img, int x, int y, int w, int h) {
        int iw = img.getWidth(null), ih = img.getHeight(null);
        if (iw <= 0 || ih <= 0) return;
        double s = Math.max((double) w / iw, (double) h / ih);
        int dw = (int) Math.ceil(iw * s), dh = (int) Math.ceil(ih * s);
        Shape old = g.getClip();
        g.clipRect(x, y, w, h);
        hints(g);
        g.drawImage(img, x + (w - dw) / 2, y + (h - dh) / 2, dw, dh, null);
        g.setClip(old);
    }

    public static BufferedImage scaledCover(Image src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        paintCover(g, src, 0, 0, w, h);
        g.dispose();
        return out;
    }

    public static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(
                RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }
}
