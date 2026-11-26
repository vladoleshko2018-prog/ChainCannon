import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Turns a folder of numbered PNG frames (build/listing/frames/&lt;name&gt;/ from ./gradlew runListing, captured at 20 per second) into a
 * looping GIF for the Modrinth / CurseForge gallery: every step-th frame, scaled down with box filtering, one shared 256-colour palette
 * (median cut over the whole clip, so colours do not flicker between frames), and pixels that did not change since the previous frame
 * left transparent, which keeps the file small.
 * <p>
 * Run with Java 21:  java tools/FramesToGif.java &lt;frames dir&gt; &lt;out.gif&gt; [width=720] [step=2] [first=0] [last=all]
 */
public class FramesToGif {
    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("usage: java tools/FramesToGif.java <frames dir> <out.gif> [width=720] [step=2] [first=0] [last=all]");
            System.exit(2);
        }
        Path dir = Path.of(args[0]);
        File out = new File(args[1]);
        int width = args.length > 2 ? Integer.parseInt(args[2]) : 720;
        int step = args.length > 3 ? Integer.parseInt(args[3]) : 2;
        int first = args.length > 4 ? Integer.parseInt(args[4]) : 0;
        List<Path> all;
        try (var files = Files.list(dir)) {
            all = files.filter(p -> p.toString().endsWith(".png")).sorted().toList();
        }
        int last = args.length > 5 ? Math.min(all.size() - 1, Integer.parseInt(args[5])) : all.size() - 1;
        List<int[]> frames = new ArrayList<>();
        int w = 0;
        int h = 0;
        for (int i = first; i <= last; i += step) {
            BufferedImage src = ImageIO.read(all.get(i).toFile());
            w = width;
            h = Math.round(src.getHeight() * (float) width / src.getWidth());
            frames.add(scale(src, w, h));
        }
        int[] palette = medianCut(frames, 255);                 // index 255 is kept for "unchanged since the last frame"
        byte[] lut = lookup(palette);
        int delayCs = Math.round(100f * step / 20f);           // frames were captured at 20 per second
        write(out, frames, w, h, palette, lut, delayCs);
        System.out.printf("FramesToGif: %s, %d frames, %dx%d, %d ms each, %d KiB%n", out, frames.size(), w, h, delayCs * 10, out.length() / 1024);
    }

    /** Box-filter downscale to w x h, returning packed RGB. */
    static int[] scale(BufferedImage src, int w, int h) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        int[] in = src.getRGB(0, 0, sw, sh, null, 0, sw);
        int[] outPx = new int[w * h];
        for (int y = 0; y < h; y++) {
            int y0 = y * sh / h;
            int y1 = Math.max(y0 + 1, (y + 1) * sh / h);
            for (int x = 0; x < w; x++) {
                int x0 = x * sw / w;
                int x1 = Math.max(x0 + 1, (x + 1) * sw / w);
                long r = 0, g = 0, b = 0;
                int n = 0;
                for (int yy = y0; yy < y1; yy++) {
                    for (int xx = x0; xx < x1; xx++) {
                        int c = in[yy * sw + xx];
                        r += (c >> 16) & 0xFF;
                        g += (c >> 8) & 0xFF;
                        b += c & 0xFF;
                        n++;
                    }
                }
                outPx[y * w + x] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            }
        }
        return outPx;
    }

    /** Median cut over a sample of every frame's pixels. */
    static int[] medianCut(List<int[]> frames, int colours) {
        List<Integer> sample = new ArrayList<>();
        for (int[] f : frames) {
            for (int i = 0; i < f.length; i += 13) {
                sample.add(f[i]);
            }
        }
        List<int[]> boxes = new ArrayList<>();
        boxes.add(sample.stream().mapToInt(Integer::intValue).toArray());
        while (boxes.size() < colours) {
            int best = -1;
            int bestRange = 0;
            int bestChannel = 0;
            for (int i = 0; i < boxes.size(); i++) {
                int[] box = boxes.get(i);
                if (box.length < 2) {
                    continue;
                }
                for (int ch = 0; ch < 3; ch++) {
                    int shift = 16 - ch * 8;
                    int lo = 255, hi = 0;
                    for (int c : box) {
                        int v = (c >> shift) & 0xFF;
                        lo = Math.min(lo, v);
                        hi = Math.max(hi, v);
                    }
                    int range = (hi - lo) * (int) Math.sqrt(box.length);
                    if (range > bestRange) {
                        bestRange = range;
                        best = i;
                        bestChannel = shift;
                    }
                }
            }
            if (best < 0) {
                break;
            }
            int[] box = boxes.remove(best);
            int shift = bestChannel;
            Integer[] sorted = Arrays.stream(box).boxed().sorted((a, b) -> Integer.compare((a >> shift) & 0xFF, (b >> shift) & 0xFF)).toArray(Integer[]::new);
            int mid = sorted.length / 2;
            boxes.add(Arrays.stream(sorted, 0, mid).mapToInt(Integer::intValue).toArray());
            boxes.add(Arrays.stream(sorted, mid, sorted.length).mapToInt(Integer::intValue).toArray());
        }
        int[] pal = new int[boxes.size()];
        for (int i = 0; i < pal.length; i++) {
            long r = 0, g = 0, b = 0;
            for (int c : boxes.get(i)) {
                r += (c >> 16) & 0xFF;
                g += (c >> 8) & 0xFF;
                b += c & 0xFF;
            }
            int n = Math.max(1, boxes.get(i).length);
            pal[i] = (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
        }
        return pal;
    }

    /** Nearest palette entry for every 6-bit-per-channel colour. */
    static byte[] lookup(int[] pal) {
        byte[] lut = new byte[1 << 18];
        for (int i = 0; i < lut.length; i++) {
            int r = ((i >> 12) & 63) * 4 + 2, g = ((i >> 6) & 63) * 4 + 2, b = (i & 63) * 4 + 2;
            int best = 0;
            int bestD = Integer.MAX_VALUE;
            for (int p = 0; p < pal.length; p++) {
                int dr = r - ((pal[p] >> 16) & 0xFF), dg = g - ((pal[p] >> 8) & 0xFF), db = b - (pal[p] & 0xFF);
                int d = 2 * dr * dr + 4 * dg * dg + 3 * db * db;
                if (d < bestD) {
                    bestD = d;
                    best = p;
                }
            }
            lut[i] = (byte) best;
        }
        return lut;
    }

    static int key(int c) {
        return ((c >> 18) & 63) << 12 | ((c >> 10) & 63) << 6 | ((c >> 2) & 63);
    }

    static void write(File out, List<int[]> frames, int w, int h, int[] palette, byte[] lut, int delayCs) throws IOException {
        byte[] r = new byte[256], g = new byte[256], b = new byte[256];
        for (int i = 0; i < palette.length; i++) {
            r[i] = (byte) (palette[i] >> 16);
            g[i] = (byte) (palette[i] >> 8);
            b[i] = (byte) palette[i];
        }
        IndexColorModel model = new IndexColorModel(8, 256, r, g, b, 255);
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        out.delete();
        try (ImageOutputStream stream = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(stream);
            // the palette goes in as the global colour table (left to itself the writer puts in a default one)
            IIOMetadata streamMeta = writer.getDefaultStreamMetadata(writer.getDefaultWriteParam());
            String streamFormat = streamMeta.getNativeMetadataFormatName();
            IIOMetadataNode streamRoot = (IIOMetadataNode) streamMeta.getAsTree(streamFormat);
            IIOMetadataNode screen = child(streamRoot, "LogicalScreenDescriptor");
            screen.setAttribute("logicalScreenWidth", Integer.toString(w));
            screen.setAttribute("logicalScreenHeight", Integer.toString(h));
            screen.setAttribute("colorResolution", "8");
            screen.setAttribute("pixelAspectRatio", "0");
            IIOMetadataNode table = child(streamRoot, "GlobalColorTable");
            while (table.getFirstChild() != null) {
                table.removeChild(table.getFirstChild());
            }
            table.setAttribute("sizeOfGlobalColorTable", "256");
            table.setAttribute("sortFlag", "FALSE");
            table.setAttribute("backgroundColorIndex", "0");
            for (int i = 0; i < 256; i++) {
                IIOMetadataNode entry = new IIOMetadataNode("ColorTableEntry");
                entry.setAttribute("index", Integer.toString(i));
                entry.setAttribute("red", Integer.toString(r[i] & 0xFF));
                entry.setAttribute("green", Integer.toString(g[i] & 0xFF));
                entry.setAttribute("blue", Integer.toString(b[i] & 0xFF));
                table.appendChild(entry);
            }
            streamMeta.setFromTree(streamFormat, streamRoot);
            writer.prepareWriteSequence(streamMeta);
            byte[] previous = null;
            for (int f = 0; f < frames.size(); f++) {
                int[] px = frames.get(f);
                byte[] idx = new byte[px.length];
                for (int i = 0; i < px.length; i++) {
                    idx[i] = lut[key(px[i])];
                }
                byte[] shown = idx.clone();
                if (previous != null) {
                    for (int i = 0; i < idx.length; i++) {
                        if (idx[i] == previous[i]) {
                            idx[i] = (byte) 255;                      // unchanged: transparent, the previous frame shows through
                        }
                    }
                }
                previous = shown;
                BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_INDEXED, model);
                image.getRaster().setDataElements(0, 0, w, h, idx);
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata meta = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), param);
                String format = meta.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
                for (int i = root.getLength() - 1; i >= 0; i--) {
                    if (root.item(i).getNodeName().equals("LocalColorTable")) {
                        root.removeChild(root.item(i));                   // every frame uses the global palette
                    }
                }
                child(root, "ImageDescriptor").setAttribute("interlaceFlag", "FALSE");
                IIOMetadataNode gce = child(root, "GraphicControlExtension");
                gce.setAttribute("disposalMethod", "doNotDispose");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", f == 0 ? "FALSE" : "TRUE");
                gce.setAttribute("delayTime", Integer.toString(delayCs));
                gce.setAttribute("transparentColorIndex", "255");
                if (f == 0) {
                    IIOMetadataNode apps = child(root, "ApplicationExtensions");
                    IIOMetadataNode app = new IIOMetadataNode("ApplicationExtension");
                    app.setAttribute("applicationID", "NETSCAPE");
                    app.setAttribute("authenticationCode", "2.0");
                    app.setUserObject(new byte[]{1, 0, 0});              // loop forever
                    apps.appendChild(app);
                }
                meta.setFromTree(format, root);
                writer.writeToSequence(new IIOImage(image, null, meta), param);
            }
            writer.endWriteSequence();
        }
    }

    static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (root.item(i).getNodeName().equalsIgnoreCase(name)) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }
}
