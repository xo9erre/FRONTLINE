package fr.fallenlegion.core.skin;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Analyse d'un modele de couteau (geo JSON Bedrock) : separe la LAME et le MANCHE.
 * La lame = la partie qui va jusqu'a la pointe (le bout le plus fin du modele), sur une fraction de la longueur.
 * Sert a colorer chaque partie separement, sur la texture du modele comme sur l'icone.
 */
final class ModelParts {

    static final int HANDLE = 0;
    static final int BLADE = 1;
    static final int UNUSED = -1;

    private static final class Cube {
        double[] origin;
        double[] size;
        List<double[]> faces = new ArrayList<>(); // [u, v, w, h, signeU, signeV]
        List<String> faceNames = new ArrayList<>();
        double t; // position le long de l'axe depuis la POINTE, 0..1
        /** Rotations a appliquer (cube puis os, de l'enfant vers la racine) : {matrice 3x3 a plat, pivot}. */
        List<double[][]> xf = new ArrayList<>();
        double[] wlo; // boite englobante apres rotations
        double[] whi;

        double[] world(double[] p) {
            double[] q = p;
            for (double[][] t : xf) {
                double[] m = t[0];
                double[] pv = t[1];
                double a = q[0] - pv[0];
                double b = q[1] - pv[1];
                double d = q[2] - pv[2];
                q = new double[]{m[0] * a + m[1] * b + m[2] * d + pv[0],
                        m[3] * a + m[4] * b + m[5] * d + pv[1],
                        m[6] * a + m[7] * b + m[8] * d + pv[2]};
            }
            return q;
        }

        void bounds() {
            wlo = new double[]{1e9, 1e9, 1e9};
            whi = new double[]{-1e9, -1e9, -1e9};
            for (int i = 0; i < 8; i++) {
                double[] p = world(new double[]{origin[0] + ((i & 1) != 0 ? size[0] : 0),
                        origin[1] + ((i & 2) != 0 ? size[1] : 0), origin[2] + ((i & 4) != 0 ? size[2] : 0)});
                for (int a = 0; a < 3; a++) {
                    wlo[a] = Math.min(wlo[a], p[a]);
                    whi[a] = Math.max(whi[a], p[a]);
                }
            }
        }
    }

    /** Rotation Bedrock (degres) : Rz * Ry * Rx avec x et y inverses. */
    private static double[][] rotXf(double[] r, double[] pivot) {
        double rx = Math.toRadians(-r[0]);
        double ry = Math.toRadians(-r[1]);
        double rz = Math.toRadians(r[2]);
        double cx = Math.cos(rx), sx = Math.sin(rx), cy = Math.cos(ry), sy = Math.sin(ry), cz = Math.cos(rz), sz = Math.sin(rz);
        double[][] rxm = {{1, 0, 0}, {0, cx, -sx}, {0, sx, cx}};
        double[][] rym = {{cy, 0, sy}, {0, 1, 0}, {-sy, 0, cy}};
        double[][] rzm = {{cz, -sz, 0}, {sz, cz, 0}, {0, 0, 1}};
        double[][] m = mul(rzm, mul(rym, rxm));
        return new double[][]{{m[0][0], m[0][1], m[0][2], m[1][0], m[1][1], m[1][2], m[2][0], m[2][1], m[2][2]}, pivot};
    }

    private static double[][] mul(double[][] a, double[][] b) {
        double[][] r = new double[3][3];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                r[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
            }
        }
        return r;
    }

    final int texW;
    final int texH;
    private final List<Cube> cubes = new ArrayList<>();
    /** Fraction de la longueur (depuis la pointe) occupee par la lame. */
    final double coupe;
    private int axis;
    private int lateral;
    private double lo0;
    private double len0;
    private double latCenter;
    private boolean tipLow;

    private ModelParts(int texW, int texH, double coupe) {
        this.texW = texW;
        this.texH = texH;
        this.coupe = coupe;
    }

    /**
     * @param geoJson texte du modele
     * @param coupeOpt fraction forcee (0..1) ou NaN pour la detection automatique
     * @param inverse  true pour inverser pointe et manche (objets dont le bout fin est le manche, ex. une batte)
     */
    static ModelParts analyze(String geoJson, double coupeOpt, boolean inverse) {
        Map<String, Object> root = MiniJson.obj(MiniJson.parse(geoJson));
        Map<String, Object> geo = MiniJson.obj(MiniJson.list(root.get("minecraft:geometry")).get(0));
        Map<String, Object> desc = MiniJson.obj(geo.get("description"));
        int tw = (int) MiniJson.num(desc.get("texture_width"), 16);
        int th = (int) MiniJson.num(desc.get("texture_height"), 16);

        List<Cube> all = new ArrayList<>();
        Map<String, Map<String, Object>> byName = new java.util.HashMap<>();
        for (Object bo : MiniJson.list(geo.get("bones"))) {
            Map<String, Object> bone = MiniJson.obj(bo);
            byName.put(String.valueOf(bone.get("name")), bone);
        }
        for (Object bo : MiniJson.list(geo.get("bones"))) {
            Map<String, Object> bone = MiniJson.obj(bo);
            String name = String.valueOf(bone.get("name")).toLowerCase();
            List<Object> cs = MiniJson.list(bone.get("cubes"));
            if (cs == null || name.contains("hand") || name.contains("muzzle")) {
                continue; // les cubes de "main" servent seulement a placer la main
            }
            for (Object co : cs) {
                Map<String, Object> c = MiniJson.obj(co);
                Cube cube = new Cube();
                cube.origin = vec(c.get("origin"));
                cube.size = vec(c.get("size"));
                readFaces(c.get("uv"), cube);
                if (c.get("rotation") != null) {
                    cube.xf.add(rotXf(vec(c.get("rotation")), c.get("pivot") != null ? vec(c.get("pivot")) : new double[3]));
                }
                Map<String, Object> b = bone;
                for (int guard = 0; b != null && guard < 64; guard++) {
                    if (b.get("rotation") != null) {
                        cube.xf.add(rotXf(vec(b.get("rotation")), b.get("pivot") != null ? vec(b.get("pivot")) : new double[3]));
                    }
                    Object par = b.get("parent");
                    b = par == null ? null : byName.get(String.valueOf(par));
                }
                cube.bounds();
                all.add(cube);
            }
        }
        if (all.isEmpty()) {
            throw new IllegalStateException("modele sans cubes");
        }

        // axe principal = axe le plus long de la boite englobante
        double[] lo = {1e9, 1e9, 1e9};
        double[] hi = {-1e9, -1e9, -1e9};
        for (Cube c : all) {
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], c.wlo[a]);
                hi[a] = Math.max(hi[a], c.whi[a]);
            }
        }
        int ax = 0;
        for (int a = 1; a < 3; a++) {
            if (hi[a] - lo[a] > hi[ax] - lo[ax]) {
                ax = a;
            }
        }
        int o1 = (ax + 1) % 3;
        int o2 = (ax + 2) % 3;
        double len = Math.max(1e-6, hi[ax] - lo[ax]);
        int lat = (hi[o1] - lo[o1] >= hi[o2] - lo[o2]) ? o1 : o2;

        // profil de section (aire de la boite englobante des cubes de chaque tranche)
        int n = 24;
        double[] area = new double[n];
        for (int k = 0; k < n; k++) {
            double a0 = lo[ax] + len * k / n;
            double a1 = lo[ax] + len * (k + 1) / n;
            double[] mn = {1e9, 1e9};
            double[] mx = {-1e9, -1e9};
            boolean any = false;
            for (Cube c : all) {
                if (c.wlo[ax] < a1 && c.whi[ax] > a0) {
                    any = true;
                    mn[0] = Math.min(mn[0], c.wlo[o1]);
                    mx[0] = Math.max(mx[0], c.whi[o1]);
                    mn[1] = Math.min(mn[1], c.wlo[o2]);
                    mx[1] = Math.max(mx[1], c.whi[o2]);
                }
            }
            area[k] = any ? (mx[0] - mn[0]) * (mx[1] - mn[1]) : 0;
        }
        // pointe = bout dont la section est la plus petite (moyenne des 4 premieres / 4 dernieres tranches)
        double first = 0;
        double last = 0;
        for (int k = 0; k < 4; k++) {
            first += area[k];
            last += area[n - 1 - k];
        }
        boolean tipAtLow = first <= last;
        if (inverse) {
            tipAtLow = !tipAtLow;
        }
        // position depuis la pointe
        for (Cube c : all) {
            double mid = ((c.wlo[ax] + c.whi[ax]) / 2 - lo[ax]) / len;
            c.t = tipAtLow ? mid : 1 - mid;
        }
        double[] prof = new double[n]; // profil depuis la pointe
        for (int k = 0; k < n; k++) {
            prof[k] = tipAtLow ? area[k] : area[n - 1 - k];
        }

        double coupe = coupeOpt;
        if (Double.isNaN(coupe)) {
            coupe = autoSplit(prof);
        }
        ModelParts mp = new ModelParts(tw, th, coupe);
        mp.cubes.addAll(all);
        mp.axis = ax;
        mp.lateral = lat;
        mp.lo0 = lo[ax];
        mp.len0 = len;
        mp.latCenter = (lo[lat] + hi[lat]) / 2;
        mp.tipLow = tipAtLow;
        return mp;
    }

    /** Coupe automatique : le point (entre 40 % et 75 %) qui separe le mieux la partie fine (lame) de la partie large (manche). */
    private static double autoSplit(double[] prof) {
        int n = prof.length;
        double best = Double.MAX_VALUE;
        int bestK = (int) (n * 0.55);
        for (int k = (int) (n * 0.40); k <= (int) (n * 0.75); k++) {
            double sse = sse(prof, 0, k) + sse(prof, k, n);
            if (sse < best) {
                best = sse;
                bestK = k;
            }
        }
        return bestK / (double) n;
    }

    private static double sse(double[] a, int from, int to) {
        double mean = 0;
        for (int i = from; i < to; i++) {
            mean += a[i];
        }
        mean /= Math.max(1, to - from);
        double s = 0;
        for (int i = from; i < to; i++) {
            s += (a[i] - mean) * (a[i] - mean);
        }
        return s;
    }

    private static double[] vec(Object o) {
        List<Object> l = MiniJson.list(o);
        return new double[]{MiniJson.num(l.get(0), 0), MiniJson.num(l.get(1), 0), MiniJson.num(l.get(2), 0)};
    }

    private static void readFaces(Object uv, Cube cube) {
        Map<String, Object> faces = MiniJson.obj(uv);
        if (faces != null) {
            for (Map.Entry<String, Object> e : faces.entrySet()) {
                Map<String, Object> fm = MiniJson.obj(e.getValue());
                if (fm == null) {
                    continue;
                }
                List<Object> o = MiniJson.list(fm.get("uv"));
                List<Object> sz = MiniJson.list(fm.get("uv_size"));
                if (o != null && sz != null) {
                    double w = MiniJson.num(sz.get(0), 0);
                    double h = MiniJson.num(sz.get(1), 0);
                    cube.faces.add(new double[]{MiniJson.num(o.get(0), 0), MiniJson.num(o.get(1), 0), Math.abs(w), Math.abs(h),
                            w < 0 ? -1 : 1, h < 0 ? -1 : 1});
                    cube.faceNames.add(e.getKey());
                }
            }
            return;
        }
        List<Object> box = MiniJson.list(uv); // UV "boite" : [u, v]
        if (box != null) {
            double u = MiniJson.num(box.get(0), 0);
            double v = MiniJson.num(box.get(1), 0);
            double w = cube.size[0];
            double h = cube.size[1];
            double d = cube.size[2];
            addBox(cube, "west", u, v + d, d, h);
            addBox(cube, "north", u + d, v + d, w, h);
            addBox(cube, "east", u + d + w, v + d, d, h);
            addBox(cube, "south", u + 2 * d + w, v + d, w, h);
            addBox(cube, "up", u + d, v, w, d);
            addBox(cube, "down", u + d + w, v, w, d);
        }
    }

    private static void addBox(Cube cube, String name, double u, double v, double w, double h) {
        cube.faces.add(new double[]{u, v, w, h, 1, 1});
        cube.faceNames.add(name);
    }

    /** Position 3D d'un point d'une face (fu, fv entre 0 et 1 dans le rectangle UV, v vers le bas). */
    private static double[] facePoint(Cube c, String face, double fu, double fv) {
        double[] o = c.origin;
        double[] sz = c.size;
        double x;
        double y = o[1] + sz[1] * (1 - fv);
        double z;
        switch (face) {
            case "north" -> {
                z = o[2];
                x = o[0] + sz[0] * (1 - fu);
            }
            case "south" -> {
                z = o[2] + sz[2];
                x = o[0] + sz[0] * fu;
            }
            case "east" -> {
                x = o[0] + sz[0];
                z = o[2] + sz[2] * (1 - fu);
            }
            case "west" -> {
                x = o[0];
                z = o[2] + sz[2] * fu;
            }
            case "up" -> {
                y = o[1] + sz[1];
                x = o[0] + sz[0] * fu;
                z = o[2] + sz[2] * fv;
            }
            default -> { // down
                y = o[1];
                x = o[0] + sz[0] * fu;
                z = o[2] + sz[2] * (1 - fv);
            }
        }
        return c.world(new double[]{x, y, z});
    }

    /** Pour chaque pixel : partie (LAME / MANCHE / non utilise) et coordonnees isotropes (x depuis la pointe, y lateral). */
    static final class Map2D {
        final int[][] part;
        final float[][] x;
        final float[][] y;

        Map2D(int w, int h) {
            part = new int[w][h];
            x = new float[w][h];
            y = new float[w][h];
            for (int[] col : part) {
                java.util.Arrays.fill(col, UNUSED);
            }
        }
    }

    /** Carte de la texture du modele. */
    Map2D textureMap(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        Map2D m = new Map2D(w, h);
        double sx = w / (double) texW;
        double sy = h / (double) texH;
        for (Cube c : cubes) {
            int p = c.t < coupe ? BLADE : HANDLE;
            for (int fi = 0; fi < c.faces.size(); fi++) {
                double[] f = c.faces.get(fi);
                String name = c.faceNames.get(fi);
                double fx0 = f[0] * sx;
                double fy0 = f[1] * sy;
                double fw = Math.max(1e-6, f[2] * sx);
                double fh = Math.max(1e-6, f[3] * sy);
                int x0 = (int) Math.floor(fx0 + 1e-6);
                int y0 = (int) Math.floor(fy0 + 1e-6);
                int x1 = (int) Math.max(x0 + 1, Math.ceil(fx0 + fw - 1e-6));
                int y1 = (int) Math.max(y0 + 1, Math.ceil(fy0 + fh - 1e-6));
                for (int ty = Math.max(0, y0); ty < Math.min(h, y1); ty++) {
                    for (int tx = Math.max(0, x0); tx < Math.min(w, x1); tx++) {
                        double fu = Math.max(0, Math.min(1, (tx + 0.5 - fx0) / fw));
                        double fv = Math.max(0, Math.min(1, (ty + 0.5 - fy0) / fh));
                        if (f[4] < 0) {
                            fu = 1 - fu;
                        }
                        if (f[5] < 0) {
                            fv = 1 - fv;
                        }
                        double[] pt = facePoint(c, name, fu, fv);
                        double along = (pt[axis] - lo0) / len0;
                        double x = tipLow ? along : 1 - along;
                        m.part[tx][ty] = p;
                        m.x[tx][ty] = (float) x;
                        m.y[tx][ty] = (float) ((pt[lateral] - latCenter) / len0);
                    }
                }
            }
        }
        return m;
    }

    /** Silhouette d'une icone : axe principal, pointe (bout le plus fin). */
    private static final class Axis {
        double mx;
        double my;
        double ux;
        double uy;
        double tMin;
        double len;
        boolean tipAtLow;
    }

    private static Axis iconAxis(BufferedImage img, boolean inverse) {
        int w = img.getWidth();
        int h = img.getHeight();
        double sx = 0;
        double sy = 0;
        double count = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    sx += x;
                    sy += y;
                    count++;
                }
            }
        }
        if (count == 0) {
            return null;
        }
        Axis a = new Axis();
        a.mx = sx / count;
        a.my = sy / count;
        double cxx = 0;
        double cxy = 0;
        double cyy = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    cxx += (x - a.mx) * (x - a.mx);
                    cxy += (x - a.mx) * (y - a.my);
                    cyy += (y - a.my) * (y - a.my);
                }
            }
        }
        double ang = 0.5 * Math.atan2(2 * cxy, cxx - cyy);
        a.ux = Math.cos(ang);
        a.uy = Math.sin(ang);
        double tMin = 1e9;
        double tMax = -1e9;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    double t = (x - a.mx) * a.ux + (y - a.my) * a.uy;
                    tMin = Math.min(tMin, t);
                    tMax = Math.max(tMax, t);
                }
            }
        }
        a.tMin = tMin;
        a.len = Math.max(1e-6, tMax - tMin);
        double[] widths = widthProfile(img, a, 24);
        double first = 0;
        double last = 0;
        for (int k = 0; k < 4; k++) {
            first += widths[k];
            last += widths[23 - k];
        }
        a.tipAtLow = first <= last;
        if (inverse) {
            a.tipAtLow = !a.tipAtLow;
        }
        return a;
    }

    /** Largeur de la silhouette, par tranche le long de l'axe (de t minimal a t maximal). */
    private static double[] widthProfile(BufferedImage img, Axis a, int n) {
        double[] wMin = new double[n];
        double[] wMax = new double[n];
        java.util.Arrays.fill(wMin, 1e9);
        java.util.Arrays.fill(wMax, -1e9);
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    double t = (x - a.mx) * a.ux + (y - a.my) * a.uy;
                    double p = -(x - a.mx) * a.uy + (y - a.my) * a.ux;
                    int k = Math.min(n - 1, (int) ((t - a.tMin) / a.len * n));
                    wMin[k] = Math.min(wMin[k], p);
                    wMax[k] = Math.max(wMax[k], p);
                }
            }
        }
        double[] w = new double[n];
        for (int k = 0; k < n; k++) {
            w[k] = Math.max(0, wMax[k] - wMin[k]);
        }
        return w;
    }

    /**
     * Coupe automatique d'apres la silhouette de l'icone : la lame va de la pointe jusqu'au premier elargissement net
     * (garde, talon ou manche). Renvoie NaN si l'icone ne permet pas de decider.
     */
    static double autoCoupeFromIcon(BufferedImage icon, boolean inverse) {
        Axis a = iconAxis(icon, inverse);
        if (a == null) {
            return Double.NaN;
        }
        int n = 40;
        double[] raw = widthProfile(icon, a, n);
        double[] w = a.tipAtLow ? raw : reversed(raw);
        double[] ref = java.util.Arrays.copyOfRange(w, (int) (n * 0.10), (int) (n * 0.35));
        java.util.Arrays.sort(ref);
        double median = ref[ref.length / 2];
        if (median <= 0) {
            return Double.NaN;
        }
        for (int i = (int) (n * 0.30); i < (int) (n * 0.80); i++) {
            if (w[i] > 1.3 * median) {
                return Math.max(0.25, Math.min(0.75, (i + 1) / (double) n));
            }
        }
        return Double.NaN;
    }

    private static double[] reversed(double[] a) {
        double[] r = new double[a.length];
        for (int i = 0; i < a.length; i++) {
            r[i] = a[a.length - 1 - i];
        }
        return r;
    }

    /** Carte de l'icone : partie et coordonnees (memes unites que sur le modele). */
    Map2D iconMap(BufferedImage img, boolean inverse) {
        int w = img.getWidth();
        int h = img.getHeight();
        Map2D m = new Map2D(w, h);
        Axis a = iconAxis(img, inverse);
        if (a == null) {
            return m;
        }
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) >>> 24) > 0) {
                    double t = ((x - a.mx) * a.ux + (y - a.my) * a.uy - a.tMin) / a.len;
                    double fromTip = a.tipAtLow ? t : 1 - t;
                    double p = -(x - a.mx) * a.uy + (y - a.my) * a.ux;
                    m.part[x][y] = fromTip < coupe ? BLADE : HANDLE;
                    m.x[x][y] = (float) fromTip;
                    m.y[x][y] = (float) (p / a.len);
                }
            }
        }
        return m;
    }
}
