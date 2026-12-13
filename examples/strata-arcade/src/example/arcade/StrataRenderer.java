package example.arcade;

import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_BYTE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Renders an {@link ArcadeGame} with libstrata (C ABI 1.x, headless surface) through java.lang.foreign and reads the
 * frame back as RGBA bytes. One instance owns one engine and must be created, used and closed on ONE thread (Strata's
 * engine is single-thread; its GL context is current there). It never touches the game's GL context (headless surface).
 * The library is loaded once per process and never unloaded (libstrata leaves libEGL loaded).
 */
@SuppressWarnings("restricted") // java.lang.foreign: the game is started with --enable-native-access
public final class StrataRenderer implements AutoCloseable {
    private static final Map<Path, SymbolLookup> LIBS = new HashMap<>();
    private static final Linker LINKER = Linker.nativeLinker();

    private final Arena arena = Arena.ofConfined();
    private final SymbolLookup lib;
    private final int size;
    private MemorySegment engine;
    private final MethodHandle destroy, setXf, begin, end, read;
    private final int ball;
    private final int[] gems = new int[ArcadeGame.GEMS];
    private final MemorySegment xf = arena.allocate(64, 4), frameDesc = arena.allocate(20, 4);
    private final MemorySegment px, outW = arena.allocate(4), outH = arena.allocate(4);
    private final byte[] rgba;

    /** Loads (once) and creates a size by size engine with the arena scene. Throws on any failure. */
    public StrataRenderer(Path library, int size) throws Throwable {
        this.size = size;
        synchronized (LIBS) {
            SymbolLookup l = LIBS.get(library);
            if (l == null) {
                l = SymbolLookup.libraryLookup(library, Arena.global());
                LIBS.put(library, l);
            }
            lib = l;
        }
        MethodHandle create = h("strata_create", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        destroy = h("strata_destroy", FunctionDescriptor.ofVoid(ADDRESS));
        MethodHandle lightDef = h("strata_lighting_defaults", FunctionDescriptor.of(JAVA_INT, JAVA_INT, ADDRESS));
        MethodHandle setLight = h("strata_set_lighting", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        MethodHandle setSun = h("strata_set_sun_direction", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        MethodHandle setCam = h("strata_set_camera", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        MethodHandle addMesh = h("strata_add_mesh", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, ADDRESS));
        setXf = h("strata_set_mesh_transform", FunctionDescriptor.of(JAVA_INT, ADDRESS, JAVA_INT, ADDRESS));
        begin = h("strata_begin_frame", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS));
        end = h("strata_end_frame", FunctionDescriptor.of(JAVA_INT, ADDRESS));
        read = h("strata_read_pixels_rgba8", FunctionDescriptor.of(JAVA_INT, ADDRESS, ADDRESS, JAVA_INT, ADDRESS, ADDRESS));

        // StrataEngineDesc: u32 size(48), u32 abi(1), i32 surface(1 = headless), i32 w, i32 h, u32 flags, 3 pointers
        MemorySegment d = arena.allocate(48, 8);
        d.set(JAVA_INT, 0, 48);
        d.set(JAVA_INT, 4, 1);
        d.set(JAVA_INT, 8, 1);
        d.set(JAVA_INT, 12, size);
        d.set(JAVA_INT, 16, size);
        MemorySegment pe = arena.allocate(8);
        ck((int) create.invoke(d, pe), "strata_create");
        engine = pe.get(ADDRESS, 0);

        MemorySegment lit = arena.allocate(4096, 8);
        ck((int) lightDef.invoke(1, lit), "lighting_defaults");
        ck((int) setLight.invoke(engine, lit), "set_lighting");
        MemorySegment sun = arena.allocate(12, 4);
        float[] sd = {0.45f, 0.85f, 0.35f};
        for (int i = 0; i < 3; i++) {
            sun.setAtIndex(JAVA_FLOAT, i, sd[i]);
        }
        ck((int) setSun.invoke(engine, sun), "set_sun_direction");

        addMesh(addMesh, floor(), 1f, 1f, 1f);
        ball = addMesh(addMesh, sphere(), 1f, 1f, 1f);
        for (int i = 0; i < gems.length; i++) {
            gems[i] = addMesh(addMesh, cube(), 1f, 0.78f, 0.12f);
        }

        float[] eye = {0, 18f, 14f}, target = {0, 0, 0.4f};
        float[] f = norm(sub(target, eye));
        float[] r = norm(cross(f, new float[]{0, 1, 0}));
        float[] u = cross(r, f);
        float[] view = {r[0], u[0], -f[0], 0, r[1], u[1], -f[1], 0, r[2], u[2], -f[2], 0, -dot(r, eye), -dot(u, eye), dot(f, eye), 1};
        float near = 0.1f, far = 100f, t = (float) (1 / Math.tan(Math.toRadians(20)));
        float[] proj = new float[16];
        proj[0] = t;
        proj[5] = t;
        proj[10] = -(far + near) / (far - near);
        proj[11] = -1;
        proj[14] = -2 * far * near / (far - near);
        // StrataCamera: view[16], proj[16], eye[3], near, far
        MemorySegment cam = arena.allocate(16 * 4 * 2 + 12 + 8, 4);
        for (int i = 0; i < 16; i++) {
            cam.setAtIndex(JAVA_FLOAT, i, view[i]);
            cam.setAtIndex(JAVA_FLOAT, 16 + i, proj[i]);
        }
        for (int i = 0; i < 3; i++) {
            cam.setAtIndex(JAVA_FLOAT, 32 + i, eye[i]);
        }
        cam.setAtIndex(JAVA_FLOAT, 35, near);
        cam.setAtIndex(JAVA_FLOAT, 36, far);
        ck((int) setCam.invoke(engine, cam), "set_camera");

        frameDesc.set(JAVA_INT, 0, 7); // clear color | depth | sky
        float[] cc = {0.1f, 0.12f, 0.2f, 1f};
        for (int i = 0; i < 4; i++) {
            frameDesc.setAtIndex(JAVA_FLOAT, 1 + i, cc[i]);
        }
        px = arena.allocate((long) size * size * 4, 1);
        rgba = new byte[size * size * 4];
    }

    /** Draws the game's current state and returns the pixels (RGBA, top row first). The array is reused by the next call. */
    public byte[] render(ArcadeGame g) throws Throwable {
        place(ball, g.rot[0], g.rot[3], g.rot[6], g.rot[1], g.rot[4], g.rot[7], g.rot[2], g.rot[5], g.rot[8], 1f, g.x, ArcadeGame.RADIUS, g.z);
        for (int i = 0; i < gems.length; i++) {
            float a = g.time * 2f + i, cs = (float) Math.cos(a), sn = (float) Math.sin(a), s = 0.3f;
            place(gems[i], cs, 0, -sn, 0, 1, 0, sn, 0, cs, s, g.gemX[i], 0.55f + 0.12f * (float) Math.sin(g.time * 3 + i), g.gemZ[i]);
        }
        ck((int) begin.invoke(engine, frameDesc), "begin_frame");
        ck((int) end.invoke(engine), "end_frame");
        ck((int) read.invoke(engine, px, size * size * 4, outW, outH), "read_pixels");
        MemorySegment.copy(px, JAVA_BYTE, 0, rgba, 0, rgba.length);
        return rgba;
    }

    /** Sets a mesh's transform: columns c0 (x axis), c1, c2 scaled by {@code s}, then the translation. */
    private void place(int mesh, float c0x, float c0y, float c0z, float c1x, float c1y, float c1z, float c2x, float c2y, float c2z,
                       float s, float tx, float ty, float tz) throws Throwable {
        float[] m = {c0x * s, c0y * s, c0z * s, 0, c1x * s, c1y * s, c1z * s, 0, c2x * s, c2y * s, c2z * s, 0, tx, ty, tz, 1};
        for (int i = 0; i < 16; i++) {
            xf.setAtIndex(JAVA_FLOAT, i, m[i]);
        }
        ck((int) setXf.invoke(engine, mesh, xf), "set_mesh_transform");
    }

    @Override public void close() {
        try {
            if (engine != null) {
                destroy.invoke(engine);
                engine = null;
            }
        } catch (Throwable ignored) {
            // shutting down
        }
        arena.close();
    }

    private MethodHandle h(String name, FunctionDescriptor d) {
        return LINKER.downcallHandle(lib.find(name).orElseThrow(() -> new IllegalStateException("libstrata has no " + name)), d);
    }

    private static void ck(int status, String what) {
        if (status != 0) {
            throw new IllegalStateException(what + " failed with status " + status);
        }
    }

    // ---- meshes: {positions, normals, colors (or null), indices} ----

    private record Mesh(float[] pos, float[] nor, float[] col, int[] idx) {}

    private int addMesh(MethodHandle addMesh, Mesh m, float r, float g, float b) throws Throwable {
        int nv = m.pos.length / 3;
        MemorySegment pos = arena.allocate(nv * 12L, 4), nor = arena.allocate(nv * 12L, 4);
        MemorySegment col = m.col == null ? MemorySegment.NULL : arena.allocate(nv * 12L, 4);
        MemorySegment idx = arena.allocate(m.idx.length * 4L, 4);
        for (int i = 0; i < nv * 3; i++) {
            pos.setAtIndex(JAVA_FLOAT, i, m.pos[i]);
            nor.setAtIndex(JAVA_FLOAT, i, m.nor[i]);
            if (m.col != null) {
                col.setAtIndex(JAVA_FLOAT, i, m.col[i]);
            }
        }
        for (int i = 0; i < m.idx.length; i++) {
            idx.setAtIndex(JAVA_INT, i, m.idx[i]);
        }
        // StrataMesh: positions, normals, colors, indices pointers; vertex count, index count; color[4]
        MemorySegment s = arena.allocate(56, 8);
        s.set(ADDRESS, 0, pos);
        s.set(ADDRESS, 8, nor);
        s.set(ADDRESS, 16, col);
        s.set(ADDRESS, 24, idx);
        s.set(JAVA_INT, 32, nv);
        s.set(JAVA_INT, 36, m.idx.length);
        float[] c = {r, g, b, 1f};
        for (int i = 0; i < 4; i++) {
            s.set(JAVA_FLOAT, 40 + 4 * i, c[i]);
        }
        MemorySegment id = arena.allocate(4, 4);
        ck((int) addMesh.invoke(engine, s, id), "add_mesh");
        return id.get(JAVA_INT, 0);
    }

    /** A checkerboard of 1 by 1 tiles on y = 0, facing up. */
    static Mesh floor() {
        int n = (int) (ArcadeGame.HALF * 2);
        float[] pos = new float[n * n * 12], nor = new float[n * n * 12], col = new float[n * n * 12];
        int[] idx = new int[n * n * 6];
        int v = 0, k = 0;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                float x = i - ArcadeGame.HALF, z = j - ArcadeGame.HALF;
                boolean dark = ((i + j) & 1) == 0;
                float[] c = dark ? new float[]{0.22f, 0.32f, 0.42f} : new float[]{0.55f, 0.66f, 0.74f};
                float[][] q = {{x, 0, z}, {x, 0, z + 1}, {x + 1, 0, z + 1}, {x + 1, 0, z}};
                for (float[] p : q) {
                    for (int a = 0; a < 3; a++) {
                        pos[v * 3 + a] = p[a];
                        nor[v * 3 + a] = a == 1 ? 1 : 0;
                        col[v * 3 + a] = c[a];
                    }
                    v++;
                }
                int b = v - 4;
                int[] t = {b, b + 1, b + 2, b, b + 2, b + 3};
                for (int e : t) {
                    idx[k++] = e;
                }
            }
        }
        return new Mesh(pos, nor, col, idx);
    }

    /** A unit-radius-0.5 sphere with red and white longitude bands (so the rolling shows). */
    static Mesh sphere() {
        int lat = 14, lon = 24;
        int nv = (lat + 1) * (lon + 1);
        float[] pos = new float[nv * 3], nor = new float[nv * 3], col = new float[nv * 3];
        int[] idx = new int[lat * lon * 6];
        for (int i = 0; i <= lat; i++) {
            double th = Math.PI * i / lat;
            for (int j = 0; j <= lon; j++) {
                double ph = 2 * Math.PI * j / lon;
                int v = i * (lon + 1) + j;
                float nx = (float) (Math.sin(th) * Math.cos(ph)), ny = (float) Math.cos(th), nz = (float) (Math.sin(th) * Math.sin(ph));
                pos[v * 3] = nx * ArcadeGame.RADIUS; pos[v * 3 + 1] = ny * ArcadeGame.RADIUS; pos[v * 3 + 2] = nz * ArcadeGame.RADIUS;
                nor[v * 3] = nx; nor[v * 3 + 1] = ny; nor[v * 3 + 2] = nz;
                boolean red = ((j / 3) & 1) == 0;
                col[v * 3] = red ? 0.9f : 0.95f; col[v * 3 + 1] = red ? 0.15f : 0.95f; col[v * 3 + 2] = red ? 0.15f : 0.95f;
            }
        }
        int k = 0;
        for (int i = 0; i < lat; i++) {
            for (int j = 0; j < lon; j++) {
                int a = i * (lon + 1) + j, b = a + lon + 1, c = b + 1, d = a + 1;
                idx[k++] = a; idx[k++] = d; idx[k++] = b;
                idx[k++] = b; idx[k++] = d; idx[k++] = c;
            }
        }
        return new Mesh(pos, nor, col, idx);
    }

    /** A cube of half-size 1 (scaled by the transform), flat shaded. */
    static Mesh cube() {
        float[][] n = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        float[] pos = new float[72], nor = new float[72];
        int[] idx = new int[36];
        for (int f = 0; f < 6; f++) {
            int ax = f / 2, a1 = (ax + 1) % 3, a2 = (ax + 2) % 3;
            float[] u = new float[3], v = new float[3];
            u[a1] = 1;
            v[a2] = n[f][ax] < 0 ? -1 : 1;
            for (int k = 0; k < 4; k++) {
                float s = (k == 1 || k == 2) ? 1 : -1, t = (k >= 2) ? 1 : -1;
                for (int c = 0; c < 3; c++) {
                    pos[(f * 4 + k) * 3 + c] = n[f][c] + u[c] * s + v[c] * t;
                    nor[(f * 4 + k) * 3 + c] = n[f][c];
                }
            }
            int[] q = {0, 1, 2, 0, 2, 3};
            for (int k = 0; k < 6; k++) {
                idx[f * 6 + k] = f * 4 + q[k];
            }
        }
        return new Mesh(pos, nor, null, idx);
    }

    private static float[] sub(float[] a, float[] b) { return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]}; }
    private static float[] cross(float[] a, float[] b) { return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]}; }
    private static float dot(float[] a, float[] b) { return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]; }
    private static float[] norm(float[] a) { float l = (float) Math.sqrt(dot(a, a)); return new float[]{a[0] / l, a[1] / l, a[2] / l}; }
}
