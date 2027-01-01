package dev.frontline;

import java.util.ArrayList;
import java.util.List;

/**
 * A capture point: either a box (pos1/pos2) or a polygon (any number of corners, extruded between a bottom and a top).
 * The fields name/dim/p1/p2 keep their meaning, so other mods that only read them keep working.
 */
public final class CapPoint {
	public String name;
	public String dim;
	public int[] p1;
	public int[] p2;

	/** "BOX" (default, also when null) or "POLYGON" */
	public String shape;
	/** polygon corners as block positions {x, y, z}, in drawing order */
	public List<int[]> verts;
	/** polygon height override in blocks (inclusive); null = taken from the lowest / highest corner */
	public Integer yMin, yMax;
	/** extra outline lines (absolute block Y), on top of the always-present bottom line; null/empty = bottom only */
	public List<Integer> outlineYs;

	public CapPoint() {}

	public CapPoint(String name) {
		this.name = name;
	}

	public boolean polygon() {
		return "POLYGON".equals(shape);
	}

	public boolean complete() {
		if (dim == null) return false;
		if (polygon()) return verts != null && verts.size() >= 3;
		return p1 != null && p2 != null;
	}

	// ------------------------------------------------------------------ bounds (used for drawing and range checks)

	private double vertMin(int axis) {
		int m = Integer.MAX_VALUE;
		for (int[] v : verts) m = Math.min(m, v[axis]);
		return m;
	}

	private double vertMax(int axis) {
		int m = Integer.MIN_VALUE;
		for (int[] v : verts) m = Math.max(m, v[axis]);
		return m;
	}

	private int polyLowY() {
		int lo = yMin != null ? yMin : (int) vertMin(1);
		int hi = yMax != null ? yMax : (int) vertMax(1);
		return Math.min(lo, hi);
	}

	private int polyHighY() {
		int lo = yMin != null ? yMin : (int) vertMin(1);
		int hi = yMax != null ? yMax : (int) vertMax(1);
		return Math.max(lo, hi);
	}

	public double minX() { return polygon() ? vertMin(0) + 0.5 : Math.min(p1[0], p2[0]); }
	public double minY() { return polygon() ? polyLowY() : Math.min(p1[1], p2[1]); }
	public double minZ() { return polygon() ? vertMin(2) + 0.5 : Math.min(p1[2], p2[2]); }
	public double maxX() { return polygon() ? vertMax(0) + 0.5 : Math.max(p1[0], p2[0]) + 1; }
	public double maxY() { return polygon() ? polyHighY() + 1 : Math.max(p1[1], p2[1]) + 1; }
	public double maxZ() { return polygon() ? vertMax(2) + 0.5 : Math.max(p1[2], p2[2]) + 1; }

	public boolean contains(String dimension, double x, double y, double z) {
		if (!complete() || !dim.equals(dimension)) return false;
		if (y < minY() || y >= maxY()) return false;
		if (!polygon()) return x >= minX() && x < maxX() && z >= minZ() && z < maxZ();
		if (x < minX() || x > maxX() || z < minZ() || z > maxZ()) return false;
		// ray casting on the floor plan; corners are the centres of their blocks
		boolean inside = false;
		int n = verts.size();
		for (int i = 0, j = n - 1; i < n; j = i++) {
			double xi = verts.get(i)[0] + 0.5, zi = verts.get(i)[2] + 0.5;
			double xj = verts.get(j)[0] + 0.5, zj = verts.get(j)[2] + 0.5;
			if ((zi > z) != (zj > z) && x < (xj - xi) * (z - zi) / (zj - zi) + xi) inside = !inside;
		}
		return inside;
	}

	// ------------------------------------------------------------------ outline

	/** The closed outline on the floor plan as {x, z} pairs (the last point connects back to the first). */
	public List<double[]> outline() {
		List<double[]> l = new ArrayList<>();
		if (polygon()) {
			for (int[] v : verts) l.add(new double[]{v[0] + 0.5, v[2] + 0.5});
		} else {
			l.add(new double[]{minX(), minZ()});
			l.add(new double[]{maxX(), minZ()});
			l.add(new double[]{maxX(), maxZ()});
			l.add(new double[]{minX(), maxZ()});
		}
		return l;
	}

	/** Heights of the outline lines: always one at the bottom, plus the levels the player added (absolute block Y). */
	public List<Double> levelHeights() {
		List<Double> ys = new ArrayList<>();
		ys.add(minY() + 0.15);
		if (outlineYs != null) {
			for (int y : outlineYs) {
				double v = y + 0.15;
				if (Math.abs(v - ys.get(0)) > 1e-6) ys.add(v);
			}
		}
		return ys;
	}

	/** Adds an outline line at block height y. @return false if it exists already or the limit (16) is reached */
	public boolean addOutlineLevel(int y) {
		if (outlineYs == null) outlineYs = new ArrayList<>();
		if (outlineYs.contains(y) || outlineYs.size() >= 16) return false;
		outlineYs.add(y);
		java.util.Collections.sort(outlineYs);
		return true;
	}

	/** Removes the outline line at y, or the highest one for y == null. */
	public boolean removeOutlineLevel(Integer y) {
		if (outlineYs == null || outlineYs.isEmpty()) return false;
		if (y == null) {
			outlineYs.remove(outlineYs.size() - 1);
			return true;
		}
		return outlineYs.remove(y);
	}

	// ------------------------------------------------------------------ editing

	/** Switches the shape. A box becomes a 4-corner polygon and back, so nothing has to be set again. */
	public void setShape(boolean polygon) {
		if (polygon == polygon()) return;
		if (polygon) {
			shape = "POLYGON";
			if ((verts == null || verts.isEmpty()) && p1 != null && p2 != null) {
				int x0 = Math.min(p1[0], p2[0]), x1 = Math.max(p1[0], p2[0]);
				int z0 = Math.min(p1[2], p2[2]), z1 = Math.max(p1[2], p2[2]);
				int y0 = Math.min(p1[1], p2[1]), y1 = Math.max(p1[1], p2[1]);
				verts = new ArrayList<>();
				verts.add(new int[]{x0, y0, z0});
				verts.add(new int[]{x1, y0, z0});
				verts.add(new int[]{x1, y0, z1});
				verts.add(new int[]{x0, y0, z1});
				yMin = y0;
				yMax = y1;
			}
		} else {
			shape = "BOX";
			if ((p1 == null || p2 == null) && verts != null && !verts.isEmpty()) {
				p1 = new int[]{(int) vertMin(0), polyLowY(), (int) vertMin(2)};
				p2 = new int[]{(int) vertMax(0), polyHighY(), (int) vertMax(2)};
			}
		}
	}

	public void addVertex(int x, int y, int z, String dimension) {
		if (verts == null) verts = new ArrayList<>();
		verts.add(new int[]{x, y, z});
		dim = dimension;
	}

	/** @param index 0-based; -1 = the last corner */
	public boolean removeVertex(int index) {
		if (verts == null || verts.isEmpty()) return false;
		int i = index < 0 ? verts.size() - 1 : index;
		if (i >= verts.size()) return false;
		verts.remove(i);
		return true;
	}

	public void clearVertices() {
		if (verts != null) verts.clear();
		yMin = null;
		yMax = null;
	}
}
