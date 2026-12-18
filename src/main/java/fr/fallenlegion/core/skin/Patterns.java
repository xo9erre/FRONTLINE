package fr.fallenlegion.core.skin;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Motifs peints sur une partie du couteau. Un motif est une fonction de deux coordonnees isotropes :
 * x = position le long du couteau depuis la pointe (0..1, en longueurs de couteau),
 * y = decalage lateral par rapport a l'axe (en longueurs de couteau).
 * Les memes coordonnees servent pour la texture du modele et pour l'icone : le motif est donc coherent partout.
 */
final class Patterns {

    /** Centre de la partie peinte (sert a placer l'etoile). */
    record Ctx(double cx, double cy, double halfLen) {}

    interface Fn {
        /** Renvoie une couleur RGB (sans alpha). */
        int rgb(double x, double y, Ctx c);
    }

    record Pattern(String label, Fn fn) {}

    static final Map<String, Pattern> ALL = new LinkedHashMap<>();

    static {
        ALL.put("chantier", new Pattern("Chantier", stripes(0xF2C200, 0x141414, 0.050)));
        ALL.put("noel", new Pattern("Noel", stripes(0xD21F1F, 0xF4F4F4, 0.045)));
        ALL.put("camo_foret", new Pattern("Camo Foret", camo(new int[]{0x2E3B1F, 0x4B5E2A, 0x6B4F2E, 0x15160F})));
        ALL.put("camo_desert", new Pattern("Camo Desert", camo(new int[]{0xC9A66B, 0xE0C890, 0x8A6A3B, 0x6F6F4A})));
        ALL.put("camo_ocean", new Pattern("Camo Ocean", camo(new int[]{0x0B2A55, 0x0F5F9A, 0x2BB3C0, 0x061428})));
        ALL.put("demolition", new Pattern("Demolition", demolition()));
        ALL.put("carbone", new Pattern("Carbone", carbon()));
        ALL.put("etoile", new Pattern("Etoile", star(0xF4F1E8, 0xD9A400)));
        // Noel : sapin a boules, givre a flocons, pull tricote.
        ALL.put("sapin", new Pattern("Sapin", fir()));
        ALL.put("givre", new Pattern("Givre", frost()));
        ALL.put("pull", new Pattern("Pull de Noel", sweater()));
        // Cristaux : facettes taillees (Voronoi), chaque facette eclairee selon sa propre inclinaison.
        ALL.put("diamant", new Pattern("Diamant", gem(0x5F8FA8, 0xBFEFFF, 0xFFFFFF)));
        ALL.put("emeraude", new Pattern("Emeraude", gem(0x05401F, 0x16A85A, 0x9CFFC8)));
        ALL.put("obsidienne", new Pattern("Obsidienne", gem(0x050308, 0x1C1426, 0x7A4BC0)));
        ALL.put("rubis", new Pattern("Rubis", gem(0x4A0410, 0xC8102E, 0xFF8FA0)));
        ALL.put("saphir", new Pattern("Saphir", gem(0x0A1A5A, 0x1E4FD0, 0xA8C8FF)));
        ALL.put("amethyste", new Pattern("Amethyste", gem(0x2E0F50, 0x8A3FD0, 0xE2BCFF)));
    }

    private Patterns() {}

    /** Camo personnalise : camo:rrggbb:rrggbb:rrggbb[:rrggbb]. Renvoie null si ce n'est pas un camo. */
    static Pattern custom(String spec) {
        String low = spec.toLowerCase();
        if (!low.startsWith("camo:")) {
            return null;
        }
        String[] parts = low.substring(5).split(":");
        if (parts.length < 2 || parts.length > 4) {
            return null;
        }
        int[] cols = new int[4];
        for (int i = 0; i < 4; i++) {
            String h = parts[Math.min(i, parts.length - 1)].replace("#", "");
            if (!h.matches("[0-9a-f]{6}")) {
                return null;
            }
            cols[i] = Integer.parseInt(h, 16);
        }
        return new Pattern("Camo perso", camo(cols));
    }

    // ------------------------------------------------------------------ motifs

    private static Fn stripes(int c1, int c2, double width) {
        return (x, y, c) -> {
            double s = (x + y) / width; // bandes a 45 degres
            return (((long) Math.floor(s)) & 1L) == 0 ? c1 : c2;
        };
    }

    private static Fn camo(int[] pal) {
        return (x, y, c) -> {
            double ay = y * 2.6; // le couteau est fin : on etire le motif en travers
            double n1 = noise(x * 9.0, ay * 9.0, 11);
            double n2 = noise(x * 13.0 + 7.3, ay * 13.0 - 3.1, 23);
            double n3 = noise(x * 21.0 - 4.4, ay * 21.0 + 9.7, 37);
            if (n3 > 0.70) {
                return pal[3];
            }
            if (n2 > 0.60) {
                return pal[2];
            }
            if (n1 > 0.52) {
                return pal[1];
            }
            return pal[0];
        };
    }

    private static Fn demolition() {
        int[] pal = {0x6E6E6E, 0x9A9A9A, 0x1A1A1D, 0x1A1A1D, 0xF07800, 0xF07800};
        return (x, y, c) -> {
            double g = 0.075; // taille des cases
            double px = x / g;
            double py = (y + 1.0) / g;
            int i0 = (int) Math.floor(px);
            int j0 = (int) Math.floor(py);
            for (int j = j0 - 1; j <= j0 + 1; j++) {
                for (int i = i0 - 1; i <= i0 + 1; i++) {
                    double[] a = vertex(i, j);
                    double[] b = vertex(i + 1, j);
                    double[] d = vertex(i + 1, j + 1);
                    double[] e = vertex(i, j + 1);
                    if (inQuad(px, py, a, b, d, e)) {
                        return pal[(int) (hash(i, j, 5) * pal.length) % pal.length];
                    }
                }
            }
            return pal[2];
        };
    }

    private static double[] vertex(int i, int j) {
        return new double[]{i + (hash(i, j, 1) - 0.5) * 0.8, j + (hash(i, j, 2) - 0.5) * 0.8};
    }

    private static boolean inQuad(double px, double py, double[] a, double[] b, double[] c, double[] d) {
        return side(a, b, px, py) >= 0 == side(b, c, px, py) >= 0
                && side(b, c, px, py) >= 0 == side(c, d, px, py) >= 0
                && side(c, d, px, py) >= 0 == side(d, a, px, py) >= 0;
    }

    private static double side(double[] p, double[] q, double x, double y) {
        return (q[0] - p[0]) * (y - p[1]) - (q[1] - p[1]) * (x - p[0]);
    }

    private static Fn carbon() {
        return (x, y, c) -> {
            double s = 0.020; // taille d'une maille
            int u = (int) Math.floor(x / s);
            int v = (int) Math.floor((y + 1.0) / s);
            boolean a = ((u + v) & 3) < 2;
            boolean b = ((u - v) & 3) < 2;
            // sous-maille pour donner le reflet du tissage
            double fx = x / s - Math.floor(x / s);
            double fy = (y + 1.0) / s - Math.floor((y + 1.0) / s);
            int base = (a ^ b) ? 0x2B2B30 : 0x121214;
            if ((a ^ b) && (fx + fy) < 0.55) {
                base = 0x3A3A41;
            }
            return base;
        };
    }

    private static Fn star(int base, int gold) {
        return (x, y, c) -> {
            double r = Math.min(0.075, Math.max(0.03, c.halfLen() * 0.55));
            double dx = x - c.cx();
            double dy = y - c.cy();
            return inStar(dx, dy, r) ? gold : base;
        };
    }

    /** Etoile a 5 branches, une branche vers la pointe (x negatif). */
    private static boolean inStar(double dx, double dy, double r) {
        double rin = r * 0.40;
        double[][] v = new double[10][2];
        for (int k = 0; k < 10; k++) {
            double ang = Math.PI + k * Math.PI / 5.0; // commence vers -x
            double rad = (k % 2 == 0) ? r : rin;
            v[k][0] = Math.cos(ang) * rad;
            v[k][1] = Math.sin(ang) * rad;
        }
        boolean inside = false;
        for (int i = 0, j = 9; i < 10; j = i++) {
            if ((v[i][1] > dy) != (v[j][1] > dy)
                    && dx < (v[j][0] - v[i][0]) * (dy - v[i][1]) / (v[j][1] - v[i][1]) + v[i][0]) {
                inside = !inside;
            }
        }
        return inside;
    }

    /**
     * Cristal : facettes de Voronoi de taille reguliere. Chaque facette a une inclinaison aleatoire :
     * son eclairage (sombre -> base -> reflet) est plat sur toute la facette, avec un leger degrade
     * interne, des aretes claires et fines, et quelques facettes qui scintillent.
     */
    private static Fn gem(int dark, int base, int hl) {
        return (x, y, c) -> {
            double s = 0.075;
            double px = x / s;
            double py = (y + 1.0) / s;
            int ci = (int) Math.floor(px);
            int cj = (int) Math.floor(py);
            double d1 = 9;
            double d2 = 9;
            int bi = 0;
            int bj = 0;
            for (int j = cj - 2; j <= cj + 2; j++) {
                for (int i = ci - 2; i <= ci + 2; i++) {
                    double fx = i + 0.15 + hash(i, j, 61) * 0.7;
                    double fy = j + 0.15 + hash(i, j, 62) * 0.7;
                    double d = Math.hypot(px - fx, py - fy);
                    if (d < d1) {
                        d2 = d1;
                        d1 = d;
                        bi = i;
                        bj = j;
                    } else if (d < d2) {
                        d2 = d;
                    }
                }
            }
            // Normale de la facette -> lumiere venant du haut a gauche.
            double nx = (hash(bi, bj, 63) - 0.5) * 1.4;
            double ny = (hash(bi, bj, 64) - 0.5) * 1.4;
            double lit = 0.5 + (-nx * 0.6 - ny * 0.5) * 0.7;
            double fx = px - (bi + 0.5);
            double fy = py - (bj + 0.5);
            lit += (fx * nx + fy * ny) * 0.25;
            lit = Math.max(0, Math.min(1, lit));
            int col = lit < 0.5 ? mix(dark, base, lit * 2) : mix(base, hl, (lit - 0.5) * 2);
            double edge = d2 - d1;
            if (edge < 0.035) {
                col = mix(col, hl, 0.8);
            } else if (edge < 0.08) {
                col = mix(col, hl, 0.25);
            }
            if (hash(bi, bj, 65) > 0.93 && d1 < 0.22) {
                col = mix(col, 0xFFFFFF, 0.8);
            }
            return col;
        };
    }

    private static int mix(int a, int b, double t) {
        t = Math.max(0, Math.min(1, t));
        int r = (int) Math.round(((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) Math.round(((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bb = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bb;
    }

    // ------------------------------------------------------------------ motifs de Noel

    /** Aiguilles de sapin (deux verts) et boules rouges / or / argent. */
    private static Fn fir() {
        int[] baubles = {0xD7263D, 0xE8B931, 0xD7263D, 0xE6E6EE};
        return (x, y, c) -> {
            double g = 0.055;
            double py = y + 1.0;
            int i0 = (int) Math.floor(x / g);
            int j0 = (int) Math.floor(py / g);
            for (int j = j0 - 1; j <= j0 + 1; j++) {
                for (int i = i0 - 1; i <= i0 + 1; i++) {
                    if (hash(i, j, 41) < 0.45) {
                        continue;
                    }
                    double cx = (i + 0.2 + hash(i, j, 42) * 0.6) * g;
                    double cy = (j + 0.2 + hash(i, j, 43) * 0.6) * g;
                    double dx = x - cx;
                    double dy = py - cy;
                    double r = g * 0.24;
                    double d2 = dx * dx + dy * dy;
                    if (d2 < r * r) {
                        int col = baubles[(int) (hash(i, j, 44) * baubles.length) % baubles.length];
                        // reflet en haut a gauche de la boule
                        double hx = dx + r * 0.35;
                        double hy = dy + r * 0.35;
                        return hx * hx + hy * hy < r * r * 0.12 ? 0xFFFFFF : col;
                    }
                }
            }
            double n = noise(x * 60.0, py * 22.0, 45);
            double m = noise(x * 18.0, py * 18.0, 46);
            if (n > 0.62) {
                return 0x2F7A3A;
            }
            return m > 0.55 ? 0x1B5E2A : 0x154A22;
        };
    }

    /** Fond bleu glace et flocons blancs a six branches. */
    private static Fn frost() {
        return (x, y, c) -> {
            double g = 0.07;
            double py = y + 1.0;
            int i0 = (int) Math.floor(x / g);
            int j0 = (int) Math.floor(py / g);
            for (int j = j0 - 1; j <= j0 + 1; j++) {
                for (int i = i0 - 1; i <= i0 + 1; i++) {
                    if (hash(i, j, 51) < 0.40) {
                        continue;
                    }
                    double cx = (i + 0.25 + hash(i, j, 52) * 0.5) * g;
                    double cy = (j + 0.25 + hash(i, j, 53) * 0.5) * g;
                    double r = g * (0.30 + hash(i, j, 54) * 0.12);
                    if (inFlake(x - cx, py - cy, r, g * 0.045)) {
                        return 0xFFFFFF;
                    }
                }
            }
            double n = noise(x * 14.0, py * 14.0, 55);
            double t = Math.max(0, Math.min(1, n));
            int r1 = (int) (0x3E + (0x9F - 0x3E) * t);
            int g1 = (int) (0x9C + (0xD8 - 0x9C) * t);
            int b1 = (int) (0xD8 + (0xF5 - 0xD8) * t);
            return (r1 << 16) | (g1 << 8) | b1;
        };
    }

    private static boolean inFlake(double dx, double dy, double r, double th) {
        double d = Math.sqrt(dx * dx + dy * dy);
        if (d > r) {
            return false;
        }
        for (int k = 0; k < 3; k++) {
            double a = k * Math.PI / 3.0;
            double ca = Math.cos(a);
            double sa = Math.sin(a);
            double along = dx * ca + dy * sa;
            double across = -dx * sa + dy * ca;
            if (Math.abs(across) < th) {
                return true;
            }
            // petites branches en V aux deux tiers
            double t = Math.abs(along) - r * 0.62;
            if (Math.abs(t) < r * 0.18 && Math.abs(Math.abs(across) - Math.abs(t) * 0.9) < th) {
                return true;
            }
        }
        return d < th * 1.6;
    }

    /** Pull de Noel : rouge tricote, bandes blanches, bande verte a zigzag blanc. */
    private static Fn sweater() {
        return (x, y, c) -> {
            double p = 0.18;
            double t = x / p - Math.floor(x / p);
            double py = y + 1.0;
            if (t < 0.07 || (t > 0.38 && t < 0.45)) {
                return 0xF2F2F2;
            }
            if (t >= 0.07 && t <= 0.38) {
                double w = 0.045;
                double tri = Math.abs((py / w) - Math.floor(py / w) - 0.5) * 2.0; // 0..1
                double z = 0.135 + tri * 0.18;
                return Math.abs(t - z) < 0.045 ? 0xF2F2F2 : 0x1E6B34;
            }
            // maille : petits points clairs reguliers dans le rouge
            double m = 0.022;
            double fx = x / m - Math.floor(x / m) - 0.5;
            double fy = py / m - Math.floor(py / m) - 0.5;
            if ((((long) Math.floor(x / m) + (long) Math.floor(py / m)) % 3 == 0) && fx * fx + fy * fy < 0.05) {
                return 0xE9DCDC;
            }
            return 0xB3121F;
        };
    }

    // ------------------------------------------------------------------ bruit

    private static double hash(int i, int j, int seed) {
        long h = i * 374761393L + j * 668265263L + seed * 1442695040888963407L;
        h = (h ^ (h >>> 13)) * 1274126177L;
        h ^= h >>> 16;
        return (h & 0xFFFFFFL) / (double) 0x1000000L;
    }

    private static double noise(double x, double y, int seed) {
        int i = (int) Math.floor(x);
        int j = (int) Math.floor(y);
        double fx = x - i;
        double fy = y - j;
        double sx = fx * fx * (3 - 2 * fx);
        double sy = fy * fy * (3 - 2 * fy);
        double a = hash(i, j, seed);
        double b = hash(i + 1, j, seed);
        double c = hash(i, j + 1, seed);
        double d = hash(i + 1, j + 1, seed);
        return (a * (1 - sx) + b * sx) * (1 - sy) + (c * (1 - sx) + d * sx) * sy;
    }
}
