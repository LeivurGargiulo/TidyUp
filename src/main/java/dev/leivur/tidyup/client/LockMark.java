package dev.leivur.tidyup.client;

/** Pure maths for the lock mark (a filled circle in the slot's top-right corner) so it can be unit tested. */
public final class LockMark {
    public static final int RADIUS = 3;

    private LockMark() {}

    /** Half the width of the circle's row at {@code dy} rows from its centre (the row is {@code 2*w+1} wide). */
    public static int halfWidth(int dy) {
        return (int) Math.round(Math.sqrt(RADIUS * RADIUS + 0.5 - (double) dy * dy));
    }

    /** "#RRGGBB" / "RRGGBB" to 0xRRGGBB; null when it is not a colour. */
    public static Integer parseColor(String s) {
        if (s == null) return null;
        String t = s.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() != 6) return null;
        try {
            return Integer.parseInt(t, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** ARGB from a colour and an opacity in percent (clamped to 0-100). */
    public static int argb(String color, int opacityPercent) {
        Integer rgb = parseColor(color);
        if (rgb == null) rgb = 0xD03030;
        int a = Math.round(Math.max(0, Math.min(100, opacityPercent)) * 255 / 100f);
        return (a << 24) | rgb;
    }
}
