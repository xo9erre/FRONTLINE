package fr.fallenlegion.core.dom;

/** Definition d'un point de capture (zone cylindrique/spherique autour d'une position). */
public final class DomPoint {
    public final String name;
    public final String dimension;
    public final double x;
    public final double y;
    public final double z;
    public double radius;

    public DomPoint(String name, String dimension, double x, double y, double z, double radius) {
        this.name = name;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = radius;
    }

    public boolean contains(String dim, double px, double py, double pz) {
        if (!dimension.equals(dim)) {
            return false;
        }
        double dx = px - x;
        double dy = py - y;
        double dz = pz - z;
        return dx * dx + dy * dy + dz * dz <= radius * radius;
    }
}
