package com.finndog.justenoughstructures.client.render;

//? if >=26.2 {
/*import com.mojang.blaze3d.systems.RenderSystem;
*///?}
import net.minecraft.core.Vec3i;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * The preview's camera, which turns around a focus point, and the view and projection matrices it
 * gives. Flying, it is still an orbit camera, its focus kept a fixed way in front of the eye: the
 * same view as a first-person camera, and markers keep a sensible size.
 */
final class OrbitCamera {
    static final float FOV = 50f;
    /**
     * How far from the view's centre a fitted structure may reach, as a fraction of the way to the
     * edge, and how many yaw angles are checked (every 15 degrees) so it stays in view while spinning.
     */
    private static final float FIT_EDGE = 0.9f;
    private static final int FIT_ANGLES = 24;
    private static final double NUDGE = 3;
    /** How far in front of the eye the focus is kept while flying, in blocks. */
    private static final float FLY_LOOK = 8f;

    private float yaw;
    private float pitch;
    private float distance;
    private final Vector3f focus = new Vector3f();
    /** The glide's target camera, or null, and when the glide started and last stepped. */
    private StructureViewport.Camera glide;
    private long glideStarted;
    private long glidedAt;
    private float homeDistance;
    private boolean flying;
    /**
     * Whether the player has turned, panned, zoomed or flown the camera since it was last put at the
     * default view. Only the default view spins.
     */
    private boolean moved;
    /**
     * How far the mouse has turned or panned the camera since the last press in the preview, in GUI
     * pixels. A click can wobble the mouse a pixel or two, which turns it a little but isn't a move.
     */
    private double nudged;
    /** The size of the structure looked at, or null for none. */
    private Vec3i size;
    /** The size of the picture, in GUI pixels. */
    private int width;
    private int height;
    private final Matrix4f viewMatrix = new Matrix4f();
    private final Matrix4f projection = new Matrix4f();
    private final Vector3f eye = new Vector3f();

    /** A camera in the same place as this one, to draw from without moving this one. */
    OrbitCamera copy() {
        OrbitCamera copy = new OrbitCamera();
        copy.yaw = yaw;
        copy.pitch = pitch;
        copy.distance = distance;
        copy.focus.set(focus);
        copy.glide = glide;
        copy.glideStarted = glideStarted;
        copy.glidedAt = glidedAt;
        copy.homeDistance = homeDistance;
        copy.flying = flying;
        copy.moved = moved;
        copy.nudged = nudged;
        copy.size = size;
        copy.width = width;
        copy.height = height;
        copy.viewMatrix.set(viewMatrix);
        copy.projection.set(projection);
        copy.eye.set(eye);
        return copy;
    }

    /**
     * The view matrix of a camera at {@code yaw} and {@code pitch}, {@code distance} from its focus,
     * written into {@code into}.
     */
    static Matrix4f look(Matrix4f into, float yaw, float pitch, float distance, float focusX, float focusY, float focusZ) {
        return into.identity()
                .translate(0, 0, -distance)
                .rotateX((float) Math.toRadians(pitch))
                .rotateY((float) Math.toRadians(yaw))
                .translate(-focusX, -focusY, -focusZ);
    }

    /** Where {@code camera}'s eye is. */
    static Vector3f eyeOf(StructureViewport.Camera camera) {
        return look(new Matrix4f(), camera.yaw(), camera.pitch(), camera.distance(), camera.focusX(), camera.focusY(), camera.focusZ())
                .invert().transformPosition(new Vector3f());
    }

    StructureViewport.Camera state() {
        return new StructureViewport.Camera(yaw, pitch, distance, focus.x, focus.y, focus.z, moved);
    }

    /** Restores a position from {@link #state()}. Stops flying. */
    void set(StructureViewport.Camera camera) {
        flying = false;
        glide = null;
        yaw = camera.yaw();
        pitch = camera.pitch();
        distance = camera.distance();
        focus.set(camera.focusX(), camera.focusY(), camera.focusZ());
        moved = camera.moved();
        nudged = 0;
    }

    /**
     * Back to the default view of a structure of {@code size}, or of none for null, from where the
     * whole of it is in view at any angle. Stops flying.
     */
    void reset(Vec3i size) {
        this.size = size;
        flying = false;
        moved = false;
        nudged = 0;
        glide = null;
        yaw = 225f;
        pitch = 30f;
        if (size == null) {
            return;
        }
        float sx = size.getX(), sy = size.getY(), sz = size.getZ();
        focus.set(sx / 2f, sy / 2f, sz / 2f);
        float radius = (float) Math.sqrt(sx * sx + sy * sy + sz * sz) / 2f;
        homeDistance = Math.max(6f, radius / (float) Math.sin(Math.toRadians(FOV / 2f)));
        distance = homeDistance;
    }

    /** Looks from the default angle at the middle of the structure, at the distance it has. */
    void home() {
        yaw = 225f;
        pitch = 30f;
        focus.set(size.getX() / 2f, size.getY() / 2f, size.getZ() / 2f);
    }

    /** Sets the size of the picture, in GUI pixels. */
    void setSize(int width, int height) {
        this.width = width;
        this.height = height;
    }

    /**
     * Moves the camera as close as it can while every point stays in view at every angle it spins
     * through. {@code points} are x, y and z, one after another.
     */
    void fit(float[] points) {
        float keepYaw = yaw;
        float low = 2f;
        float high = homeDistance;
        // The bounding sphere only just fits at the home distance, so it may need to go further.
        for (int i = 0; i < 8 && !fitsAt(points, keepYaw, high); i++) {
            high *= 1.25f;
        }
        for (int i = 0; i < 24; i++) {
            float mid = (low + high) / 2f;
            if (fitsAt(points, keepYaw, mid)) {
                high = mid;
            } else {
                low = mid;
            }
        }
        yaw = keepYaw;
        distance = high;
        homeDistance = Math.max(homeDistance, high);
        update();
    }

    /** Whether every point stays within {@link #FIT_EDGE} of the centre at distance {@code at}, at every checked angle. */
    private boolean fitsAt(float[] points, float startYaw, float at) {
        Vector4f v = new Vector4f();
        distance = at;
        for (int step = 0; step < FIT_ANGLES; step++) {
            yaw = startYaw + step * 360f / FIT_ANGLES;
            update();
            Matrix4f combined = new Matrix4f(projection).mul(viewMatrix);
            for (int p = 0; p < points.length; p += 3) {
                combined.transform(v.set(points[p], points[p + 1], points[p + 2], 1f));
                if (v.w() <= 0 || Math.abs(v.x() / v.w()) > FIT_EDGE || Math.abs(v.y() / v.w()) > FIT_EDGE) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Turns the camera around its focus for a drag, or while flying, around the eye. */
    void rotate(double dx, double dy) {
        nudge(dx, dy);
        if (flying) {
            look((float) dx * 0.6f, (float) dy * 0.6f);
            return;
        }
        glide = null;
        yaw += (float) dx * 0.6f;
        pitch = Math.max(-89f, Math.min(89f, pitch + (float) dy * 0.6f));
    }

    /** Turns the camera on its own, by degrees. Only at the default view: once the player has moved it, it stays where they left it. */
    void spin(float degrees) {
        if (!flying && !moved) {
            yaw += degrees;
        }
    }

    void pan(double dx, double dy) {
        if (flying) {
            return;
        }
        nudge(dx, dy);
        glide = null;
        float scale = distance * (float) Math.tan(Math.toRadians(FOV / 2f)) * 2f / Math.max(1, height);
        Matrix4f inverse = new Matrix4f(viewMatrix).invert();
        Vector3f right = inverse.transformDirection(new Vector3f(1, 0, 0)).normalize();
        Vector3f up = inverse.transformDirection(new Vector3f(0, 1, 0)).normalize();
        focus.add(right.mul((float) -dx * scale)).add(up.mul((float) dy * scale));
    }

    /** A press in the preview starts a new drag, so the wobble of earlier clicks doesn't add up to a move. */
    void pressed() {
        nudged = 0;
    }

    private void nudge(double dx, double dy) {
        nudged += Math.abs(dx) + Math.abs(dy);
        moved |= nudged > NUDGE;
    }

    void zoom(double amount) {
        if (flying) {
            return;
        }
        moved = true;
        float factor = (float) Math.pow(0.88, amount);
        if (glide != null) {
            // During a glide, zooming changes the glide's target distance, so it still ends centred on its target.
            glide = new StructureViewport.Camera(glide.yaw(), glide.pitch(), zoomed(glide.distance(), factor), glide.focusX(), glide.focusY(),
                    glide.focusZ(), glide.moved());
            return;
        }
        distance = zoomed(distance, factor);
    }

    private float zoomed(float from, float factor) {
        return Math.max(2f, Math.min(homeDistance * 4f, from * factor));
    }

    /** The camera's distance from its focus, or the glide's target distance during a glide. */
    float targetDistance() {
        return glide != null ? glide.distance() : distance;
    }

    boolean flying() {
        return flying;
    }

    /** Starts flying from where the camera is, looking the same way, so the picture doesn't change. */
    void startFlying() {
        glide = null;
        Vector3f from = eyeNow();
        flying = true;
        moved = true;
        refocus(from, FLY_LOOK);
    }

    /**
     * Stops flying with the picture as it is. Turning the camera after that goes around a point
     * {@code ahead} blocks in front of the eye, as near or far as the zoom allows. A negative
     * {@code ahead} keeps the point it has.
     */
    void stopFlying(float ahead) {
        if (!flying) {
            return;
        }
        flying = false;
        if (ahead > 0) {
            refocus(eyeNow(), Math.max(2f, Math.min(homeDistance * 4f, ahead)));
        }
    }

    /** Turns the camera on the spot while flying, by degrees. Right and down are positive, as with the mouse. */
    void look(float yawBy, float pitchBy) {
        if (!flying) {
            return;
        }
        Vector3f from = eyeNow();
        yaw += yawBy;
        pitch = Math.max(-89f, Math.min(89f, pitch + pitchBy));
        refocus(from, distance);
    }

    /** Turns the camera on the spot while flying, to look at a point. */
    void face(double px, double py, double pz) {
        if (!flying) {
            return;
        }
        Vector3f from = eyeNow();
        float dx = (float) px - from.x();
        float dy = (float) py - from.y();
        float dz = (float) pz - from.z();
        float level = (float) Math.sqrt(dx * dx + dz * dz);
        if (level < 1e-4f && Math.abs(dy) < 1e-4f) {
            return;
        }
        yaw = (float) Math.toDegrees(Math.atan2(dx, -dz));
        pitch = Math.max(-89f, Math.min(89f, (float) Math.toDegrees(Math.atan2(-dy, level))));
        refocus(from, distance);
    }

    /**
     * Moves the camera while flying, by blocks: forward and to the right level with the ground, the
     * way the camera faces, and straight up. It stays within a margin around the structure, though a
     * camera already further out can still come back.
     */
    void move(float forward, float right, float up) {
        if (!flying || size == null) {
            return;
        }
        float sin = (float) Math.sin(Math.toRadians(yaw));
        float cos = (float) Math.cos(Math.toRadians(yaw));
        Vector3f from = eyeNow();
        float sx = size.getX(), sy = size.getY(), sz = size.getZ();
        float margin = Math.max(8f, Math.max(sx, Math.max(sy, sz)) / 2f);
        float toX = within(from.x() + sin * forward + cos * right, from.x(), -margin, sx + margin);
        float toY = within(from.y() + up, from.y(), -margin, sy + margin);
        float toZ = within(from.z() - cos * forward + sin * right, from.z(), -margin, sz + margin);
        focus.add(toX - from.x(), toY - from.y(), toZ - from.z());
        update();
    }

    /** {@code to} kept between {@code low} and {@code high}, widened to take in {@code from}. */
    private static float within(float to, float from, float low, float high) {
        return Math.max(Math.min(low, from), Math.min(Math.max(high, from), to));
    }

    /** Where the camera is looking: a unit vector, from yaw and pitch. */
    private Vector3f forward() {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        return new Vector3f((float) (Math.sin(y) * Math.cos(p)), (float) -Math.sin(p), (float) (-Math.cos(y) * Math.cos(p)));
    }

    /** The eye as the camera is now, which {@link #eye()} is only once the matrices are worked out again. */
    Vector3f eyeNow() {
        return forward().mul(-distance).add(focus);
    }

    /** Puts the focus {@code ahead} blocks in front of {@code from}, which leaves the eye there and the view the same. */
    private void refocus(Vector3f from, float ahead) {
        distance = ahead;
        focus.set(forward().mul(ahead).add(from));
        update();
    }

    /** Moves the camera smoothly to {@code to} over a fraction of a second. Not while flying. */
    void glideTo(StructureViewport.Camera to) {
        if (flying) {
            return;
        }
        glide = to;
        glideStarted = glidedAt = System.nanoTime();
    }

    /** Steps a glide, if there is one, by a frame, and works out the matrices for the frame. */
    void frame() {
        if (glide != null) {
            glideStep();
        }
        update();
    }

    /**
     * Steps a glide by one frame, at the same pace at any frame rate: most of the way in about a fifth
     * of a second. It ends after half a second, since spinning would keep the yaw from ever arriving.
     */
    private void glideStep() {
        long now = System.nanoTime();
        float step = 1f - (float) Math.exp(-(now - glidedAt) / 1e9 * 12);
        glidedAt = now;
        yaw += Mth.wrapDegrees(glide.yaw() - yaw) * step;
        pitch += (glide.pitch() - pitch) * step;
        distance += (glide.distance() - distance) * step;
        focus.lerp(new Vector3f(glide.focusX(), glide.focusY(), glide.focusZ()), step);
        if (now - glideStarted > 500_000_000L) {
            pitch = glide.pitch();
            distance = glide.distance();
            focus.set(glide.focusX(), glide.focusY(), glide.focusZ());
            glide = null;
        }
    }

    /** Works out the view and projection matrices and the eye again. */
    void update() {
        look(viewMatrix, yaw, pitch, distance, focus.x(), focus.y(), focus.z());
        new Matrix4f(viewMatrix).invert().transformPosition(eye.set(0, 0, 0));

        // The depth buffer is most precise just past the near plane, so a near plane right at the
        // camera wastes it on empty space. From far away that leaves too little for water surfaces,
        // which sit a thousandth of a block inside their blocks, and they flicker. So the near plane
        // goes just in front of the closest point the structure and its ground can be.
        float near = 0.05f;
        float far = 4000f;
        if (size != null) {
            float sx = size.getX(), sy = size.getY(), sz = size.getZ();
            float margin = Math.max(2f, Math.min(sx, sz) * 0.15f);
            float radius = (float) Math.sqrt((sx + 2 * margin) * (sx + 2 * margin) + sy * sy + (sz + 2 * margin) * (sz + 2 * margin)) / 2f + 2f;
            float fromCentre = eye.distance(sx / 2f, sy / 2f, sz / 2f);
            near = Math.max(0.05f, (fromCentre - radius) * 0.8f);
            far = Math.max(far, fromCentre + radius * 2f);
        }
        float aspect = (float) width / Math.max(1, height);
        //? if >=26.2 {
        /*// From 26.2 depth is reversed, with the nearest depth the largest, so near and far swap.
        projection.setPerspective((float) Math.toRadians(FOV), aspect, far, near, RenderSystem.getDevice().getDeviceInfo().isZZeroToOne());
        *///?} else {
        projection.setPerspective((float) Math.toRadians(FOV), aspect, near, far);
        //?}
    }

    /** On-screen height of one block at the focus, in GUI pixels. */
    float pixelsPerBlock() {
        return height / (2f * distance * (float) Math.tan(Math.toRadians(FOV / 2f)));
    }

    float yaw() {
        return yaw;
    }

    float pitch() {
        return pitch;
    }

    /** The eye, as the matrices were last worked out. */
    Vector3f eye() {
        return eye;
    }

    /** The view matrix as last worked out. Not a copy. */
    Matrix4f viewMatrix() {
        return viewMatrix;
    }

    /** The projection matrix as last worked out. Not a copy. */
    Matrix4f projection() {
        return projection;
    }
}
