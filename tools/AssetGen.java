import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Generates every texture and model of Chain Cannon in vanilla style (16x16 pixel art, vanilla iron/copper/oak/chain palettes, plain JSON
 * item models made of boxes). Original art, made from code; replace any PNG under assets/chaincannon/textures with your own (same size)
 * and it is picked up as is.
 * <p>
 * Run from the project root with Java 21:  java tools/AssetGen.java
 */
public class AssetGen {
    static Path assets;

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args.length > 0 ? args[0] : ".");
        assets = root.resolve("src/main/resources/assets/chaincannon");
        textures();
        models();
        icon(root.resolve("src/main/resources/assets/chaincannon/icon.png"));
        BufferedImage listing = listingIcon();
        writeScaled(listing, 16, root.resolve("release/icon.png"));
        writeScaled(listing, 4, root.resolve("release/icon-128.png"));
        System.out.println("AssetGen: textures and models written to " + assets.toAbsolutePath().normalize() + ", listing icons to release/");
    }

    // ================================================================ palettes (vanilla-like)

    static final int[] IRON = {0x4A4A4A, 0x6E6E6E, 0x8C8C8C, 0xA8A8A8, 0xC8C8C8, 0xDCDCDC};
    static final int[] IRON_DARK = {0x26282C, 0x2E3035, 0x3A3D42, 0x4A4E55, 0x5A5F66, 0x737982};
    static final int[] COPPER = {0x6D3421, 0x9C4529, 0xC15A36, 0xE07B51, 0xF29A74};
    static final int[] WOOD = {0x2F1E0F, 0x3A2412, 0x4A2E17, 0x5C3A1E, 0x6E4626, 0x7E5432};
    static final int[] CHAIN = {0x1E2129, 0x2B2F3A, 0x3D4250, 0x4F5566, 0x6B7287, 0x8990A6};

    // ================================================================ textures

    static void textures() throws IOException {
        Random r = new Random(20261124L);
        write("textures/item/cannon/barrel.png", brushed(IRON, r, 3));
        write("textures/item/cannon/chamber.png", brushed(IRON_DARK, r, 3));
        write("textures/item/cannon/copper.png", hammered(COPPER, r));
        write("textures/item/cannon/grip.png", grain(WOOD, r));
        write("textures/item/cannon/chain_wrap.png", chainWrap(r));
        write("textures/item/hook/hook_iron.png", brushed(IRON_DARK, r, 4));
        write("textures/item/hook/hook_copper.png", hammered(COPPER, r));
        write("textures/item/chain_cannon_icon.png", cannonIcon());
        write("textures/item/grappling_hook_icon.png", hookIcon());
        write("textures/item/chain_extender.png", extenderIcon());
        write("textures/entity/chain_link.png", chainLink(r));
        write("textures/particle/spark_0.png", spark(true));
        write("textures/particle/spark_1.png", spark(false));
    }

    /** Brushed metal: horizontal streaks around the middle tones of the palette. */
    static BufferedImage brushed(int[] pal, Random r, int base) {
        BufferedImage img = img(16, 16);
        for (int y = 0; y < 16; y++) {
            int row = base + (r.nextInt(5) == 0 ? (r.nextBoolean() ? 1 : -1) : 0);
            for (int x = 0; x < 16; x++) {
                int i = clamp(row + (r.nextInt(7) == 0 ? (r.nextBoolean() ? 1 : -1) : 0), 0, pal.length - 1);
                set(img, x, y, pal[i]);
            }
        }
        return img;
    }

    /** Hammered copper: blotches with a few bright speckles, like vanilla copper. */
    static BufferedImage hammered(int[] pal, Random r) {
        BufferedImage img = img(16, 16);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                double n = Math.sin(x * 1.3 + y * 0.7) + Math.cos(y * 1.1 - x * 0.4) + r.nextGaussian() * 0.5;
                int i = n > 1.2 ? 4 : n > 0.2 ? 3 : n > -0.9 ? 2 : 1;
                set(img, x, y, pal[i]);
            }
        }
        return img;
    }

    /** Dark oak grip: vertical grain lines. */
    static BufferedImage grain(int[] pal, Random r) {
        BufferedImage img = img(16, 16);
        int[] col = new int[16];
        for (int x = 0; x < 16; x++) {
            col[x] = 2 + r.nextInt(3);
        }
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int i = col[x] + (r.nextInt(6) == 0 ? -1 : 0) + ((x + y / 5) % 5 == 0 ? -1 : 0);
                set(img, x, y, pal[clamp(i, 0, pal.length - 1)]);
            }
        }
        return img;
    }

    /** Chain wound round the chamber: rows of interlocking links seen from the side. */
    static BufferedImage chainWrap(Random r) {
        BufferedImage img = img(16, 16);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                set(img, x, y, CHAIN[0]);
            }
        }
        for (int row = 0; row < 4; row++) {
            int y0 = row * 4;
            int shift = row % 2 == 0 ? 0 : 2;
            for (int link = 0; link < 4; link++) {
                int x0 = (link * 4 + shift) % 16;
                for (int dx = 0; dx < 4; dx++) {
                    for (int dy = 0; dy < 3; dy++) {
                        boolean hole = (dx == 1 || dx == 2) && dy == 1;
                        boolean corner = (dx == 0 || dx == 3) && (dy == 0 || dy == 2);
                        int c = hole ? CHAIN[0] : corner ? CHAIN[2] : dy == 0 ? CHAIN[5] : dy == 2 ? CHAIN[3] : CHAIN[4];
                        set(img, (x0 + dx) % 16, y0 + dy, c);
                    }
                }
                set(img, (x0 + 1) % 16, y0 + 3, CHAIN[1]);
            }
        }
        return img;
    }

    /** The chain links' texture: left half the side bars (lit edge to dark edge), right half the end bars. */
    static BufferedImage chainLink(Random r) {
        BufferedImage img = img(16, 16);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int xi = x % 8;
                int i = xi < 2 ? 5 : xi < 4 ? 4 : xi < 6 ? 3 : 2;
                if (x >= 8) {
                    i--;
                }
                if (r.nextInt(9) == 0) {
                    i--;
                }
                set(img, x, y, CHAIN[clamp(i, 1, 5)]);
            }
        }
        return img;
    }

    static BufferedImage spark(boolean big) {
        BufferedImage img = img(8, 8);
        int bright = 0xFFFFFF;
        int glow = 0xFFE7B0;
        if (big) {
            for (int y = 3; y <= 4; y++) {
                for (int x = 3; x <= 4; x++) {
                    set(img, x, y, bright);
                }
            }
            for (int[] p : new int[][]{{2, 3}, {2, 4}, {5, 3}, {5, 4}, {3, 2}, {4, 2}, {3, 5}, {4, 5}}) {
                set(img, p[0], p[1], glow);
            }
        } else {
            set(img, 3, 3, bright);
            set(img, 4, 4, bright);
            set(img, 3, 4, glow);
            set(img, 4, 3, glow);
        }
        return img;
    }

    /**
     * The inventory icon: the cannon pointing up and to the right (like vanilla tools). Drawn along the anti-diagonal: t = x - y runs along the
     * barrel, s = x + y across it. A wide chain-wrapped chamber with copper bands, a light iron barrel, a dark muzzle ring, the hook's claws,
     * and a dark oak grip hanging down from the chamber.
     */
    static BufferedImage cannonIcon() {
        BufferedImage img = img(16, 16);
        int[][] grip = {{12, 6, 8}, {13, 5, 7}, {14, 4, 6}, {15, 4, 6}};
        for (int[] g : grip) {
            for (int x = g[1]; x <= g[2]; x++) {
                set(img, x, g[0], x == g[1] ? WOOD[2] : x == g[2] ? WOOD[3] : WOOD[5]);
            }
        }
        set(img, 9, 13, COPPER[2]);
        set(img, 9, 14, COPPER[1]);
        set(img, 8, 14, COPPER[1]);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int s = x + y;
                int t = x - y;
                if (t >= -8 && t <= -1 && s >= 11 && s <= 19) {
                    int across = s - 11;
                    int c;
                    if (t == -8 || t == -1) {
                        c = COPPER[across <= 1 ? 4 : across <= 4 ? 3 : across <= 6 ? 2 : 1];
                    } else if (t >= -6 && t <= -3 && across >= 1 && across <= 7) {
                        c = (across + t) % 2 == 0 ? CHAIN[5] : CHAIN[2];
                    } else {
                        c = IRON_DARK[across <= 1 ? 5 : across <= 4 ? 4 : across <= 6 ? 3 : 2];
                    }
                    set(img, x, y, c);
                } else if (t >= 0 && t <= 9 && s >= 13 && s <= 17) {
                    int c = t == 6 ? COPPER[s <= 14 ? 4 : s == 15 ? 3 : 1] : IRON[s == 13 ? 5 : s == 14 ? 4 : s == 15 ? 4 : s == 16 ? 3 : 1];
                    set(img, x, y, c);
                } else if ((t == 10 || t == 11) && s >= 12 && s <= 18) {
                    set(img, x, y, IRON_DARK[s <= 13 ? 5 : s >= 17 ? 2 : 4]);
                } else if (t >= 12 && t <= 14 && (s == 11 || s == 12 || s == 15 || s == 18 || s == 19)) {
                    set(img, x, y, IRON_DARK[t == 14 ? 5 : 4]);
                }
            }
        }
        return edges(img);
    }

    /** The grappling hook icon: shaft with an eye at the bottom left, a copper collar, a crossbar of claws at the top right. */
    static BufferedImage hookIcon() {
        BufferedImage img = img(16, 16);
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int s = x + y;
                int t = x - y;
                if (t >= -7 && t <= 6 && s >= 14 && s <= 16) {
                    int c = t == 0 || t == 1 ? COPPER[s == 14 ? 4 : s == 15 ? 3 : 1] : IRON_DARK[s == 14 ? 5 : s == 15 ? 4 : 2];
                    set(img, x, y, c);
                } else if ((t == 7 || t == 8) && s >= 9 && s <= 21) {
                    set(img, x, y, IRON_DARK[t == 7 ? 5 : 3]);
                } else if ((t == 5 || t == 6) && (s == 9 || s == 10 || s == 20 || s == 21)) {
                    set(img, x, y, IRON_DARK[5]);
                } else if (t >= 9 && t <= 11 && s == 15) {
                    set(img, x, y, IRON[t == 11 ? 5 : 4]);
                } else if (t >= -11 && t <= -8 && s >= 13 && s <= 17 && !(t >= -10 && t <= -9 && s >= 14 && s <= 16)) {
                    set(img, x, y, IRON_DARK[4]);
                }
            }
        }
        return edges(img);
    }

    /** The chain extender: a spool of chain between two iron flanges with a copper hub, seen at a slant. */
    static BufferedImage extenderIcon() {
        BufferedImage img = img(16, 16);
        // flanges: two upright ovals, left and right
        for (int y = 2; y <= 13; y++) {
            for (int x = 0; x < 16; x++) {
                double dy = (y - 7.5) / 5.6;
                for (int cx : new int[]{3, 12}) {
                    double dx = (x - cx) / 2.2;
                    if (dx * dx + dy * dy <= 1.0) {
                        boolean rim = dx * dx + dy * dy > 0.55;
                        set(img, x, y, rim ? IRON[y < 6 ? 4 : y < 10 ? 3 : 2] : IRON_DARK[4]);
                    }
                }
            }
        }
        // the wound chain between them: rows of links
        for (int y = 4; y <= 11; y++) {
            for (int x = 5; x <= 10; x++) {
                int phase = (x + (y / 2) * 2) % 4;
                int c = y % 2 == 0 ? (phase < 2 ? CHAIN[5] : CHAIN[3]) : (phase == 1 || phase == 2 ? CHAIN[1] : CHAIN[4]);
                set(img, x, y, c);
            }
        }
        // copper hubs and a loose end of chain hanging down
        set(img, 3, 7, COPPER[3]);
        set(img, 3, 8, COPPER[2]);
        set(img, 12, 7, COPPER[3]);
        set(img, 12, 8, COPPER[2]);
        for (int y = 12; y <= 15; y++) {
            set(img, 8, y, y % 2 == 0 ? CHAIN[5] : CHAIN[3]);
        }
        set(img, 7, 13, CHAIN[2]);
        set(img, 9, 15, CHAIN[2]);
        return edges(img);
    }

    /** Darkens every pixel next to transparency, the way vanilla item sprites shade their rims. */
    static BufferedImage edges(BufferedImage img) {
        BufferedImage out = img(img.getWidth(), img.getHeight());
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int argb = img.getRGB(x, y);
                if ((argb >>> 24) == 0) {
                    continue;
                }
                boolean rim = alpha0(img, x - 1, y) || alpha0(img, x + 1, y) || alpha0(img, x, y - 1) || alpha0(img, x, y + 1);
                out.setRGB(x, y, rim ? darken(argb, 0.62) : argb);
            }
        }
        return out;
    }

    static void icon(Path file) throws IOException {
        BufferedImage small = cannonIcon();
        BufferedImage img = img(128, 128);
        for (int y = 0; y < 128; y++) {
            for (int x = 0; x < 128; x++) {
                double d = Math.max(Math.abs(x - 63.5), Math.abs(y - 63.5));
                if (d < 60) {
                    int shade = 0x6B6B6B + ((x / 8 + y / 8) % 2 == 0 ? 0x050505 : 0);
                    img.setRGB(x, y, 0xFF000000 | shade);
                }
            }
        }
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = small.getRGB(x, y);
                if ((argb >>> 24) == 0) {
                    continue;
                }
                for (int dy = 0; dy < 7; dy++) {
                    for (int dx = 0; dx < 7; dx++) {
                        img.setRGB(8 + x * 7 + dx, 8 + y * 7 + dy, argb);
                    }
                }
            }
        }
        Files.createDirectories(file.getParent());
        ImageIO.write(img, "png", file.toFile());
    }

    static final int[] SKY = {0x7DA7F5, 0x89B1F8, 0x96BBFA, 0xA4C5FC, 0xB2CFFD};
    static final int[] STONE = {0x5E5E5E, 0x6B6B6B, 0x777777, 0x828282, 0x8F8F8F};
    static final int[] GRASS = {0x4C8A2E, 0x5D9B3A, 0x6FB04B, 0x7FC05A};
    static final int[] DIRT = {0x5E4029, 0x6E4C32, 0x7D5A3C, 0x8B6646};

    /**
     * The listing icon (Modrinth, CurseForge): a 32x32 pixel-art scene, scaled up without smoothing. The cannon sits on grass at the
     * bottom left and its chain runs up to a hook bitten into the grassy top of a stone cliff, under a banded sky. Rounded corners.
     */
    static BufferedImage listingIcon() {
        Random r = new Random(32L);
        BufferedImage img = img(32, 32);
        for (int y = 0; y < 32; y++) {
            for (int x = 0; x < 32; x++) {
                set(img, x, y, SKY[Math.min(4, y / 6)]);
            }
        }
        // the cliff: grass top, two rows of dirt, stone below
        for (int y = 9; y < 32; y++) {
            for (int x = 21; x < 32; x++) {
                int edge = x == 21 ? 1 : 0;
                int c = y == 9 ? GRASS[2 + r.nextInt(2) - edge] : y == 10 ? (r.nextInt(3) == 0 ? GRASS[0] : DIRT[2])
                        : y <= 12 ? DIRT[1 + r.nextInt(3) - edge] : STONE[Math.max(0, 1 + r.nextInt(4) - edge * 2)];
                set(img, x, y, c);
            }
        }
        // the ground under the cannon
        for (int y = 28; y < 32; y++) {
            for (int x = 0; x < 21; x++) {
                set(img, x, y, y == 28 ? GRASS[1 + r.nextInt(3)] : y == 29 && r.nextInt(3) == 0 ? GRASS[0] : DIRT[r.nextInt(4)]);
            }
        }
        // the chain, from the muzzle up to the hook: alternating bright and dark links
        for (int i = 0; i <= 6; i++) {
            set(img, 15 + i, 15 - i, i % 2 == 0 ? CHAIN[5] : CHAIN[2]);
            if (i % 2 == 1) {
                set(img, 16 + i, 15 - i, CHAIN[3]);
            }
        }
        // the hook: shaft into the grass, claws spread on top
        set(img, 22, 8, IRON_DARK[4]);
        set(img, 23, 7, IRON_DARK[5]);
        set(img, 22, 7, COPPER[3]);
        set(img, 21, 6, IRON_DARK[4]);
        set(img, 24, 8, IRON_DARK[3]);
        set(img, 21, 8, IRON_DARK[2]);
        set(img, 23, 9, IRON_DARK[2]);
        // the cannon, its muzzle at the start of the chain
        BufferedImage cannon = cannonIcon();
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                int argb = cannon.getRGB(x, y);
                if ((argb >>> 24) != 0) {
                    img.setRGB(1 + x + 0, 13 + y, argb);
                }
            }
        }
        // rounded corners
        int[][] cut = {{0, 0}, {1, 0}, {0, 1}};
        for (int[] c : cut) {
            for (int[] m : new int[][]{{c[0], c[1]}, {31 - c[0], c[1]}, {c[0], 31 - c[1]}, {31 - c[0], 31 - c[1]}}) {
                img.setRGB(m[0], m[1], 0);
            }
        }
        return img;
    }

    static void writeScaled(BufferedImage src, int scale, Path file) throws IOException {
        BufferedImage out = img(src.getWidth() * scale, src.getHeight() * scale);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) {
                out.setRGB(x, y, src.getRGB(x / scale, y / scale));
            }
        }
        Files.createDirectories(file.getParent());
        ImageIO.write(out, "png", file.toFile());
    }

    // ================================================================ models

    record Box(double[] from, double[] to, String tex, String axis, double angle, double[] origin) {
        static Box of(String tex, double x0, double y0, double z0, double x1, double y1, double z1) {
            return new Box(new double[]{x0, y0, z0}, new double[]{x1, y1, z1}, tex, null, 0, null);
        }

        Box rot(String axis, double angle, double ox, double oy, double oz) {
            return new Box(from, to, tex, axis, angle, new double[]{ox, oy, oz});
        }
    }

    /** Cannon geometry: the barrel runs along Z, the muzzle at the north side (z = 0), the grip under the back. */
    static List<Box> cannon(boolean loaded) {
        List<Box> b = new ArrayList<>();
        b.add(Box.of("barrel", 6.5, 8.5, 0.5, 9.5, 11.5, 9));
        b.add(Box.of("chamber", 6, 8, 0, 10, 12, 1.25));
        b.add(Box.of("copper", 6.25, 8.25, 2.5, 9.75, 11.75, 3.5));
        b.add(Box.of("chamber", 5.75, 7.75, 9, 10.25, 12.25, 15));
        b.add(Box.of("chain_wrap", 5.5, 7.5, 10, 10.5, 12.5, 13.75));
        b.add(Box.of("copper", 5.6, 7.6, 9, 10.4, 12.4, 9.75));
        b.add(Box.of("copper", 5.6, 7.6, 14.25, 10.4, 12.4, 15));
        b.add(Box.of("chamber", 6.75, 8.75, 15, 9.25, 11.25, 16));
        b.add(Box.of("grip", 7, 2, 12.5, 9, 8, 15.5).rot("x", -22.5, 8, 8, 14));
        b.add(Box.of("copper", 6.75, 1.25, 12.25, 9.25, 2.25, 15.75).rot("x", -22.5, 8, 8, 14));
        b.add(Box.of("copper", 7.5, 6, 10, 8.5, 6.75, 12.75));
        b.add(Box.of("copper", 7.5, 6, 10, 8.5, 8, 10.75));
        b.add(Box.of("chamber", 7.75, 6.75, 11.5, 8.25, 8, 12));
        b.add(Box.of("copper", 7.5, 12.25, 10.25, 8.5, 14, 11));
        b.add(Box.of("copper", 7.5, 12.25, 13.5, 8.5, 14, 14.25));
        b.add(Box.of("grip", 7.5, 14, 10.25, 8.5, 14.75, 14.25));
        if (loaded) {
            b.addAll(hookAt(-3.5, 10));
        }
        return b;
    }

    /** The hook sitting in the muzzle: shaft into the barrel, crossed claws in front. */
    static List<Box> hookAt(double zFront, double yc) {
        List<Box> b = new ArrayList<>();
        b.add(Box.of("hook_iron", 7.5, yc - 0.5, zFront + 1, 8.5, yc + 0.5, 1));
        b.add(Box.of("hook_iron", 5.5, yc - 0.5, zFront, 10.5, yc + 0.5, zFront + 1));
        b.add(Box.of("hook_iron", 7.5, yc - 2.5, zFront, 8.5, yc + 2.5, zFront + 1));
        b.add(Box.of("hook_iron", 5.5, yc - 0.5, zFront + 1, 6.5, yc + 0.5, zFront + 2.25));
        b.add(Box.of("hook_iron", 9.5, yc - 0.5, zFront + 1, 10.5, yc + 0.5, zFront + 2.25));
        b.add(Box.of("hook_iron", 7.5, yc - 2.5, zFront + 1, 8.5, yc - 1.5, zFront + 2.25));
        b.add(Box.of("hook_iron", 7.5, yc + 1.5, zFront + 1, 8.5, yc + 2.5, zFront + 2.25));
        b.add(Box.of("hook_copper", 7.25, yc - 0.75, zFront + 2, 8.75, yc + 0.75, zFront + 2.75));
        return b;
    }

    /** The grappling hook on its own, pointing north (-Z): four claws curving back, a copper collar, an eye for the chain. */
    static List<Box> hook() {
        List<Box> b = new ArrayList<>();
        b.add(Box.of("hook_iron", 7.25, 7.25, 2, 8.75, 8.75, 12));
        b.add(Box.of("hook_iron", 7.5, 7.5, 0.5, 8.5, 8.5, 2));
        b.add(Box.of("hook_iron", 3, 7.25, 3, 13, 8.75, 4.5));
        b.add(Box.of("hook_iron", 7.25, 3, 3, 8.75, 13, 4.5));
        b.add(Box.of("hook_iron", 3, 7.25, 4.5, 4.5, 8.75, 7.5));
        b.add(Box.of("hook_iron", 11.5, 7.25, 4.5, 13, 8.75, 7.5));
        b.add(Box.of("hook_iron", 7.25, 3, 4.5, 8.75, 4.5, 7.5));
        b.add(Box.of("hook_iron", 7.25, 11.5, 4.5, 8.75, 13, 7.5));
        b.add(Box.of("hook_copper", 6.75, 6.75, 7.5, 9.25, 9.25, 9));
        b.add(Box.of("hook_iron", 7.5, 6, 12, 8.5, 7, 15));
        b.add(Box.of("hook_iron", 7.5, 9, 12, 8.5, 10, 15));
        b.add(Box.of("hook_iron", 7.5, 6, 15, 8.5, 10, 16));
        return b;
    }

    static void models() throws IOException {
        String cannonTex = String.join(",\n",
                "  \"particle\": \"chaincannon:item/cannon/barrel\"",
                "  \"barrel\": \"chaincannon:item/cannon/barrel\"",
                "  \"chamber\": \"chaincannon:item/cannon/chamber\"",
                "  \"copper\": \"chaincannon:item/cannon/copper\"",
                "  \"grip\": \"chaincannon:item/cannon/grip\"",
                "  \"chain_wrap\": \"chaincannon:item/cannon/chain_wrap\"",
                "  \"hook_iron\": \"chaincannon:item/hook/hook_iron\"",
                "  \"hook_copper\": \"chaincannon:item/hook/hook_copper\"");
        String hookTex = String.join(",\n",
                "  \"particle\": \"chaincannon:item/hook/hook_iron\"",
                "  \"hook_iron\": \"chaincannon:item/hook/hook_iron\"",
                "  \"hook_copper\": \"chaincannon:item/hook/hook_copper\"");
        String cannonDisplay = display(0, 0, 0, 0, 3, 1.5, 0.7, 0, 0, 0, -0.5, 1.5, 1, 0.55);
        String overrides = String.join("\n",
                "  \"overrides\": [",
                "    { \"predicate\": { \"chaincannon:empty\": 1 }, \"model\": \"chaincannon:item/chain_cannon_empty\" },",
                "    { \"predicate\": { \"chaincannon:empty\": 1, \"chaincannon:recoil\": 0.34 }, \"model\": \"chaincannon:item/chain_cannon_recoil_1\" },",
                "    { \"predicate\": { \"chaincannon:empty\": 1, \"chaincannon:recoil\": 0.67 }, \"model\": \"chaincannon:item/chain_cannon_recoil_2\" }",
                "  ],") + "\n";
        writeText("models/item/chain_cannon.json", model(cannonTex, cannonDisplay, overrides, cannon(true)));
        writeText("models/item/chain_cannon_empty.json", model(cannonTex, cannonDisplay, "", cannon(false)));
        // Recoil: the same cannon kicked back and up a little (only the hand transforms differ).
        writeText("models/item/chain_cannon_recoil_1.json", "{\n  \"parent\": \"chaincannon:item/chain_cannon_empty\",\n  \"display\": "
                + displayBody(8, 0, 0, 0, 2, 2.5, 0.7, 7, 0, 0, -0.5, 2, 2.5, 0.55) + "\n}\n");
        writeText("models/item/chain_cannon_recoil_2.json", "{\n  \"parent\": \"chaincannon:item/chain_cannon_empty\",\n  \"display\": "
                + displayBody(16, 0, 0, 0, 1, 3.5, 0.7, 14, 0, 0, -0.5, 2.5, 4, 0.55) + "\n}\n");
        String hookDisplay = display(0, 0, 0, 0, 2, 1, 0.5, 0, 0, 0, -1, 2, -2, 0.5);
        writeText("models/item/grappling_hook.json", model(hookTex, hookDisplay, "", hook()));
        writeText("models/item/chain_cannon_icon.json", flat("chaincannon:item/chain_cannon_icon"));
        writeText("models/item/grappling_hook_icon.json", flat("chaincannon:item/grappling_hook_icon"));
        writeText("models/item/chain_extender.json", flat("chaincannon:item/chain_extender"));
    }

    static String flat(String texture) {
        return "{\n  \"parent\": \"minecraft:item/generated\",\n  \"textures\": {\n    \"layer0\": \"" + texture + "\"\n  }\n}\n";
    }

    /**
     * Hand transforms. Third person: rotation x 90 turns the barrel (model -Z) to point forward from the hand; translation y moves the model
     * forward, z up (that frame is the hand's, before the rotation). First person: the model axes are the camera's (muzzle away from the view).
     */
    static String display(double tpRx, double tpRy, double tpRz, double tpTx, double tpTy, double tpTz, double tpS,
                          double fpRx, double fpRy, double fpRz, double fpTx, double fpTy, double fpTz, double fpS) {
        return "  \"display\": " + displayBody(tpRx, tpRy, tpRz, tpTx, tpTy, tpTz, tpS, fpRx, fpRy, fpRz, fpTx, fpTy, fpTz, fpS) + ",\n";
    }

    static String displayBody(double tpRx, double tpRy, double tpRz, double tpTx, double tpTy, double tpTz, double tpS,
                              double fpRx, double fpRy, double fpRz, double fpTx, double fpTy, double fpTz, double fpS) {
        String tp = t(90 + tpRx, tpRy, tpRz, tpTx, tpTy, tpTz, tpS);
        String fp = t(fpRx, fpRy, fpRz, fpTx, fpTy, fpTz, fpS);
        return "{\n"
                + "    \"thirdperson_righthand\": " + tp + ",\n"
                + "    \"thirdperson_lefthand\": " + tp + ",\n"
                + "    \"firstperson_righthand\": " + fp + ",\n"
                + "    \"firstperson_lefthand\": " + fp + ",\n"
                + "    \"head\": " + t(0, 180, 0, 0, 4, 0, 0.8) + "\n"
                + "  }";
    }

    static String t(double rx, double ry, double rz, double tx, double ty, double tz, double s) {
        return String.format(Locale.ROOT, "{ \"rotation\": [%s, %s, %s], \"translation\": [%s, %s, %s], \"scale\": [%s, %s, %s] }",
                n(rx), n(ry), n(rz), n(tx), n(ty), n(tz), n(s), n(s), n(s));
    }

    static String model(String textures, String display, String overrides, List<Box> boxes) {
        StringBuilder sb = new StringBuilder("{\n  \"textures\": {\n").append(textures.replaceAll("(?m)^", "  ")).append("\n  },\n");
        sb.append(display).append(overrides).append("  \"elements\": [\n");
        for (int i = 0; i < boxes.size(); i++) {
            Box b = boxes.get(i);
            sb.append("    { \"from\": ").append(vec(b.from())).append(", \"to\": ").append(vec(b.to()));
            if (b.axis() != null) {
                sb.append(", \"rotation\": { \"angle\": ").append(n(b.angle())).append(", \"axis\": \"").append(b.axis()).append("\", \"origin\": ")
                        .append(vec(b.origin())).append(" }");
            }
            sb.append(", \"faces\": {");
            String[] faces = {"north", "south", "east", "west", "up", "down"};
            for (int f = 0; f < faces.length; f++) {
                sb.append(" \"").append(faces[f]).append("\": { \"texture\": \"#").append(b.tex()).append("\" }").append(f < faces.length - 1 ? "," : "");
            }
            sb.append(" } }").append(i < boxes.size() - 1 ? "," : "").append("\n");
        }
        return sb.append("  ]\n}\n").toString();
    }

    // ================================================================ helpers

    static String vec(double[] v) {
        return "[" + n(v[0]) + ", " + n(v[1]) + ", " + n(v[2]) + "]";
    }

    static String n(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.3f", d).replaceAll("0+$", "");
    }

    static BufferedImage img(int w, int h) {
        return new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
    }

    static void set(BufferedImage img, int x, int y, int rgb) {
        if (x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight()) {
            img.setRGB(x, y, 0xFF000000 | rgb);
        }
    }

    static boolean alpha0(BufferedImage img, int x, int y) {
        return x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight() || (img.getRGB(x, y) >>> 24) == 0;
    }

    static int darken(int argb, double f) {
        int r = (int) (((argb >> 16) & 0xFF) * f);
        int g = (int) (((argb >> 8) & 0xFF) * f);
        int b = (int) ((argb & 0xFF) * f);
        return (argb & 0xFF000000) | (r << 16) | (g << 8) | b;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static void write(String rel, BufferedImage img) throws IOException {
        Path file = assets.resolve(rel);
        Files.createDirectories(file.getParent());
        ImageIO.write(img, "png", file.toFile());
    }

    static void writeText(String rel, String text) throws IOException {
        Path file = assets.resolve(rel);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
