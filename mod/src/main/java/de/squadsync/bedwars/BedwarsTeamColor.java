package de.squadsync.bedwars;

/**
 * All 8 Hypixel Bedwars team colors with German display names, ARGB colors,
 * formatting codes, and approximate leather-armor RGB values for detection.
 */
public enum BedwarsTeamColor {
    RED("Rot", 0xFFFF5555, 'c', 255, 0, 0),
    BLUE("Blau", 0xFF5555FF, '9', 51, 76, 178),
    GREEN("Gr\u00FCn", 0xFF55FF55, 'a', 102, 127, 51),
    YELLOW("Gelb", 0xFFFFFF55, 'e', 229, 229, 51),
    AQUA("Aqua", 0xFF55FFFF, 'b', 76, 153, 178),
    WHITE("Wei\u00DF", 0xFFFFFFFF, 'f', 255, 255, 255),
    PINK("Pink", 0xFFFF55FF, 'd', 242, 127, 165),
    GRAY("Grau", 0xFFAAAAAA, '8', 76, 76, 76);

    private final String displayName;
    private final int argb;
    private final char colorCode;
    private final int r;
    private final int g;
    private final int b;

    BedwarsTeamColor(String displayName, int argb, char colorCode, int r, int g, int b) {
        this.displayName = displayName;
        this.argb = argb;
        this.colorCode = colorCode;
        this.r = r;
        this.g = g;
        this.b = b;
    }

    public String getDisplayName() {
        return displayName;
    }

    public int getArgb() {
        return argb;
    }

    public char getColorCode() {
        return colorCode;
    }

    public static BedwarsTeamColor fromWireName(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String upper = raw.trim().toUpperCase();
        for (BedwarsTeamColor color : values()) {
            if (color.name().equals(upper)) {
                return color;
            }
        }
        return null;
    }

    public static BedwarsTeamColor fromColorCode(char code) {
        char lower = Character.toLowerCase(code);
        for (BedwarsTeamColor color : values()) {
            if (color.colorCode == lower) {
                return color;
            }
        }
        // Hypixel sometimes uses §1 for blue or §7 for gray
        if (lower == '1') {
            return BLUE;
        }
        if (lower == '7') {
            return GRAY;
        }
        if (lower == '4') {
            return RED;
        }
        if (lower == '2') {
            return GREEN;
        }
        if (lower == '3') {
            return AQUA;
        }
        if (lower == '5') {
            return PINK;
        }
        return null;
    }

    public static BedwarsTeamColor fromTeamPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return null;
        }
        for (int i = 0; i < prefix.length() - 1; i++) {
            if (prefix.charAt(i) == '\u00A7') {
                BedwarsTeamColor found = fromColorCode(prefix.charAt(i + 1));
                if (found != null) {
                    return found;
                }
            }
        }
        String upper = prefix.toUpperCase();
        if (upper.startsWith("R")) return RED;
        if (upper.startsWith("B")) return BLUE;
        if (upper.startsWith("G")) return GREEN;
        if (upper.startsWith("Y")) return YELLOW;
        if (upper.startsWith("A")) return AQUA;
        if (upper.startsWith("W")) return WHITE;
        if (upper.startsWith("P")) return PINK;
        if (upper.startsWith("S")) return GRAY;
        return null;
    }

    public static BedwarsTeamColor fromScoreboardLine(String cleanLine) {
        if (cleanLine == null || cleanLine.isEmpty()) {
            return null;
        }
        String lower = cleanLine.trim().toLowerCase();
        if (lower.contains("red:")) return RED;
        if (lower.contains("blue:")) return BLUE;
        if (lower.contains("green:")) return GREEN;
        if (lower.contains("yellow:")) return YELLOW;
        if (lower.contains("aqua:")) return AQUA;
        if (lower.contains("white:")) return WHITE;
        if (lower.contains("pink:")) return PINK;
        if (lower.contains("gray:") || lower.contains("grey:")) return GRAY;
        return null;
    }

    public static BedwarsTeamColor fromLeatherArmorColor(int rgb) {
        if (rgb < 0 || rgb == 0xA06540) {
            // Default undyed leather color
            return null;
        }
        int cr = (rgb >> 16) & 0xFF;
        int cg = (rgb >> 8) & 0xFF;
        int cb = rgb & 0xFF;

        BedwarsTeamColor best = null;
        int bestDistSq = 95 * 95;
        for (BedwarsTeamColor color : values()) {
            int dr = cr - color.r;
            int dg = cg - color.g;
            int db = cb - color.b;
            int distSq = dr * dr + dg * dg + db * db;
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = color;
            }
        }
        return best;
    }
}
