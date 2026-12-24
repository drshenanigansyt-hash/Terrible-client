import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/** Run from the project root with java art/Pack.java build/menu */
class Pack {
    public static void main(String[] args) throws Exception {
        Path dest = Path.of("src/client/resources/assets/terribleclient/textures/gui");
        Files.createDirectories(dest);
        var ids = java.util.List.of("scout", "vault", "relay", "orbit",
                "creature", "prism", "loot", "cage", "temple", "signpost", "console");
        var requested = java.util.Arrays.asList(args).subList(1, args.length);
        if (!ids.containsAll(requested)) throw new IllegalArgumentException("Unknown model in " + requested);
        for (String id : ids) {
            if (!requested.isEmpty() && !requested.contains(id)) continue;
            BufferedImage atlas = new BufferedImage(768, 768, BufferedImage.TYPE_INT_ARGB);
            int margin = 96;
            for (int i = 0; i < 16; ++i) {
                var frame = ImageIO.read(Path.of(args[0], id + i + ".png").toFile());
                if (frame.getWidth() != 192 || frame.getHeight() != 192) throw new IllegalStateException(id);
                int[] pixels = frame.getRGB(0, 0, 192, 192, null, 0, 192);
                int solid = 0;
                for (int p = 0; p < pixels.length; p++) {
                    if ((pixels[p] >>> 24) < 16) continue;
                    solid++;
                    int x = p % 192, y = p / 192;
                    margin = Math.min(margin, Math.min(Math.min(x,191-x), Math.min(y,191-y)));
                }
                if (solid < 5000 || margin < 2) throw new IllegalStateException(id + i + " clipped or empty");
                atlas.setRGB(i%4*192, i/4*192, 192, 192, pixels, 0, 192);
            }
            System.out.println(id + " minimum padding: " + margin + " px");
            ImageIO.write(atlas, "png", dest.resolve(id + ".png").toFile());
            Files.writeString(dest.resolve(id + ".png.mcmeta"), "{\"texture\":{\"blur\":true,\"clamp\":true}}\n");
        }
    }
}
